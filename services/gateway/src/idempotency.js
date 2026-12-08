import { badRequest } from './errors.js';

const KEY_RE = /^[A-Za-z0-9_-]{8,64}$/;

export function isValidIdempotencyKey(key) {
  return typeof key === 'string' && KEY_RE.test(key);
}

// DESIGN rule 9; re-checked here even though the OpenAPI validator also enforces it (rule 10).
export function requireIdempotencyKey(value) {
  if (value === undefined || value === '') {
    throw badRequest('idempotency_key_required', 'Idempotency-Key header is required');
  }
  if (!isValidIdempotencyKey(value)) {
    throw badRequest('idempotency_key_invalid', 'Idempotency-Key must be 8-64 chars of [A-Za-z0-9_-]');
  }
  return value;
}
