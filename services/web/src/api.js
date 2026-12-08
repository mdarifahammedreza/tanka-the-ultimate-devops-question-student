// Thin client for the gateway. Every response is the platform envelope: {data} or {error}.
export class ApiError extends Error {
  constructor(status, error) {
    super(error?.message || `HTTP ${status}`);
    this.status = status;
    this.code = error?.code || 'unknown';
    this.requestId = error?.request_id;
  }
}

export function createApi(getToken, onUnauthorized) {
  async function call(method, path, { body, idempotencyKey } = {}) {
    const headers = { 'Content-Type': 'application/json' };
    const token = getToken();
    if (token) headers.Authorization = `Bearer ${token}`;
    if (idempotencyKey) headers['Idempotency-Key'] = idempotencyKey;
    const res = await fetch(path, { method, headers, body: body ? JSON.stringify(body) : undefined });
    const json = await res.json().catch(() => ({}));
    if (!res.ok) {
      if (res.status === 401 && token) onUnauthorized();
      throw new ApiError(res.status, json.error);
    }
    return json.data;
  }
  return {
    register: (b) => call('POST', '/v1/auth/register', { body: b }),
    login: (b) => call('POST', '/v1/auth/login', { body: b }),
    me: () => call('GET', '/v1/me'),
    wallets: () => call('GET', '/v1/wallets'),
    createWallet: (currency) => call('POST', '/v1/wallets', { body: { currency } }),
    entries: (id) => call('GET', `/v1/wallets/${encodeURIComponent(id)}/entries?limit=20`),
    deposit: (id, amount_minor, key) =>
      call('POST', `/v1/wallets/${encodeURIComponent(id)}/deposits`, { body: { amount_minor, reference: 'web top-up' }, idempotencyKey: key }),
    transfer: (b, key) => call('POST', '/v1/transfers', { body: b, idempotencyKey: key }),
    payments: () => call('GET', '/v1/payments?limit=50'),
    createMerchant: (b) => call('POST', '/v1/merchants', { body: b }),
    merchant: (id) => call('GET', `/v1/merchants/${encodeURIComponent(id)}`),
    deliveries: (id) => call('GET', `/v1/merchants/${encodeURIComponent(id)}/deliveries?limit=20`),
    payMerchant: (b, key) => call('POST', '/v1/merchant-payments', { body: b, idempotencyKey: key }),
    refund: (id, key) => call('POST', `/v1/payments/${encodeURIComponent(id)}/refund`, { idempotencyKey: key }),
  };
}
