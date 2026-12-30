import React, { useEffect, useState } from 'react';
import { Link, useNavigate, useParams, useLocation} from 'react-router-dom';
import { ArrowLeft, ChevronRight, Download, PackageCheck } from 'lucide-react';
import { toast } from 'sonner';
import api from '../api/http';

const stages = ['PLACED', 'CONFIRMED', 'PROCESSING', 'SHIPPED', 'OUT_FOR_DELIVERY', 'DELIVERED'];
const money = (value) => `₹${Number(value || 0).toLocaleString('en-IN')}`;

const date = (value) => {
  const parsed = new Date(value);
  const day = parsed.getDate();
  const suffix =
    day % 10 === 1 && day !== 11
      ? 'st'
      : day % 10 === 2 && day !== 12
      ? 'nd'
      : day % 10 === 3 && day !== 13
      ? 'rd'
      : 'th';
  return `${day}${suffix} ${parsed.toLocaleDateString('en-IN', { month: 'short', year: 'numeric' })}`;
};


export default function Orders() {
  const { id } = useParams();
  const navigate = useNavigate();
  const location = useLocation();

  const initialOrder = location.state?.order;

  const [orders, setOrders] = useState(null);
  const [order, setOrder] = useState(
    initialOrder?.id === id ? initialOrder : null
  );
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const extractData = (response) =>
    response?.data?.data ?? response?.data;

  useEffect(() => {
    let active = true;

    const loadOrders = async () => {
      setLoading(true);
      setError('');

      try {
        if (id) {
          // Show the checkout response immediately when available.
          const existing = location.state?.order;

          if (existing?.id === id && active) {
            setOrder(existing);
          }

          const response = await api.get(`/orders/${id}`);
          const result = extractData(response);

          if (!result?.id) {
            throw new Error('Invalid order response');
          }

          if (active) {
            setOrder(result);
          }
        } else {
          const response = await api.get('/orders');
          const result = extractData(response);

          if (active) {
            setOrders(Array.isArray(result) ? result : []);
          }
        }
      } catch (err) {
        if (active) {
          setError(
            err.response?.data?.message ||
            err.message ||
            'Unable to load order information'
          );
        }
      } finally {
        if (active) {
          setLoading(false);
        }
      }
    };

    loadOrders();

    const refreshOrders = () => {
      loadOrders();
    };

    window.addEventListener(
      'shopsphere:orders-updated',
      refreshOrders
    );

    return () => {
      active = false;

      window.removeEventListener(
        'shopsphere:orders-updated',
        refreshOrders
      );
    };
  }, [id, location.key]);

  if (loading && (id ? !order : !orders)) {
    return (
      <div className="container loading">
        Loading your order details...
      </div>
    );
  }

  if (error && (id ? !order : !orders)) {
    return (
      <div className="container">
        <div className="empty">
          <h3>Unable to load your order</h3>
          <p>{error}</p>

          <button
            className="cta"
            onClick={() => window.location.reload()}
          >
            Try again
          </button>

          <br />

          <Link to="/orders">
            View all orders
          </Link>
        </div>
      </div>
    );
  }

  if (id) {
    return (
      <OrderDetail
        order={order}
        navigate={navigate}
      />
    );
  }

  const counts = {
    total: orders.length,

    pending: orders.filter((item) =>
      ['PLACED', 'CONFIRMED', 'PROCESSING'].includes(item.status)
    ).length,

    delivered: orders.filter(
      (item) => item.status === 'DELIVERED'
    ).length,

    cancelled: orders.filter(
      (item) => item.status === 'CANCELLED'
    ).length
  };

  return (
    <div className="container">

      <div className="page head">
        <div>
          <span className="eyebrow">ACCOUNT</span>
          <h2>Your orders</h2>
          <p>Every purchase, in one place.</p>
        </div>
      </div>

      <div className="stats order-stats">
        <div className="stat">
          <span>Total orders</span>
          <strong>{counts.total}</strong>
        </div>

        <div className="stat">
          <span>Pending</span>
          <strong>{counts.pending}</strong>
        </div>

        <div className="stat">
          <span>Delivered</span>
          <strong>{counts.delivered}</strong>
        </div>

        <div className="stat cancelled-stat">
          <span>Cancelled</span>
          <strong>{counts.cancelled}</strong>
        </div>
      </div>

      {!orders.length ? (
        <div className="empty">
          <PackageCheck size={35} />

          <h3>No orders yet</h3>

          <p>
            Your confirmed purchases will appear here.
          </p>

          <Link className="cta" to="/products">
            Browse products
          </Link>
        </div>
      ) : (
        <div className="orders">
          {orders.map((item) => (
            <Link
              className="order-card"
              to={`/orders/${item.id}`}
              key={item.id}
            >
              <div>
                <span className="order-id">
                  #{item.id.slice(0, 8).toUpperCase()}
                </span>

                <h3>
                  {item.items?.[0]?.product?.name || 'Product'}
                </h3>

                {date(item.createdAt)}
              </div>

              <div>
                <span className={`status ${item.status.toLowerCase()}`}>
                  {item.status.replaceAll('_', ' ')}
                </span>

                <strong>{money(item.total)}</strong>
              </div>

              <ChevronRight />
            </Link>
          ))}
        </div>
      )}
    </div>
  );
}

