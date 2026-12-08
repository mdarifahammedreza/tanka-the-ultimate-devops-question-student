import test from 'node:test';
import assert from 'node:assert/strict';
import { okBody, errorBody, ERROR_TYPES } from '../src/envelope.js';
import { mapError } from '../src/errors.js';
import { startApp } from './helpers.js';

test('okBody has exactly data and request_id', () => {
  assert.deepEqual(okBody({ a: 1 }, 'rid'), { data: { a: 1 }, request_id: 'rid' });
});

test('errorBody has exactly the error object with four fields', () => {
  const body = errorBody({ type: 'not_found', code: 'x', message: 'm', status: 404 }, 'rid');
  assert.deepEqual(body, { error: { type: 'not_found', code: 'x', message: 'm', request_id: 'rid' } });
});

test('every mapped error type is a documented envelope type', () => {
  assert.ok(ERROR_TYPES.includes(mapError(new Error('x')).type));
});

test('healthz and unknown routes use the envelope and echo X-Request-Id', async () => {
  const app = await startApp();
  try {
    const ok = await fetch(`${app.base}/healthz`, { headers: { 'X-Request-Id': 'abcd-1234-efgh' } });
    assert.equal(ok.headers.get('x-request-id'), 'abcd-1234-efgh');
    assert.deepEqual(await ok.json(), { data: { status: 'ok' }, request_id: 'abcd-1234-efgh' });

    const bad = await fetch(`${app.base}/nope`, { headers: { 'X-Request-Id': 'bad id!' } });
    assert.equal(bad.status, 404);
    const body = await bad.json();
    assert.equal(body.error.type, 'not_found');
    assert.match(body.error.request_id, /^[A-Za-z0-9-]{8,64}$/);
    assert.equal(bad.headers.get('x-request-id'), body.error.request_id);
  } finally {
    await app.close();
  }
});
