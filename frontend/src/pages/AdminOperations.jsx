import React, { useEffect, useState } from 'react';
import { toast } from 'sonner';
import api from '../api/http';

export default function AdminOperations() {
  const [tickets, setTickets] = useState([]);
  const [returns, setReturns] = useState([]);
  const [replies, setReplies] = useState({});
  const [manualRefunds, setManualRefunds] = useState({});
  const [loading, setLoading] = useState(true);

  const load = async () => {
    try {
      const [ticketResponse, returnResponse] = await Promise.all([
        api.get('/support/admin'),
        api.get('/admin/returns')
      ]);
      setTickets(ticketResponse.data);
      setReturns(returnResponse.data);
    } catch (error) {
      toast.error(error.response?.data?.message || 'Unable to load support and returns');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    load();
  }, []);

  const updateTicket = async (ticket, status) => {
    const reply = (replies[ticket.id] || ticket.admin_reply || '').trim();
    if (status === 'RESOLVED' && reply.length < 5) {
      toast.error('Add a helpful reply before resolving the request.');
      return;
    }
    try {
      await api.patch(`/support/admin/${ticket.id}`, {
        status,
        reply
      });
      toast.success('Support request updated');
      await load();
    } catch (error) {
      toast.error(error.response?.data?.message || 'Unable to update support request');
    }
  };

  const decideReturn = async (request, decision) => {
    try {
      await api.patch(`/admin/returns/${request.id}`, {
        decision,
        note: (replies[request.id] || '').trim()
      });
      toast.success(`Return ${decision.toLowerCase()}`);
      await load();
    } catch (error) {
      toast.error(error.response?.data?.message || 'Unable to review return');
    }
  };

  const receiveReturn = async (request) => {
    try {
      const response = await api.post(`/admin/returns/${request.id}/receive`);
      toast.success(`Return updated: ${response.data.status.replaceAll('_', ' ')}`);
      await load();
    } catch (error) {
      toast.error(error.response?.data?.message || 'Unable to receive return');
    }
  };

  const recordManualRefund = async (request) => {
    const reference = (manualRefunds[request.id] || '').trim();
    if (!reference) {
      toast.error('Enter the bank or payment reference before saving.');
      return;
    }
    try {
      await api.post(`/admin/returns/${request.id}/manual-refund`, {
        reference
      });
      toast.success('Manual refund reference recorded');
      await load();
    } catch (error) {
      toast.error(error.response?.data?.message || 'Unable to record refund');
    }
  };

  if (loading) return <div className="container loading">Loading operations...</div>;

  return (
    <div className="container admin admin-operations">
      <div className="page head">
        <div>
          <span className="eyebrow">CONTROL CENTER</span>
          <h2>Support and returns</h2>
          <p>Respond to customer questions and process return requests.</p>
        </div>
      </div>

      <section className="admin-section">
        <h3>Return requests</h3>
        {returns.length ? returns.map((request) => (
          <article className="order-panel" key={request.id}>
            <div className="section-title">
              <strong>Order #{String(request.order_id).slice(0, 8).toUpperCase()} · {request.email}</strong>
              <span className="status">{request.status.replaceAll('_', ' ')}</span>
            </div>
            <p>{request.reason}</p>
            {request.customer_note && <p>{request.customer_note}</p>}
            {request.refund_reference && <small>Refund reference: {request.refund_reference}</small>}
            {['PENDING', 'APPROVED', 'REFUND_FAILED'].includes(request.status) && (
              <>
                <label className="operation-field">
                  <span>Note to customer <span className="optional-mark">Optional</span></span>
                  <textarea
                  aria-label="Return decision note"
                  maxLength={1000}
                  rows={3}
                  placeholder="Explain the decision or next steps."
                  value={replies[request.id] || ''}
                  onChange={(event) => setReplies((old) => ({ ...old, [request.id]: event.target.value }))}
                  />
                </label>
                {request.status === 'PENDING' ? (
                  <div className="modal-actions">
                    <button className="textbtn" onClick={() => decideReturn(request, 'REJECTED')}>Reject</button>
                    <button className="cta" onClick={() => decideReturn(request, 'APPROVED')}>Approve return</button>
                  </div>
                ) : (
                  <button className="cta" onClick={() => receiveReturn(request)}>
                    {request.status === 'REFUND_FAILED' ? 'Retry refund' : 'Mark received / refund'}
                  </button>
                )}
              </>
            )}
            {request.status === 'MANUAL_REFUND_REQUIRED' && (
              <div className="promotion-fields">
                <label>
                  <span>Manual refund reference <span className="required-mark">Required</span></span>
                  <input
                    required
                    maxLength={150}
                    value={manualRefunds[request.id] || ''}
                    onChange={(event) => setManualRefunds((old) => ({ ...old, [request.id]: event.target.value }))}
                    placeholder="Bank transfer or payment reference"
                  />
                </label>
                <button className="cta" onClick={() => recordManualRefund(request)}>Record manual refund</button>
              </div>
            )}
          </article>
        )) : <p className="muted">No return requests.</p>}
      </section>

      <section className="admin-section">
        <h3>Customer support</h3>
        {tickets.length ? tickets.map((ticket) => (
          <article className="order-panel" key={ticket.id}>
            <div className="section-title">
              <strong>{ticket.subject} · {ticket.email}</strong>
              <span className="status">{ticket.status}</span>
            </div>
            <p>{ticket.message}</p>
            <label className="operation-field">
              <span>Reply to customer <span className={ticket.status === 'OPEN' || ticket.status === 'IN_PROGRESS' ? 'required-mark' : 'optional-mark'}>
                {ticket.status === 'OPEN' || ticket.status === 'IN_PROGRESS' ? 'Required to resolve' : 'Optional'}
              </span></span>
              <textarea
              aria-label="Support reply"
              maxLength={4000}
              rows={4}
              placeholder="Write a clear response or update for the customer."
              value={replies[ticket.id] ?? ticket.admin_reply ?? ''}
              onChange={(event) => setReplies((old) => ({ ...old, [ticket.id]: event.target.value }))}
              />
            </label>
            <div className="modal-actions">
              <button className="textbtn" onClick={() => updateTicket(ticket, 'IN_PROGRESS')}>In progress</button>
              <button className="cta" onClick={() => updateTicket(ticket, 'RESOLVED')}>Send reply / resolve</button>
            </div>
          </article>
        )) : <p className="muted">No customer support requests.</p>}
      </section>
    </div>
  );
}
