import test from 'node:test';
import assert from 'node:assert/strict';
import jwt from 'jsonwebtoken';
import { authenticate, signToken, verifyBearer } from '../src/middleware/auth.js';
import { fakeBackends, startApp } from './helpers.js';

const SECRET = 's'.repeat(40);

test('signed token verifies and yields the subject', () => {
  assert.equal(verifyBearer(`Bearer ${signToken('user-1', SECRET)}`, SECRET), 'user-1');
});

test('token expires in one hour', () => {
  const claims = jwt.decode(signToken('u', SECRET));
  assert.equal(claims.exp - claims.iat, 3600);
});

test('rejects missing header, wrong scheme, tampered, expired, wrong alg, none alg', () => {
  const good = signToken('u', SECRET);
  const expired = jwt.sign({}, SECRET, { algorithm: 'HS256', subject: 'u', expiresIn: -10 });
  const hs512 = jwt.sign({}, SECRET, { algorithm: 'HS512', subject: 'u' });
  const none = jwt.sign({ sub: 'u' }, '', { algorithm: 'none' });
  for (const h of [undefined, '', `Basic ${good}`, `Bearer ${good}x`, `Bearer ${expired}`, `Bearer ${hs512}`, `Bearer ${none}`]) {
    assert.throws(() => verifyBearer(h, SECRET), (e) => e.status === 401 && e.type === 'unauthenticated');
  }
});

test('middleware sets req.userId and skips /v1/auth/*', () => {
  const mw = authenticate(SECRET);
  const req = { originalUrl: '/v1/me', get: () => `Bearer ${signToken('u9', SECRET)}` };
  mw(req, {}, () => {});
  assert.equal(req.userId, 'u9');

  const pub = { originalUrl: '/v1/auth/login', get: () => undefined };
  let called = false;
  mw(pub, {}, () => { called = true; });
  assert.ok(called && pub.userId === undefined);
});

test('protected route without token returns 401 envelope; user id comes from JWT not body', async () => {
  const backends = fakeBackends({ 'wallet.CreateWallet': (r) => ({ wallet: { id: 'w', owner_id: r.owner_id } }) });
  const app = await startApp({ backends });
  try {
    const anon = await fetch(`${app.base}/v1/wallets`);
    assert.equal(anon.status, 401);
    assert.equal((await anon.json()).error.type, 'unauthenticated');

    const res = await fetch(`${app.base}/v1/wallets`, {
      method: 'POST',
      headers: { 'content-type': 'application/json', authorization: `Bearer ${signToken('real-user', 'x'.repeat(40))}` },
      body: JSON.stringify({ currency: 'USD' }),
    });
    assert.equal(res.status, 201);
    assert.equal(backends.calls[0].req.owner_id, 'real-user');
    assert.ok(backends.calls[0].ctx.requestId);
  } finally {
    await app.close();
  }
});
