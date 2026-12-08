import { useCallback, useEffect, useMemo, useState } from 'react';
import { createApi } from './api.js';
import Auth from './Auth.jsx';
import Wallets from './Wallets.jsx';
import Send from './Send.jsx';
import Merchant from './Merchant.jsx';
import Activity from './Activity.jsx';
import { Notice } from './ui.jsx';

const TABS = ['Wallets', 'Send', 'Merchants', 'Activity'];

// sessionStorage, not localStorage: the JWT dies with the tab. Storage may be blocked, so guard it.
const store = {
  get: (k) => { try { return sessionStorage.getItem(k) || ''; } catch { return ''; } },
  set: (k, v) => { try { v ? sessionStorage.setItem(k, v) : sessionStorage.removeItem(k); } catch { /* ignore */ } },
};

export default function App() {
  const [token, setTokenState] = useState(() => store.get('finlab.token'));
  const [me, setMe] = useState(null);
  const [wallets, setWallets] = useState([]);
  const [tab, setTab] = useState('Wallets');
  const [version, setVersion] = useState(0);
  const [error, setError] = useState(null);
  const [merchantIds, setMerchantIds] = useState(() => JSON.parse(store.get('finlab.merchants') || '[]'));

  const setToken = useCallback((t) => { store.set('finlab.token', t); setTokenState(t); }, []);
  const api = useMemo(() => createApi(() => token, () => setToken('')), [token, setToken]);

  const reload = useCallback(() => setVersion((v) => v + 1), []);
  const addMerchant = (id) => {
    const next = [id, ...merchantIds.filter((m) => m !== id)];
    store.set('finlab.merchants', JSON.stringify(next));
    setMerchantIds(next);
  };

  useEffect(() => {
    if (!token) return;
    Promise.all([api.me(), api.wallets()])
      .then(([u, ws]) => { setMe(u); setWallets(ws); setError(null); })
      .catch(setError);
  }, [api, token, version]);

  if (!token) return <Auth api={api} onToken={setToken} />;

  return (
    <div className="app">
      <header className="topbar">
        <strong>FinLab</strong>
        <nav>
          {TABS.map((t) => (
            <button key={t} className={t === tab ? 'tab active' : 'tab'} onClick={() => setTab(t)}>{t}</button>
          ))}
        </nav>
        <span className="muted">{me?.full_name}</span>
        <button className="link" onClick={() => setToken('')}>Sign out</button>
      </header>
      <main>
        <Notice error={error} />
        {tab === 'Wallets' && <Wallets api={api} wallets={wallets} reload={reload} />}
        {tab === 'Send' && <Send api={api} wallets={wallets} reload={reload} />}
        {tab === 'Merchants' && <Merchant api={api} wallets={wallets} reload={reload} merchantIds={merchantIds} addMerchant={addMerchant} />}
        {tab === 'Activity' && <Activity api={api} version={version} />}
      </main>
    </div>
  );
}
