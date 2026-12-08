import { useState } from 'react';
import { formatMinor } from './money.js';

export function Money({ minor, currency }) {
  return <span className="money">{formatMinor(minor, currency)}</span>;
}

export function Status({ value }) {
  return <span className={`badge badge-${String(value).toLowerCase()}`}>{value}</span>;
}

export function Notice({ error, ok }) {
  if (error) {
    return (
      <p className="notice notice-error" role="alert">
        {error.message} <code>{error.code}</code>
        {error.requestId && <small> request_id {error.requestId}</small>}
      </p>
    );
  }
  return ok ? <p className="notice notice-ok">{ok}</p> : null;
}

export function Field({ label, ...props }) {
  return (
    <label className="field">
      <span>{label}</span>
      <input {...props} />
    </label>
  );
}

export function WalletSelect({ wallets, value, onChange, label = 'From wallet' }) {
  return (
    <label className="field">
      <span>{label}</span>
      <select value={value} onChange={(e) => onChange(e.target.value)} required>
        <option value="">Select…</option>
        {wallets.map((w) => (
          <option key={w.id} value={w.id}>
            {w.currency} · {formatMinor(w.balance_minor, w.currency)} · {w.id.slice(0, 8)}
          </option>
        ))}
      </select>
    </label>
  );
}

// Runs an async action, tracking busy/error/ok so every form handles failures the same way.
export function useAction() {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [ok, setOk] = useState('');
  async function run(fn, success) {
    setBusy(true);
    setError(null);
    setOk('');
    try {
      const result = await fn();
      setOk(typeof success === 'function' ? success(result) : success || '');
      return result;
    } catch (e) {
      setError(e);
      return null;
    } finally {
      setBusy(false);
    }
  }
  return { busy, error, ok, run };
}

export function Copy({ text }) {
  const [done, setDone] = useState(false);
  return (
    <button type="button" className="link" onClick={() => navigator.clipboard?.writeText(text).then(() => setDone(true))}>
      {done ? 'copied' : 'copy'}
    </button>
  );
}
