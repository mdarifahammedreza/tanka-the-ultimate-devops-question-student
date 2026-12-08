import { useState } from 'react';
import { parseMajor, newIdempotencyKey } from './money.js';
import { Field, Money, Notice, Status, WalletSelect, useAction } from './ui.jsx';

export function PaymentResult({ payment }) {
  if (!payment) return null;
  return (
    <p className="card result">
      <Status value={payment.status} /> <Money minor={payment.amount_minor} currency={payment.currency} />
      {payment.failure_reason && <> — <code>{payment.failure_reason}</code></>}
      <small className="muted"> risk {payment.risk_score} ({payment.risk_decision}) · {payment.id}</small>
    </p>
  );
}

export default function Send({ api, wallets, reload }) {
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [amount, setAmount] = useState('');
  const [note, setNote] = useState('');
  const [payment, setPayment] = useState(null);
  // One key per intended transfer: a double-click or retry can never move money twice.
  const [key, setKey] = useState(() => newIdempotencyKey('tr'));
  const { busy, error, run } = useAction();
  const source = wallets.find((w) => w.id === from);

  async function submit(e) {
    e.preventDefault();
    const minor = parseMajor(amount);
    if (minor === null) return run(() => Promise.reject({ message: 'Enter an amount like 25 or 25.50', code: 'invalid_amount' }));
    const p = await run(() => api.transfer({ from_wallet_id: from, to_wallet_id: to.trim(), amount_minor: minor, currency: source.currency, note }, key));
    if (p) {
      setPayment(p);
      setKey(newIdempotencyKey('tr'));
      reload();
    }
  }

  return (
    <section>
      <h2>Send money</h2>
      <form className="card" onSubmit={submit}>
        <WalletSelect wallets={wallets} value={from} onChange={setFrom} />
        <Field label="To wallet ID" value={to} onChange={(e) => setTo(e.target.value)} required placeholder="paste the receiver's wallet id" />
        <Field label={`Amount${source ? ` (${source.currency})` : ''}`} inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} required placeholder="25.00" />
        <Field label="Note" value={note} onChange={(e) => setNote(e.target.value)} maxLength={140} />
        <Notice error={error} />
        <button disabled={busy || !source}>{busy ? 'Sending…' : 'Send'}</button>
        <p className="muted small">Transfers above 10,000 are flagged by fraud-svc; above 100,000 are blocked.</p>
      </form>
      <PaymentResult payment={payment} />
    </section>
  );
}
