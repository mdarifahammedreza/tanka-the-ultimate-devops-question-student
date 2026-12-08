import test from 'node:test';
import assert from 'node:assert/strict';
import { status as G } from '@grpc/grpc-js';
import { AppError, mapError } from '../src/errors.js';

const grpcErr = (code, details = 'boom') => Object.assign(new Error(details), { code, details });

const cases = [
  [G.INVALID_ARGUMENT, 400, 'invalid_request', 'invalid_argument'],
  [G.UNAUTHENTICATED, 401, 'unauthenticated', 'unauthenticated'],
  [G.PERMISSION_DENIED, 403, 'forbidden', 'permission_denied'],
  [G.NOT_FOUND, 404, 'not_found', 'not_found'],
  [G.ALREADY_EXISTS, 409, 'conflict', 'already_exists'],
  [G.RESOURCE_EXHAUSTED, 429, 'rate_limited', 'resource_exhausted'],
  [G.UNAVAILABLE, 503, 'internal', 'unavailable'],
  [G.DEADLINE_EXCEEDED, 503, 'internal', 'timeout'],
  [G.INTERNAL, 500, 'internal', 'internal'],
  [G.UNKNOWN, 500, 'internal', 'internal'],
];

for (const [code, status, type, errCode] of cases) {
  test(`grpc ${G[code]} maps to ${status}/${type}`, () => {
    const m = mapError(grpcErr(code));
    assert.equal(m.status, status);
    assert.equal(m.type, type);
    assert.equal(m.code, errCode);
  });
}

test('FAILED_PRECONDITION uses the gRPC message as code', () => {
  const m = mapError(grpcErr(G.FAILED_PRECONDITION, 'insufficient_funds'));
  assert.deepEqual([m.status, m.type, m.code], [422, 'invalid_request', 'insufficient_funds']);
});

test('FAILED_PRECONDITION with a free-text message falls back to a safe code', () => {
  assert.equal(mapError(grpcErr(G.FAILED_PRECONDITION, 'Wallet X is frozen!')).code, 'failed_precondition');
});

test('5xx mappings never leak backend details', () => {
  assert.doesNotMatch(mapError(grpcErr(G.INTERNAL, 'pq: password authentication failed')).message, /pq:/);
  assert.doesNotMatch(mapError(grpcErr(G.UNAVAILABLE, 'dial tcp 10.0.0.3')).message, /10\.0/);
});

test('non-gRPC errors become generic 500 without stack or message', () => {
  const m = mapError(new TypeError('x is undefined'));
  assert.equal(m.status, 500);
  assert.equal(m.message, 'internal error');
});

test('AppError passes through unchanged', () => {
  const e = new AppError(418, 'invalid_request', 'teapot', 'no');
  assert.equal(mapError(e), e);
});
