import { useEffect, useState } from 'react';
import { Money, Notice, Status, useAction } from './ui.jsx';

export default function Activity({ api, version }) {
  const [payments, setPayments] = useState([]);
  const { error, run } = useAction();
  const load = () => run(async () => setPayments(await api.payments()));
  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(() => { load(); }, [version]);

  return (
    <section>
      <div className="row toolbar">
        <h2>Activity</h2>
        <button className="link" onClick={load}>Refresh</button>
      </div>
      <Notice error={error} />
      <table className="card">
        <thead><tr><th>When</th><th>Type</th><th>Amount</th><th>Status</th><th>Risk</th><th>Payment ID</th></tr></thead>
        <tbody>
          {payments.map((p) => (
            <tr key={p.id}>
              <td>{new Date(p.created_at).toLocaleString()}</td>
              <td>{p.type}</td>
              <td><Money minor={p.amount_minor} currency={p.currency} /></td>
              <td><Status value={p.status} />{p.failure_reason && <small className="muted"> {p.failure_reason}</small>}</td>
              <td>{p.risk_score} <small className="muted">{p.risk_decision}</small></td>
              <td><code title={p.id}>{p.id.slice(0, 8)}</code></td>
            </tr>
          ))}
        </tbody>
      </table>
      {payments.length === 0 && <p className="muted">No payments yet.</p>}
    </section>
  );
}
