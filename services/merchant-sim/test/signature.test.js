import test from 'node:test';
import assert from 'node:assert/strict';
import pino from 'pino';
import { sign, verify } from '../src/signature.js';
import { createApp } from '../src/app.js';

const SECRET = 'whsec_test_secret';
const NOW = 1_700_000_000_000;
const raw = Buffer.from('{"id":"evt-1","type":"payments.completed","data":{}}');
const header = (t, body = raw, secret = SECRET) => `t=${t},v1=${sign(secret, t, body)}`;

test('accepts a correct signature within tolerance', () => {
  assert.deepEqual(verify({ header: header(NOW / 1000), rawBody: raw, secret: SECRET, now: NOW }), { ok: true });
  assert.ok(verify({ header: header(NOW / 1000 - 300), rawBody: raw, secret: SECRET, now: NOW }).ok);
});

test('rejects wrong secret, tampered body, and bad formats', () => {
  const t = NOW / 1000;
  const cases = [
    [header(t, raw, 'other-secret'), raw, 'signature_mismatch'],
    [header(t), Buffer.from('{"id":"evt-2"}'), 'signature_mismatch'],
    [undefined, raw, 'malformed_signature'],
    ['t=abc,v1=zz', raw, 'malformed_signature'],
    [`t=${t},v1=${'0'.repeat(63)}`, raw, 'malformed_signature'],
  ];
  for (const [h, body, reason] of cases) {
    assert.deepEqual(verify({ header: h, rawBody: body, secret: SECRET, now: NOW }), { ok: false, reason });
  }
});

test('rejects stale and future timestamps beyond 300s', () => {
  for (const t of [NOW / 1000 - 301, NOW / 1000 + 301]) {
    assert.equal(verify({ header: header(t), rawBody: raw, secret: SECRET, now: NOW }).reason, 'timestamp_out_of_tolerance');
  }
});

test('rejects everything while no secret is configured', () => {
  assert.equal(verify({ header: header(NOW / 1000), rawBody: raw, secret: '', now: NOW }).reason, 'secret_not_configured');
});

async function start(opts = {}) {
  const app = createApp({ logger: pino({ level: 'silent' }), adminToken: 'admin-token', initialSecret: SECRET, ...opts });
  const server = await new Promise((r) => { const s = app.listen(0, '127.0.0.1', () => r(s)); });
  return { base: `http://127.0.0.1:${server.address().port}`, close: () => new Promise((r) => server.close(r)) };
}

test('POST /webhooks: bad signature gets 401 envelope, good one is stored and listed', async () => {
  const s = await start();
  try {
    const t = Math.floor(Date.now() / 1000);
    const bad = await fetch(`${s.base}/webhooks`, { method: 'POST', headers: { 'x-finlab-signature': `t=${t},v1=${'a'.repeat(64)}` }, body: raw });
    assert.equal(bad.status, 401);
    assert.equal((await bad.json()).error.type, 'unauthenticated');

    const good = await fetch(`${s.base}/webhooks`, { method: 'POST', headers: { 'x-finlab-signature': header(t), 'x-finlab-event-id': 'evt-1' }, body: raw });
    assert.equal(good.status, 200);
    assert.equal((await good.json()).data.received, true);

    const events = (await (await fetch(`${s.base}/events`)).json()).data;
    assert.equal(events.length, 1);
    assert.equal(events[0].event.id, 'evt-1');
  } finally {
    await s.close();
  }
});

test('PUT /config needs the admin token and changes the secret', async () => {
  const s = await start();
  try {
    const put = (token, secret) =>
      fetch(`${s.base}/config`, { method: 'PUT', headers: { 'content-type': 'application/json', ...(token && { 'x-admin-token': token }) }, body: JSON.stringify({ secret }) });
    assert.equal((await put(undefined, 'newsecret123')).status, 401);
    assert.equal((await put('wrong', 'newsecret123')).status, 401);
    assert.equal((await put('admin-token', 'x')).status, 400);
    assert.equal((await put('admin-token', 'newsecret123')).status, 200);

    const t = Math.floor(Date.now() / 1000);
    const old = await fetch(`${s.base}/webhooks`, { method: 'POST', headers: { 'x-finlab-signature': header(t) }, body: raw });
    assert.equal(old.status, 401);
    const fresh = await fetch(`${s.base}/webhooks`, { method: 'POST', headers: { 'x-finlab-signature': header(t, raw, 'newsecret123') }, body: raw });
    assert.equal(fresh.status, 200);
  } finally {
    await s.close();
  }
});

test('FAIL_RATE=1 returns 500 for validly signed webhooks without storing them', async () => {
  const s = await start({ failRate: 1 });
  try {
    const t = Math.floor(Date.now() / 1000);
    const res = await fetch(`${s.base}/webhooks`, { method: 'POST', headers: { 'x-finlab-signature': header(t) }, body: raw });
    assert.equal(res.status, 500);
    assert.deepEqual((await (await fetch(`${s.base}/events`)).json()).data, []);
  } finally {
    await s.close();
  }
});
