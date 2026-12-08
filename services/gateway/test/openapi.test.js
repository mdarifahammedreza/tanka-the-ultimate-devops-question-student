import test from 'node:test';
import assert from 'node:assert/strict';
import { signToken } from '../src/middleware/auth.js';
import { fakeBackends, fakeRedis, startApp } from './helpers.js';

const json = { 'content-type': 'application/json' };
const authed = () => ({ ...json, authorization: `Bearer ${signToken('u1', 'x'.repeat(40))}` });

test('register with a bad body is rejected by the validator before any backend call', async () => {
  const backends = fakeBackends();
  const app = await startApp({ backends });
  try {
    const res = await fetch(`${app.base}/v1/auth/register`, {
      method: 'POST',
      headers: json,
      body: JSON.stringify({ email: 'not-an-email', password: 'short', full_name: '', extra: 1 }),
    });
    assert.equal(res.status, 400);
    const body = await res.json();
    assert.equal(body.error.type, 'invalid_request');
    assert.equal(body.error.code, 'validation_failed');
    assert.ok(body.error.request_id);
    assert.equal(backends.calls.length, 0);
  } finally {
    await app.close();
  }
});

test('malformed JSON uses the envelope', async () => {
  const app = await startApp();
  try {
    const res = await fetch(`${app.base}/v1/auth/login`, { method: 'POST', headers: json, body: '{nope' });
    assert.equal(res.status, 400);
    assert.equal((await res.json()).error.code, 'malformed_json');
  } finally {
    await app.close();
  }
});

test('money routes require a valid Idempotency-Key and a sane amount', async () => {
  const backends = fakeBackends({ 'payment.Transfer': (r) => ({ payment: { id: 'p1', idempotency_key: r.idempotency_key } }) });
  const app = await startApp({ backends });
  const body = { from_wallet_id: 'a1', to_wallet_id: 'b2', amount_minor: 500, currency: 'USD' };
  const post = (headers, b = body) =>
    fetch(`${app.base}/v1/transfers`, { method: 'POST', headers, body: JSON.stringify(b) });
  try {
    assert.equal((await post(authed())).status, 400);
    assert.equal((await post({ ...authed(), 'idempotency-key': 'bad key!' })).status, 400);
    assert.equal((await post({ ...authed(), 'idempotency-key': 'key-12345' }, { ...body, amount_minor: 0 })).status, 400);
    assert.equal((await post({ ...authed(), 'idempotency-key': 'key-12345' }, { ...body, currency: 'EUR' })).status, 400);
    assert.equal(backends.calls.length, 0);

    const ok = await post({ ...authed(), 'idempotency-key': 'key-12345' });
    assert.equal(ok.status, 201);
    const data = await ok.json();
    assert.equal(data.data.idempotency_key, 'key-12345');
    assert.equal(backends.calls[0].req.user_id, 'u1');
  } finally {
    await app.close();
  }
});

test('backend FAILED_PRECONDITION surfaces as 422 with the code', async () => {
  const backends = fakeBackends({
    'payment.Transfer': () => { throw Object.assign(new Error('x'), { code: 9, details: 'insufficient_funds' }); },
  });
  const app = await startApp({ backends });
  try {
    const res = await fetch(`${app.base}/v1/transfers`, {
      method: 'POST',
      headers: { ...authed(), 'idempotency-key': 'key-12345' },
      body: JSON.stringify({ from_wallet_id: 'a1', to_wallet_id: 'b2', amount_minor: 5, currency: 'USD' }),
    });
    assert.equal(res.status, 422);
    assert.equal((await res.json()).error.code, 'insufficient_funds');
  } finally {
    await app.close();
  }
});

test('merchant lookups for someone else return 404', async () => {
  const backends = fakeBackends({ 'payment.GetMerchant': () => ({ merchant: { id: 'm1', owner_user_id: 'other' } }) });
  const app = await startApp({ backends });
  try {
    const res = await fetch(`${app.base}/v1/merchants/m1`, { headers: authed() });
    assert.equal(res.status, 404);
  } finally {
    await app.close();
  }
});

test('rate limiter returns 429 envelope when over the limit', async () => {
  const app = await startApp({ redis: fakeRedis({ eval: async () => 101 }) });
  try {
    const res = await fetch(`${app.base}/v1/me`, { headers: authed() });
    assert.equal(res.status, 429);
    assert.equal((await res.json()).error.type, 'rate_limited');
  } finally {
    await app.close();
  }
});

test('graphql enforces depth, auth, and stamps request_id', async () => {
  const backends = fakeBackends({ 'user.GetUser': () => ({ user: { id: 'u1', email: 'a@b.c', full_name: 'A', kyc_tier: 1, created_at: 't' } }) });
  const app = await startApp({ backends });
  const gql = (query) =>
    fetch(`${app.base}/graphql`, { method: 'POST', headers: { ...authed(), accept: 'application/json' }, body: JSON.stringify({ query }) });
  try {
    const noAuth = await fetch(`${app.base}/graphql`, { method: 'POST', headers: json, body: '{"query":"{me{id}}"}' });
    assert.equal(noAuth.status, 401);

    const ok = await (await gql('{ me { id email } }')).json();
    assert.equal(ok.data.me.id, 'u1');
    assert.ok(ok.extensions.request_id);

    const deep = await (await gql('{ a { b { c { d { e { f { g } } } } } } }')).json();
    assert.match(deep.errors[0].message, /too deep/);
    assert.ok(deep.errors[0].extensions.request_id);
  } finally {
    await app.close();
  }
});
