import { useState } from 'react';
import { Field, Notice, useAction } from './ui.jsx';

export default function Auth({ api, onToken }) {
  const [mode, setMode] = useState('login');
  const [form, setForm] = useState({ email: '', password: '', full_name: '' });
  const { busy, error, run } = useAction();
  const set = (k) => (e) => setForm({ ...form, [k]: e.target.value });

  async function submit(e) {
    e.preventDefault();
    await run(async () => {
      if (mode === 'register') await api.register(form);
      const { token } = await api.login({ email: form.email, password: form.password });
      onToken(token);
    });
  }

  return (
    <main className="auth">
      <h1>FinLab</h1>
      <p className="muted">Wallets, transfers and merchant payments — a DevOps lab app.</p>
      <form className="card" onSubmit={submit}>
        <h2>{mode === 'login' ? 'Sign in' : 'Create account'}</h2>
        {mode === 'register' && <Field label="Full name" value={form.full_name} onChange={set('full_name')} required maxLength={100} />}
        <Field label="Email" type="email" value={form.email} onChange={set('email')} required autoComplete="email" />
        <Field label="Password (10+ characters)" type="password" value={form.password} onChange={set('password')} required minLength={10} autoComplete={mode === 'login' ? 'current-password' : 'new-password'} />
        <Notice error={error} />
        <button disabled={busy}>{busy ? 'Please wait…' : mode === 'login' ? 'Sign in' : 'Create account'}</button>
        <button type="button" className="link" onClick={() => setMode(mode === 'login' ? 'register' : 'login')}>
          {mode === 'login' ? 'New here? Create an account' : 'Have an account? Sign in'}
        </button>
      </form>
    </main>
  );
}
