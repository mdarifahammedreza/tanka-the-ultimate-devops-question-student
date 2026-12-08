import test from 'node:test';
import assert from 'node:assert/strict';
import { isValidIdempotencyKey, requireIdempotencyKey } from '../src/idempotency.js';

test('accepts 8-64 chars of [A-Za-z0-9_-]', () => {
  for (const k of ['abcd1234', 'a_b-c_d-1', 'x'.repeat(64)]) assert.ok(isValidIdempotencyKey(k), k);
});

test('rejects short, long, and illegal characters', () => {
  for (const k of ['short', 'x'.repeat(65), 'has space1', 'semi;colon1', 'new\nline123', '', undefined, 12345678]) {
    assert.equal(isValidIdempotencyKey(k), false, String(k));
  }
});

test('requireIdempotencyKey distinguishes missing from malformed', () => {
  assert.throws(() => requireIdempotencyKey(undefined), { code: 'idempotency_key_required', status: 400 });
  assert.throws(() => requireIdempotencyKey('bad'), { code: 'idempotency_key_invalid', status: 400 });
  assert.equal(requireIdempotencyKey('good-key-1'), 'good-key-1');
});
