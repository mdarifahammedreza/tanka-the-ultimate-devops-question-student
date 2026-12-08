import { useState } from 'react';
import { parseMajor, newIdempotencyKey } from './money.js';
import { Copy, Field, Notice, Status, WalletSelect, useAction } from './ui.jsx';
import { PaymentResult } from './Send.jsx';

const DEFAULT_WEBHOOK = 'http://merchant-sim:9000/webhooks';

function CreateMerchant({ api, onCreated }) {
  const [form, setForm] = useState({ name: '', webhook_url: DEFAULT_WEBHOOK, currency: 'USD' });
  const [created, setCreated] = useState(null);
  const { busy, error, run } = useAction();
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value });

  async function submit(e) {
    e.preventDefault();
    const res = await run(() => api.createMerchant(form));
    if (res) {
      setCreated(res);
      onCreated(res.merchant.id);
    }
  }

  return (
    <form className="card" onSubmit={submit}>
      <h3>Become a merchant</h3>
      <Field label="Shop name" value={form.name} onChange={set('name')} required maxLength={100} />
      <Field label="Webhook URL" type="url" value={form.webhook_url} onChange={set('webhook_url')} required />
      <label className="field">
        <span>Currency</span>
        <select value={form.currency} onChange={set('currency')}><option>USD</option><option>BDT</option></select>
      </label>
      <Notice error={error} />
      <button disabled={busy}>Create merchant</button>
      {created && (
        <div className="notice notice-ok">
          <p>Merchant <code>{created.merchant.id}</code> <Copy text={created.merchant.id} /></p>
          <p>Webhook secret (shown once): <code>{created.webhook_secret}</code> <Copy text={created.webhook_secret} /></p>
          <p className="small">To let merchant-sim verify signatures: <code>PUT /config</code> with this secret (see scripts/smoke.sh).</p>
        </div>
      )}
    </form>
  );
}

function PayMerchant({ api, wallets, reload }) {
  const [from, setFrom] = useState('');
  const [merchantId, setMerchantId] = useState('');
  const [amount, setAmount] = useState('');
  const [payment, setPayment] = useState(null);
  const [key, setKey] = useState(() => newIdempotencyKey('mp'));
  const { busy, error, run } = useAction();
  const source = wallets.find((w) => w.id === from);

  async function submit(e) {
    e.preventDefault();
    const minor = parseMajor(amount);
    if (minor === null) return run(() => Promise.reject({ message: 'Enter an amount like 25 or 25.50', code: 'invalid_amount' }));
    const p = await run(() => api.payMerchant({ from_wallet_id: from, merchant_id: merchantId.trim(), amount_minor: minor, currency: source.currency }, key));
    if (p) {
      setPayment(p);
      setKey(newIdempotencyKey('mp'));
      reload();
    }
  }

  return (
    <form className="card" onSubmit={submit}>
      <h3>Pay a merchant</h3>
      <WalletSelect wallets={wallets} value={from} onChange={setFrom} />
      <Field label="Merchant ID" value={merchantId} onChange={(e) => setMerchantId(e.target.value)} required />
      <Field label="Amount" inputMode="decimal" value={amount} onChange={(e) => setAmount(e.target.value)} required placeholder="15.00" />
      <Notice error={error} />
      <button disabled={busy || !source}>Pay</button>
      <PaymentResult payment={payment} />
    </form>
  );
}

function MyMerchant({ api, merchantIds, reload }) {
  const [id, setId] = useState(merchantIds[0] || '');
  const [deliveries, setDeliveries] = useState(null);
  const [refundId, setRefundId] = useState('');
  const { busy, error, ok, run } = useAction();

  return (
    <div className="card">
      <h3>My merchant</h3>
      <div className="row">
        <Field label="Merchant ID" list="my-merchants" value={id} onChange={(e) => setId(e.target.value)} />
        <datalist id="my-merchants">{merchantIds.map((m) => <option key={m} value={m} />)}</datalist>
        <button type="button" disabled={busy || !id} onClick={() => run(async () => setDeliveries(await api.deliveries(id)))}>Webhook log</button>
      </div>
      <div className="row">
        <Field label="Refund payment ID" value={refundId} onChange={(e) => setRefundId(e.target.value)} />
        <button type="button" disabled={busy || !refundId} onClick={() => run(async () => { await api.refund(refundId.trim(), newIdempotencyKey('rf')); reload(); }, 'Refunded')}>Refund</button>
      </div>
      <Notice error={error} ok={ok} />
      {deliveries && (
        <table>
          <thead><tr><th>Event</th><th>Payment</th><th>Status</th><th>Attempts</th><th>HTTP</th></tr></thead>
          <tbody>
            {deliveries.map((d) => (
              <tr key={d.id}>
                <td>{d.event_type}</td>
                <td><code>{d.payment_id.slice(0, 8)}</code></td>
                <td><Status value={d.status} /></td>
                <td>{d.attempts}</td>
                <td>{d.last_http_status || '—'}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </div>
  );
}

export default function Merchant({ api, wallets, reload, merchantIds, addMerchant }) {
  return (
    <section>
      <h2>Merchants</h2>
      <div className="grid">
        <CreateMerchant api={api} onCreated={addMerchant} />
        <PayMerchant api={api} wallets={wallets} reload={reload} />
      </div>
      <MyMerchant api={api} merchantIds={merchantIds} reload={reload} key={merchantIds.join()} />
    </section>
  );
}
