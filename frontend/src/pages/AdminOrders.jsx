import React, { useEffect, useMemo, useState } from 'react';
import { BarChart3, CheckCircle2, ClipboardList, Search, Truck, X, XCircle } from 'lucide-react';
import { toast } from 'sonner';
import api from '../api/http';

const statuses = [
  'PLACED',
  'CONFIRMED',
  'PROCESSING',
  'SHIPPED',
  'OUT_FOR_DELIVERY',
  'DELIVERED',
  'CANCELLED'
];

const nextStatuses = {
  PLACED: ['CONFIRMED', 'CANCELLED'],
  CONFIRMED: ['PROCESSING', 'CANCELLED'],
  PROCESSING: ['SHIPPED', 'CANCELLED'],
  SHIPPED: ['OUT_FOR_DELIVERY'],
  OUT_FOR_DELIVERY: ['DELIVERED'],
  DELIVERED: [],
  CANCELLED: []
};

export default function AdminOrders()
{
  const [orders, setOrders] = useState(null);
  const [query, setQuery] = useState('');
  const [status, setStatus] = useState('');
  const [error, setError] = useState('');
  const [tracking, setTracking] = useState({});
  const [shipmentOrder, setShipmentOrder] = useState(null);
  const [savingTracking, setSavingTracking] = useState(false);

  const load = () =>
    api.get('/admin/orders')
      .then((response) => setOrders(response.data))
      .catch((requestError) =>
        setError(requestError.response?.data?.message || 'Unable to load orders')
      );

  useEffect(() => {
    load();
  }, []);

  useEffect(() => {
    if (!shipmentOrder) return undefined;
    const previousOverflow = document.body.style.overflow;
    const closeOnEscape = (event) => {
      if (event.key === 'Escape' && !savingTracking) setShipmentOrder(null);
    };

    document.body.style.overflow = 'hidden';
    window.addEventListener('keydown', closeOnEscape);
    return () => {
      document.body.style.overflow = previousOverflow;
      window.removeEventListener('keydown', closeOnEscape);
    };
  }, [shipmentOrder, savingTracking]);

  const markCodCollected = async (order) => {
    try {
      await api.post(`/orders/admin/${order.id}/cod-collected`);
      toast.success('COD collection recorded');
      load();
    } catch (requestError) {
      toast.error(requestError.response?.data?.message || 'Unable to record COD collection');
    }
  };

  const update = async (order, next) => {
    try
    {
      await api.patch(`/orders/admin/${order.id}/status`, null, { params: { status: next } });
      toast.success('Order status updated');
      load();
    }
    catch (requestError)
    {
      toast.error(requestError.response?.data?.message || 'Invalid order status transition');
    }
  };

  const updateTrackingDraft = (order, key, value) => {
    setTracking((old) => ({
      ...old,
      [order.id]: {
        carrier: old[order.id]?.carrier ?? order.shippingCarrier ?? '',
        trackingNumber: old[order.id]?.trackingNumber ?? order.trackingNumber ?? '',
        trackingUrl: old[order.id]?.trackingUrl ?? order.trackingUrl ?? '',
        [key]: value
      }
    }));
  };

  const saveTracking = async (event, order) => {
    event.preventDefault();
    const form = tracking[order.id] || {
      carrier: order.shippingCarrier || '',
      trackingNumber: order.trackingNumber || '',
      trackingUrl: order.trackingUrl || ''
    };
    setSavingTracking(true);
    try {
      await api.patch(`/admin/orders/${order.id}/tracking`, form);
      toast.success('Tracking details saved');
      setShipmentOrder(null);
      await load();
    } catch (requestError) {
      toast.error(requestError.response?.data?.message || 'Unable to save tracking details');
    } finally {
      setSavingTracking(false);
    }
  };

  const openShipmentEditor = (order) => {
    setTracking((old) => ({
      ...old,
      [order.id]: {
        carrier: order.shippingCarrier || '',
        trackingNumber: order.trackingNumber || '',
        trackingUrl: order.trackingUrl || ''
      }
    }));
    setShipmentOrder(order);
  };

  const counts = useMemo(
    () =>
      orders
        ? statuses.reduce(
            (result, item) => ({
              ...result,
              [item]: orders.filter((order) => order.status === item).length
            }),
            {}
          )
        : {},
    [orders]
  );

  const filtered = useMemo(
    () =>
      orders?.filter((order) => {
        const products = (order.items || [])
          .map((item) => `${item.product?.name || ''} ${item.product?.sku || ''}`)
          .join(' ');
        const text = `${order.user?.email || ''} ${order.shippingAddress || ''} ${products}`.toLowerCase();
        return (!status || order.status === status) && text.includes(query.toLowerCase());
      }) || [],
    [orders, query, status]
  );

  if (error)
    return (
      <div className="container empty">
        <h3>Orders unavailable</h3>
        <p>{error}</p>
      </div>
    );

  if (!orders)
    return <div className="container loading">Loading customer orders...</div>;

  return (
    <div className="container admin">
      <div className="page head">
        <div>
          <span className="eyebrow">CONTROL CENTER</span>
          <h2>Customer orders</h2>
          <p>Analytics and fulfillment overview for every order.</p>
        </div>
      </div>

      <div className="stats order-stats">
        <div className="stat">
          <ClipboardList />
          <span>Total orders</span>
          <strong>{orders.length}</strong>
        </div>
        <div className="stat">
          <BarChart3 />
          <span>Pending</span>
          <strong>
            {(counts.PLACED || 0) + (counts.CONFIRMED || 0) + (counts.PROCESSING || 0)}
          </strong>
        </div>
        <div className="stat">
          <CheckCircle2 />
          <span>Delivered</span>
          <strong>{counts.DELIVERED || 0}</strong>
        </div>
        <div className="stat cancelled-stat">
          <XCircle />
          <span>Cancelled</span>
          <strong>{counts.CANCELLED || 0}</strong>
        </div>
      </div>

      <section className="admin-section analytics">
        <div className="section-title">
          <h3>Order analytics</h3>
          <span className="muted">Live status distribution</span>
        </div>
        <div className="chart-bars">
          {statuses.map((item) => (
            <div className="chart-column" key={item}>
              <strong>{counts[item] || 0}</strong>
              <div
                className="bar"
                style={{
                  height: `${Math.max(
                    8,
                    ((counts[item] || 0) / Math.max(1, orders.length)) * 130
                  )}px`
                }}
              />
              <small>{item.replaceAll('_', ' ')}</small>
            </div>
          ))}
        </div>
      </section>

      <section className="admin-section">
        <div className="section-title">
          <h3>All orders</h3>
          <span className="muted">{filtered.length} matching orders</span>
        </div>

        <div className="admin-filters">
          <div className="search">
            <Search size={16} />
            <input
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Search person, address, product, SKU..."
            />
          </div>
          <select value={status} onChange={(event) => setStatus(event.target.value)}>
            <option value="">All statuses</option>
            {statuses.map((item) => (
              <option value={item} key={item}>
                {item.replaceAll('_', ' ')}
              </option>
            ))}
          </select>
        </div>

        {filtered.length ? (
          <div className="admin-table">
            <div className="admin-table-head">
              <span>Order</span>
              <span>Customer and date</span>
              <span>Products</span>
              <span>Status</span>
            </div>
            {filtered.map((order) => (
              <div className="admin-row order-row" key={order.id}>
                <div>
                  <strong>
                    #{order.id.slice(0, 8).toUpperCase()} · ₹
                    {Number(order.total).toLocaleString('en-IN')}
                  </strong>
                </div>
                <span>
                  {order.user?.email || 'Customer'} · {order.shippingAddress || 'No address'} ·{' '}
                  {new Date(order.createdAt).toLocaleDateString('en-IN')}
                </span>
                <div className="order-products">
                  {(order.items || []).map((item) => (
                    <span key={item.id}>
                      {item.product?.name || 'Product'} · ID {item.product?.id} · Qty {item.quantity}
                    </span>
                  ))}
                </div>
                <div className="order-admin-actions">
                  <small>
                    {order.paymentMethod || 'COD'} · {order.paymentStatus || 'PENDING'}
                    {order.codCollected ? ' · CASH COLLECTED' : ''}
                  </small>
                  {order.paymentMethod === 'COD' &&
                    order.status === 'DELIVERED' &&
                    !order.codCollected && (
                      <button className="textbtn" onClick={() => markCodCollected(order)}>
                        Record cash collected
                      </button>
                    )}
                  <select
                    className={`status-select ${order.status.toLowerCase()}`}
                    value={order.status}
                    onChange={(event) => update(order, event.target.value)}
                  >
                    {statuses.map((item) => (
                      <option
                        value={item}
                        key={item}
                        disabled={
                          item !== order.status && !nextStatuses[order.status]?.includes(item)
                        }
                      >
                        {item.replaceAll('_', ' ')}
                        {item !== order.status && !nextStatuses[order.status]?.includes(item)
                          ? ' (locked)'
                          : ''}
                      </option>
                    ))}
                  </select>
                  {['PROCESSING', 'SHIPPED', 'OUT_FOR_DELIVERY'].includes(order.status) && (
                    <>
                      {order.shippingCarrier && order.trackingNumber && (
                        <small className="shipment-saved">
                          {order.shippingCarrier} · {order.trackingNumber}
                        </small>
                      )}
                      <button
                        type="button"
                        className="shipment-trigger"
                        onClick={() => openShipmentEditor(order)}
                      >
                        <Truck size={15} />
                        {order.shippingCarrier ? 'Edit shipment' : 'Add shipment details'}
                      </button>
                    </>
                  )}
                </div>
              </div>
            ))}
          </div>
        ) : (
          <div className="empty compact">
            <ClipboardList size={30} />
            <h3>No matching orders</h3>
          </div>
        )}
      </section>

      {shipmentOrder && (
        <div
          className="modal-backdrop shipment-backdrop"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget && !savingTracking) setShipmentOrder(null);
          }}
        >
          <section
            className="checkout-modal shipment-modal"
            role="dialog"
            aria-modal="true"
            aria-labelledby="shipment-modal-title"
            aria-describedby="shipment-modal-description"
          >
            <header className="shipment-modal-heading">
              <div>
                <span className="eyebrow">ORDER #{shipmentOrder.id.slice(0, 8).toUpperCase()}</span>
                <h2 id="shipment-modal-title">Shipment details</h2>
                <p id="shipment-modal-description">
                  Add carrier and tracking information for the customer.
                </p>
              </div>
              <button
                type="button"
                className="shipment-modal-close"
                aria-label="Close shipment details"
                onClick={() => setShipmentOrder(null)}
                disabled={savingTracking}
              >
                <X size={19} />
              </button>
            </header>

            <form
              className="shipment-modal-form"
              onSubmit={(event) => saveTracking(event, shipmentOrder)}
            >
              <label>
                <span>Carrier <span className="required-mark">Required</span></span>
                <input
                  required
                  maxLength={100}
                  autoFocus
                  placeholder="e.g. India Post"
                  value={tracking[shipmentOrder.id]?.carrier || ''}
                  onChange={(event) => updateTrackingDraft(shipmentOrder, 'carrier', event.target.value)}
                />
              </label>
              <label>
                <span>Tracking number <span className="required-mark">Required</span></span>
                <input
                  required
                  maxLength={150}
                  placeholder="Enter carrier tracking number"
                  value={tracking[shipmentOrder.id]?.trackingNumber || ''}
                  onChange={(event) => updateTrackingDraft(shipmentOrder, 'trackingNumber', event.target.value)}
                />
              </label>
              <label className="shipment-link-field">
                <span>Tracking link <span className="optional-mark">Optional</span></span>
                <input
                  type="url"
                  maxLength={1000}
                  placeholder="https://carrier.example/track/..."
                  value={tracking[shipmentOrder.id]?.trackingUrl || ''}
                  onChange={(event) => updateTrackingDraft(shipmentOrder, 'trackingUrl', event.target.value)}
                />
                <small>Use the carrier's secure HTTPS tracking page.</small>
              </label>
              <div className="shipment-modal-actions">
                <button
                  type="button"
                  className="textbtn"
                  onClick={() => setShipmentOrder(null)}
                  disabled={savingTracking}
                >
                  Cancel
                </button>
                <button className="cta" disabled={savingTracking}>
                  {savingTracking ? 'Saving details...' : 'Save shipment details'}
                </button>
              </div>
            </form>
          </section>
        </div>
      )}
    </div>
  );
}
