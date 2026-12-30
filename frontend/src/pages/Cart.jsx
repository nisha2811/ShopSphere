import React, { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ArrowRight, Minus, Plus, Trash2 } from 'lucide-react';
import { toast } from 'sonner';
import api from '../api/http';

const newCheckoutKey = () => window.crypto?.randomUUID?.() || `ss-${Date.now()}-${Math.random().toString(16).slice(2)}`;

export default function Cart() {
  const [cart, setCart] = useState(null);
  const [address, setAddress] = useState('');
  const [checkingOut, setCheckingOut] = useState(false);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [paymentMethod, setPaymentMethod] = useState('COD');
  const [checkoutIdempotencyKey, setCheckoutIdempotencyKey] = useState(newCheckoutKey);
  const [couponCode, setCouponCode] = useState('');
  const [pointsToRedeem, setPointsToRedeem] = useState(0);
  const [promotionQuote, setPromotionQuote] = useState(null);
  const [quoting, setQuoting] = useState(false);
  const navigate = useNavigate();

  const load = () =>
    api.get('/cart')
      .then((response) => setCart(response.data))
      .catch(() => toast.error('Unable to load cart'));

  useEffect(load, []);

  const applyPromotion = async () => {
    setQuoting(true);
    try {
      const response = await api.get('/promotions/quote', {
        params: {
          code: couponCode.trim() || undefined,
          points: Number(pointsToRedeem) || 0
        }
      });
      setPromotionQuote(response.data);
      setCheckoutIdempotencyKey(newCheckoutKey());
      toast.success('Coupon and points applied');
    } catch (error) {
      setPromotionQuote(null);
      toast.error(error.response?.data?.message || 'Unable to apply this offer');
    } finally {
      setQuoting(false);
    }
  };

  useEffect(() => {
    api.get('/promotions/quote')
      .then((response) => setPromotionQuote(response.data))
      .catch((error) => toast.error(error.response?.data?.message || 'Unable to load loyalty points'));
  }, []);

  const update = async (id, quantity) => {
    try
    {
      await api.patch(`/cart/items/${id}`, null, { params: { quantity } });
      setCheckoutIdempotencyKey(newCheckoutKey());
      setPromotionQuote(null);
      load();
    }
    catch (error)
    {
      toast.error(error.response?.data?.message || 'Unable to update cart');
    }
  };

  const remove = async (id) => {
    try
    {
      await api.delete(`/cart/items/${id}`);
      setCheckoutIdempotencyKey(newCheckoutKey());
      setPromotionQuote(null);
      load();
    }
    catch (error)
    {
      toast.error(error.response?.data?.message || 'Unable to remove item');
    }
  };

  const checkout = (event) => {
    event.preventDefault();
    if (!address.trim()) return;
    if ((couponCode.trim() || Number(pointsToRedeem) > 0) && !promotionQuote) {
      toast.error('Apply your coupon or points before checkout');
      return;
    }
    setConfirmOpen(true);
  };

  const loadRazorpayScript = () => new Promise((resolve) => {
    if (window.Razorpay) return resolve(true);
    const script = document.createElement('script');
    script.src = 'https://checkout.razorpay.com/v1/checkout.js';
    script.onload = () => resolve(true);
    script.onerror = () => resolve(false);
    document.body.appendChild(script);
  });

  const confirmOrder = async () => {
    setCheckingOut(true);
    try {
      if (paymentMethod === 'COD') {
        const response = await api.post('/orders', {
          shippingAddress: address.trim(),
          paymentMethod: 'COD',
          couponCode: couponCode.trim() || null,
          pointsToRedeem: Number(pointsToRedeem) || 0,
          idempotencyKey: checkoutIdempotencyKey
        });
        toast.success('Order placed. Pay when it is delivered.');
        setConfirmOpen(false);
        navigate(`/orders/${response.data.id}`, {
          replace: true,
          state: {
            order: response.data
          }
        });
        return;
      }

      const response = await api.post('/payments/razorpay/order', {
        shippingAddress: address.trim(),
        idempotencyKey: checkoutIdempotencyKey,
        couponCode: couponCode.trim() || null,
        pointsToRedeem: Number(pointsToRedeem) || 0
      });
      const checkoutData = response.data;
      const loaded = await loadRazorpayScript();
      if (!loaded) {
        throw new Error('Unable to load Razorpay Checkout. Check your internet connection.');
      }


      let callbackStarted = false;
      let paymentAttemptFailed = false;
      const razorpay = new window.Razorpay({
        key: checkoutData.keyId,
        amount: checkoutData.amount,
        currency: checkoutData.currency,
        name: checkoutData.name,
        description: checkoutData.description,
        order_id: checkoutData.razorpayOrderId,
        method: {
          upi: false,
          card: true,
          netbanking: false,
          wallet: false,
          emi: false,
          paylater: false
        },
        config: {
          display: {
            blocks: {
              card: { name: 'Pay using card', instruments: [{ method: 'card' }] }
            },
            sequence: ['block.card'],
            preferences: { show_default_blocks: false }
          }
        },
        handler: async (gatewayResponse) => {
          callbackStarted = true;
          try {
            const verified = await api.post('/payments/razorpay/verify', {
              shopsphereOrderId: checkoutData.shopsphereOrderId,
              razorpayOrderId: gatewayResponse.razorpay_order_id,
              razorpayPaymentId: gatewayResponse.razorpay_payment_id,
              razorpaySignature: gatewayResponse.razorpay_signature
            });
            setConfirmOpen(false);
            toast.success('Card payment successful. Your order is confirmed.');
            navigate(`/orders/${verified.data.id}`, {
              replace: true,
              state: {
                order: verified.data
              }
            });
          } catch (error) {
            setCheckingOut(false);
            toast.error(error.response?.data?.message || 'Payment verification failed. Check your order status before retrying.');
          }
        },
        modal: {
          ondismiss: async () => {
            setCheckingOut(false);
            if (!callbackStarted && !paymentAttemptFailed) {
              toast.info('Payment window closed. Your order remains unpaid.');
            }
          }
        },
        theme: { color: '#171717' }
      });

      razorpay.on('payment.failed', async (event) => {
        paymentAttemptFailed = true;
        setCheckingOut(false);
        toast.error(event.error?.description || 'Card payment failed. Please try again.');
      });
      setConfirmOpen(false);
      razorpay.open();
      setCheckingOut(false);
    } catch (error) {
      toast.error(error.response?.data?.message || error.message || 'Checkout failed');
      setCheckingOut(false);
    }
  };

  if (!cart) return <div className="container loading">Loading cart...</div>;

  if (!cart.items.length)
    return (
      <div className="container">
        <div className="empty">
          <h3>Your cart is waiting.</h3>
          <p>Add something useful to get started.</p>
          <Link className="cta" to="/products">Browse products</Link>
        </div>
      </div>
    );

  const subtotal = Number(cart.subtotal || 0);
  const tax = Number(promotionQuote?.tax ?? subtotal * 0.05);
  const shipping = Number(promotionQuote?.shipping ?? 12);
  const total = Number(promotionQuote?.total ?? subtotal + tax + shipping);

  return (
    <div className="container">
      <div className="page head">
        <div>
          <span className="eyebrow">YOUR BAG</span>
          <h2>Shopping cart</h2>
        </div>
      </div>

      <div className="cart-layout">
        <div>
          {cart.items.map((item) => (
            <div className="cart-item" key={item.id}>
              <img src={item.imageUrl || '/products-lamp.svg'} alt={item.name} />
              <div className="cart-main">
                <span>{item.name}</span>
                <strong>₹{Number(item.unitPrice).toLocaleString('en-IN')}</strong>
                <div className="qty">
                  <button
                    onClick={() => update(item.id, item.quantity - 1)}
                    disabled={item.quantity <= 1}
                  >
                    <Minus size={14} />
                  </button>
                  <b>{item.quantity}</b>
                  <button onClick={() => update(item.id, item.quantity + 1)}>
                    <Plus size={14} />
                  </button>
                </div>
              </div>
              <button className="icon" onClick={() => remove(item.id)} title="Remove">
                <Trash2 size={17} />
              </button>
            </div>
          ))}
        </div>

        <aside className="summary">
          <h3>Summary</h3>
          <div>
            <span>Subtotal</span>
            <strong>₹{subtotal.toLocaleString('en-IN')}</strong>
          </div>
          <div>
            <span>Tax estimate (not GST)</span>
            <strong>₹{tax.toLocaleString('en-IN', { maximumFractionDigits: 2 })}</strong>
          </div>
          <div>
            <span>Shipping</span>
            <strong>₹{shipping.toFixed(2)}</strong>
          </div>
          <hr />
          <div className="total">
            <span>Total</span>
            <strong>₹{total.toLocaleString('en-IN', { maximumFractionDigits: 2 })}</strong>
          </div>

          <div className="promotion-fields">
            <label>
              Coupon code
              <input
                value={couponCode}
                maxLength={40}
                onChange={(event) => {
                  setCouponCode(event.target.value);
                  setPromotionQuote(null);
                }}
                placeholder="Try WELCOME10"
              />
            </label>
            <label>
              Loyalty points (balance: {promotionQuote?.pointsBalance ?? '—'})
              <input
                type="number"
                min="0"
                step="1"
                max={promotionQuote?.pointsBalance}
                value={pointsToRedeem}
                onChange={(event) => {
                  setPointsToRedeem(Math.max(0, Math.floor(Number(event.target.value) || 0)));
                  setPromotionQuote(null);
                }}
              />
            </label>
            <button type="button" className="textbtn" onClick={applyPromotion} disabled={quoting}>
              {quoting ? 'Applying...' : 'Apply coupon / points'}
            </button>
            {promotionQuote && (
              <p className="muted">
                Discount: ₹{Number(promotionQuote.discount).toLocaleString('en-IN', { maximumFractionDigits: 2 })}
              </p>
            )}
          </div>

          <form className="checkout-form" onSubmit={checkout}>
            <label>
              Shipping address
              <textarea
                required
                minLength="5"
                value={address}
                onChange={(event) => { setAddress(event.target.value); setCheckoutIdempotencyKey(newCheckoutKey()); }}
                placeholder="House, street, city, postal code"
              />
            </label>
            <button className="cta full" disabled={checkingOut}>
              <ArrowRight size={17} /> Checkout
            </button>
          </form>
        </aside>
      </div>

      {confirmOpen && (
        <div className="modal-backdrop">
          <div className="checkout-modal">
            <h3>Confirm your order?</h3>
            <p>Review your delivery address and choose a payment method.</p>
            <div className="confirm-address">
              <strong>Shipping to</strong>
              <span>{address}</span>
            </div>
            <div className="confirm-address">
              <strong>Order total</strong>
              <span>₹{total.toLocaleString('en-IN', { maximumFractionDigits: 2 })}</span>
            </div>

            <fieldset>
              <legend>Payment method</legend>

              <label>
                <input
                  type="radio"
                  name="payment"
                  value="COD"
                  checked={paymentMethod === 'COD'}
                  onChange={(event) => setPaymentMethod(event.target.value)}
                /> Cash on delivery
              </label>
              <label>
                <input
                  type="radio"
                  name="payment"
                  value="CARD"
                  checked={paymentMethod === 'CARD'}
                  onChange={(event) => setPaymentMethod(event.target.value)}
                /> Credit or debit card
              </label>
            </fieldset>

            <div className="modal-actions">
              <button className="textbtn" onClick={() => setConfirmOpen(false)}>Go back</button>
              <button className="cta" onClick={confirmOrder} disabled={checkingOut}>
                {checkingOut ? 'Processing...' : 'Confirm order'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