function OrderDetail({ order, navigate })
{
  const [returnRequest, setReturnRequest] = React.useState(null);
  const [returnReason, setReturnReason] = React.useState('');
  const [returning, setReturning] = React.useState(false);

  useEffect(() => {
    api.get('/returns')
      .then((response) => setReturnRequest(
        response.data.find((item) => item.order_id === order.id) || null
      ))
      .catch((error) => toast.error(error.response?.data?.message || 'Unable to load return status'));
  }, [order.id]);

  const cancel = async () => {
    try {
      await api.post(`/orders/${order.id}/cancel`);
      toast.success('Order cancelled');
      navigate('/orders');
    } catch (error) {
      toast.error(error.response?.data?.message || 'Cannot cancel this order');
    }
  };

  const downloadReceipt = async () => {
    let storeProfile;
    try {
      const response = await api.get('/store-profile');
      storeProfile = response.data;
    } catch (error) {
      toast.error(error.response?.data?.message || 'Unable to load seller details for the receipt.');
      return;
    }

    let jsPDF;
    try {
      ({ jsPDF } = await import('jspdf'));
    } catch {
      toast.error('Unable to load the PDF receipt generator. Please try again.');
      return;
    }

    const pdf = new jsPDF();
    const pageWidth = pdf.internal.pageSize.getWidth();
    const pageHeight = pdf.internal.pageSize.getHeight();
    const margin = 18;
    const right = pageWidth - margin;
    const orderNumber = `SS-${order.id.slice(0, 8).toUpperCase()}`;
    const formatAmount = (value) => `INR ${Number(value || 0).toLocaleString('en-IN', {
      minimumFractionDigits: 2,
      maximumFractionDigits: 2
    })}`;
    const placedAt = new Date(order.createdAt);
    const customer = order.user
      ? `${order.user.firstName || ''} ${order.user.lastName || ''}`.trim()
      : 'Customer';
    const discount = Number(order.discount || 0);

    pdf.setFillColor(32, 36, 31);
    pdf.rect(0, 0, pageWidth, 43, 'F');
    pdf.setTextColor(255, 255, 255);
    pdf.setFont('helvetica', 'bold');
    pdf.setFontSize(22);
    pdf.text('ShopSphere', margin, 19);
    pdf.setFont('helvetica', 'normal');
    pdf.setFontSize(9);
    pdf.text('ORDER RECEIPT', right, 16, { align: 'right' });
    pdf.text(orderNumber, right, 23, { align: 'right' });
    pdf.text(`Placed ${placedAt.toLocaleString('en-IN')}`, right, 30, { align: 'right' });

    const sellerLines = [
      storeProfile.legalName && `Seller: ${storeProfile.legalName}`,
      storeProfile.gstin && `GSTIN: ${storeProfile.gstin}`,
      storeProfile.stateCode && `Seller state code: ${storeProfile.stateCode}`,
      ...(storeProfile.registeredAddress
        ? pdf.splitTextToSize(`Address: ${storeProfile.registeredAddress}`, pageWidth - margin * 2)
        : []),
      storeProfile.supportEmail && `Support: ${storeProfile.supportEmail}`,
      storeProfile.supportPhone && `Phone: ${storeProfile.supportPhone}`
    ].filter(Boolean);
    let y = 57;
    if (sellerLines.length) {
      pdf.setTextColor(105, 112, 105);
      pdf.setFont('helvetica', 'normal');
      pdf.setFontSize(8);
      pdf.text(sellerLines, margin, y);
      y += sellerLines.length * 4 + 8;
    }
    pdf.setTextColor(32, 36, 31);
    pdf.setFont('helvetica', 'bold');
    pdf.setFontSize(11);
    pdf.text('DELIVER TO', margin, y);
    pdf.text('ORDER DETAILS', pageWidth / 2 + 5, y);
    pdf.setFont('helvetica', 'normal');
    pdf.setFontSize(10);
    y += 7;
    const addressLines = pdf.splitTextToSize(order.shippingAddress || 'Address not provided', pageWidth / 2 - margin - 10);
    pdf.text([customer, ...(order.user?.email ? [order.user.email] : []), ...addressLines], margin, y);
    pdf.text([
      `Payment method: ${order.paymentMethod || 'COD'}`,
      `Payment status: ${(order.paymentStatus || 'PENDING').replaceAll('_', ' ')}`,
      `Order status: ${(order.status || '').replaceAll('_', ' ')}`
    ], pageWidth / 2 + 5, y);

    y += Math.max(addressLines.length + (order.user?.email ? 1 : 0), 3) * 5 + 13;
    const columns = { item: margin, qty: right - 70, unit: right - 47, total: right };
    const drawTableHeader = () => {
      pdf.setFillColor(245, 244, 239);
      pdf.rect(margin, y - 5, pageWidth - margin * 2, 11, 'F');
      pdf.setFont('helvetica', 'bold');
      pdf.setFontSize(9);
      pdf.text('ITEM', columns.item + 2, y + 2);
      pdf.text('QTY', columns.qty, y + 2, { align: 'right' });
      pdf.text('UNIT PRICE', columns.unit, y + 2, { align: 'right' });
      pdf.text('AMOUNT', columns.total - 2, y + 2, { align: 'right' });
      y += 13;
    };
    drawTableHeader();
    pdf.setFont('helvetica', 'normal');
    pdf.setFontSize(9);

    for (const item of order.items || []) {
      const nameLines = pdf.splitTextToSize(item.product?.name || 'Product', columns.qty - columns.item - 8);
      const rowHeight = Math.max(9, nameLines.length * 4.5);
      if (y + rowHeight + 8 > pageHeight - 55) {
        pdf.addPage();
        y = 22;
        drawTableHeader();
        pdf.setFont('helvetica', 'normal');
        pdf.setFontSize(9);
      }
      const quantity = Number(item.quantity || 0);
      pdf.text(nameLines, columns.item + 2, y);
      pdf.text(String(quantity), columns.qty, y, { align: 'right' });
      pdf.text(formatAmount(item.unitPrice), columns.unit, y, { align: 'right' });
      pdf.text(formatAmount(Number(item.unitPrice || 0) * quantity), columns.total - 2, y, { align: 'right' });
      y += rowHeight + 3;
      pdf.setDrawColor(225, 225, 219);
      pdf.line(margin, y, right, y);
      y += 7;
    }

    const totals = [
      ['Subtotal', order.subtotal],
      ...(discount > 0 ? [['Discount', discount]] : []),
      ['Tax estimate (not GST)', order.tax],
      ['Shipping', order.shippingCost]
    ];
    if (y + totals.length * 7 + 42 > pageHeight - 17) {
      pdf.addPage();
      y = 24;
    }
    y += 2;
    for (const [label, amount] of totals) {
      pdf.setFont('helvetica', 'normal');
      pdf.setFontSize(10);
      pdf.text(label, right - 65, y);
      const formattedAmount = formatAmount(Math.abs(Number(amount || 0)));
      pdf.text(label === 'Discount' ? `- ${formattedAmount}` : formattedAmount, right, y, { align: 'right' });
      y += 7;
    }
    y += 2;
    pdf.setFillColor(32, 36, 31);
    pdf.roundedRect(right - 83, y - 5, 83, 16, 2, 2, 'F');
    pdf.setTextColor(255, 255, 255);
    pdf.setFont('helvetica', 'bold');
    pdf.setFontSize(11);
    pdf.text('TOTAL', right - 78, y + 5);
    pdf.text(formatAmount(order.total), right - 4, y + 5, { align: 'right' });
    y += 23;
    pdf.setTextColor(105, 112, 105);
    pdf.setFont('helvetica', 'normal');
    pdf.setFontSize(8);
    const note = 'Thank you for shopping with ShopSphere. This order receipt is not a tax invoice.';
    pdf.text(note, pageWidth / 2, Math.min(y, pageHeight - 17), { align: 'center' });
    pdf.save(`shopsphere-receipt-${orderNumber}.pdf`);
  };

  const requestReturn = async (event) => {
    event.preventDefault();
    setReturning(true);
    try {
      const response = await api.post(`/orders/${order.id}/returns`, { reason: returnReason });
      setReturnRequest(response.data);
      setReturnReason('');
      toast.success('Return request submitted for review');
    } catch (error) {
      toast.error(error.response?.data?.message || 'Unable to request a return');
    } finally {
      setReturning(false);
    }
  };

  const currentIndex = stages.indexOf(order.status);

  return (
    <div className="container order-detail">
      <button className="back-link" onClick={() => navigate('/orders')}>
        <ArrowLeft size={16} /> Back to orders
      </button>

      <div className="page head">
        <div>
          <span className="eyebrow">ORDER DETAILS</span>
          <h2>#{order.id.slice(0, 8).toUpperCase()}</h2>
          <p>Placed on {new Date(order.createdAt).toLocaleString('en-IN')}</p>
        </div>
        <span className={`status large-status ${order.status.toLowerCase()}`}>
          {order.status.replaceAll('_', ' ')}
        </span>
      </div>

      <section className="order-panel">
        <h3>Delivery progress</h3>
        <div className="timeline">
          {stages.map((stage, index) => (
            <div
              className={`timeline-step ${index <= currentIndex ? 'complete' : ''}`}
              key={stage}
            >
              <span>{index + 1}</span>
              <strong>{stage.replaceAll('_', ' ')}</strong>
              {stage === 'DELIVERED' && index <= currentIndex ? (
                <small>Delivered {date(order.updatedAt || order.createdAt)}</small>
              ) : index === currentIndex ? (
                <small>Current status</small>
              ) : null}
            </div>
          ))}
        </div>
      </section>

      <div className="order-detail-grid">
        <section className="order-panel">
          <h3>Products</h3>
          {(order.items || []).map((item, index) => (
            <div className="detail-item" key={item.id}>
              <div>
                <strong>{item.product?.name || 'Product'}</strong>
                <span>Product ID: {item.product?.id}</span>
                <span>SKU: {item.product?.sku || 'Not available'}</span>
                <small>
                  Expected arrival:{' '}
                  {date(new Date(order.createdAt).getTime() + (5 + index * 2) * 86400000)}
                </small>
              </div>
              <strong>
                {item.quantity} × {money(item.unitPrice)}
              </strong>
            </div>
          ))}
        </section>

        <aside className="order-panel">
          <h3>Payment and delivery</h3>
          <div className="payment-badge">
            {order.paymentMethod || 'COD'} · {order.paymentStatus || 'PENDING'}
            {order.codCollected ? ' · CASH COLLECTED' : ''}
          </div>
          <div className="summary-line">
            <span>Subtotal</span>
            <strong>{money(order.subtotal)}</strong>
          </div>
          <div className="summary-line">
            <span>Tax estimate (not GST)</span>
            <strong>{money(order.tax)}</strong>
          </div>
          <div className="summary-line">
            <span>Shipping</span>
            <strong>{money(order.shippingCost)}</strong>
          </div>
          <hr />
          <div className="summary-line total">
             <span>Total</span>
             <strong>{money(order.total)}</strong>
          </div>

          <h4>Shipping address</h4>
          <p>{order.shippingAddress}</p>
          {(order.shippingCarrier || order.trackingNumber) && (
            <div className="tracking-summary">
              <h4>Shipment tracking</h4>
              <p>{order.shippingCarrier || 'Carrier'} · {order.trackingNumber || 'Tracking pending'}</p>
              {order.trackingUrl && (
                <a href={order.trackingUrl} target="_blank" rel="noreferrer noopener">Track shipment</a>
              )}
            </div>
          )}
          {returnRequest ? (
            <div className="return-summary">
              <h4>Return request</h4>
              <p>{returnRequest.status.replaceAll('_', ' ')}</p>
              {returnRequest.admin_note && <small>{returnRequest.admin_note}</small>}
            </div>
          ) : order.status === 'DELIVERED' && (
            <form className="return-form" onSubmit={requestReturn}>
              <label>
                Return this order (within 5 days of delivery)
                <textarea
                  required
                  minLength={5}
                  maxLength={1000}
                  value={returnReason}
                  onChange={(event) => setReturnReason(event.target.value)}
                  placeholder="Tell us what went wrong and what you would like us to know."
                />
              </label>
              <button className="textbtn" disabled={returning}>{returning ? 'Submitting...' : 'Request a return'}</button>
            </form>
          )}
                {order.status !== 'CANCELLED' && (
                    <button className="cancel-button" onClick={downloadReceipt}>
                      <Download size={16} /> Download receipt
                    </button>
                )}

                {['PLACED', 'CONFIRMED', 'PROCESSING'].includes(order.status) && (
                    <button className="cancel-button" onClick={cancel}>
                      Cancel order
                    </button>
                )}
          </aside>
        </div>
      </div>
    );
}