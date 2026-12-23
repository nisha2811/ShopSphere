import React, { useEffect, useState } from 'react';
import { toast } from 'sonner';
import api from '../api/http';

export default function Support() {
  const [tickets, setTickets] = useState([]);
  const [subject, setSubject] = useState('');
  const [message, setMessage] = useState('');
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);

  const load = () => api.get('/support')
    .then((response) => setTickets(response.data))
    .catch((error) => toast.error(error.response?.data?.message || 'Unable to load support requests'))
    .finally(() => setLoading(false));

  useEffect(() => {
    load();
  }, []);

  const submit = async (event) => {
    event.preventDefault();
    const cleanSubject = subject.trim();
    const cleanMessage = message.trim();
    if (cleanSubject.length < 3 || cleanMessage.length < 10) {
      toast.error('Add a subject (at least 3 characters) and explain your issue (at least 10 characters).');
      return;
    }
    setSubmitting(true);
    try {
      await api.post('/support', { subject: cleanSubject, message: cleanMessage });
      setSubject('');
      setMessage('');
      toast.success('Support request submitted');
      await load();
    } catch (error) {
      toast.error(error.response?.data?.message || 'Unable to submit support request');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="container">
      <div className="page head">
        <div>
          <span className="eyebrow">CUSTOMER CARE</span>
          <h2>How can we help?</h2>
          <p>Send us a message and follow replies to your support requests here.</p>
        </div>
      </div>

      <form className="form-panel support-form operation-form" onSubmit={submit}>
        <label>
          <span>Subject <span className="required-mark">Required</span></span>
          <input
            required
            minLength={3}
            maxLength={160}
            value={subject}
            onChange={(event) => setSubject(event.target.value)}
            placeholder="Order issue, payment question, product help..."
          />
          <small>Use a short, descriptive title for your request.</small>
        </label>
        <label>
          <span>How can we help? <span className="required-mark">Required</span></span>
          <textarea
            required
            minLength={10}
            maxLength={4000}
            rows={6}
            value={message}
            onChange={(event) => setMessage(event.target.value)}
            placeholder="Include relevant details so our team can help you faster."
          />
          <small>{message.length}/4000 characters</small>
        </label>
        <button className="cta" disabled={submitting}>
          {submitting ? 'Sending...' : 'Submit support request'}
        </button>
      </form>

      <section className="admin-section">
        <h3>Your support requests</h3>
        {loading ? <p>Loading requests...</p> : tickets.length ? tickets.map((ticket) => (
          <article className="order-panel" key={ticket.id}>
            <div className="section-title">
              <strong>{ticket.subject}</strong>
              <span className="status">{ticket.status.replaceAll('_', ' ')}</span>
            </div>
            <p>{ticket.message}</p>
            {ticket.admin_reply && <p><strong>ShopSphere support:</strong> {ticket.admin_reply}</p>}
            <small>{new Date(ticket.created_at).toLocaleString('en-IN')}</small>
          </article>
        )) : <p className="muted">No support requests yet.</p>}
      </section>
    </div>
  );
}
