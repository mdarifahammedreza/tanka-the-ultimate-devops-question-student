import { useState } from 'react';
import { parseMajor, newIdempotencyKey } from './money.js';
import { Copy, Field, Money, Notice, useAction } from './ui.jsx';

function Entries({ api, wallet }) {
  const [entries, setEntries] = useState(null);
  const { error, run } = useAction();
  if (!entries) {
    return <button className="link" onClick={() => run(async () => setEntries(await api.entries(wallet.id)))}>Show ledger</button>;
  }
  return (
    <>
      <Notice error={error} />
      <table>
        <tbody>
          {entries.map((e) => (
            <tr key={e.id}>
              <td>{new Date(e.created_at).toLocaleString()}</td>
              <td>{e.reference}</td>
              <td className={e.amount_minor < 0 ? 'neg' : 'pos'}><Money minor={e.amount_minor} currency={wallet.currency} /></td>
            </tr>
          ))}
        </tbody>
      </table>
      {entries.length === 0 && <p className="muted">No entries yet.</p>}
    </>
  );
}

function WalletCard({ api, wallet, onChange }) {
  const [amount, setAmount] = useState('');
  const { busy, error, ok, run } = useAction();

  async function deposit(e) {
    e.preventDefault();
    const minor = parseMajor(amount);
    if (minor === null) return run(() => Promise.reject({ message: 'Enter an amount like 25 or 25.50', code: 'invalid_amount' }));
    await run(() => api.deposit(wallet.id, minor, newIdempotencyKey('dep')), 'Deposited');
    setAmount('');
    onChange();
  }

  return (
    <article className="card wallet">
      <header>
        <span className="pill">{wallet.currency}</span>
        <small className="muted">{wallet.id} <Copy text={wallet.id} /></small>
      </header>
      <p className="balance"><Money minor={wallet.balance_minor} currency={wallet.currency} /></p>
      <form className="row" onSubmit={deposit}>
        <Field label="Top up" inputMode="decimal" placeholder="100.00" value={amount} onChange={(e) => setAmount(e.target.value)} />
        <button disabled={busy}>Add money</button>
      </form>
      <Notice error={error} ok={ok} />
      <Entries api={api} wallet={wallet} key={wallet.balance_minor} />
    </article>
  );
}

export default function Wallets({ api, wallets, reload }) {
  const [currency, setCurrency] = useState('USD');
  const { busy, error, run } = useAction();
  return (
    <section>
      <div className="row toolbar">
        <h2>Your wallets</h2>
        <select value={currency} onChange={(e) => setCurrency(e.target.value)}>
          <option>USD</option>
          <option>BDT</option>
        </select>
        <button disabled={busy} onClick={() => run(async () => { await api.createWallet(currency); reload(); })}>New wallet</button>
      </div>
      <Notice error={error} />
      {wallets.length === 0 && <p className="muted">No wallets yet. Create one, then add money.</p>}
      <div className="grid">
        {wallets.map((w) => <WalletCard key={w.id} api={api} wallet={w} onChange={reload} />)}
      </div>
    </section>
  );
}
