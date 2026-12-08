import { badRequest } from './errors.js';
import { requireIdempotencyKey } from './idempotency.js';

const ID_RE = /^[A-Za-z0-9-]{1,64}$/;
const BAD_TEXT_RE = /[\p{Cc}<>]/u;
export const MAX_AMOUNT_MINOR = 100_000_000;
const CURRENCIES = new Set(['USD', 'BDT']);

export function checkId(value, field) {
  if (typeof value !== 'string' || !ID_RE.test(value)) throw badRequest('invalid_id', `${field} is not a valid id`);
  return value;
}

export function checkAmount(value) {
  if (!Number.isInteger(value) || value < 1 || value > MAX_AMOUNT_MINOR) {
    throw badRequest('invalid_amount', `amount_minor must be an integer in 1..${MAX_AMOUNT_MINOR}`);
  }
  return value;
}

export function checkCurrency(value) {
  if (!CURRENCIES.has(value)) throw badRequest('invalid_currency', 'currency must be USD or BDT');
  return value;
}

export function checkNote(value) {
  const note = value ?? '';
  if (typeof note !== 'string' || note.length > 140 || BAD_TEXT_RE.test(note)) {
    throw badRequest('invalid_note', 'note must be at most 140 chars without control characters or angle brackets');
  }
  return note;
}

export function checkLimit(value) {
  if (value === undefined || value === null) return 20;
  if (!Number.isInteger(value) || value < 1 || value > 100) throw badRequest('invalid_limit', 'limit must be 1..100');
  return value;
}

// Shared by the GraphQL mutations, which do not pass through the OpenAPI validator.
export function checkTransferInput(input) {
  return {
    key: requireIdempotencyKey(input.idempotencyKey),
    from_wallet_id: checkId(input.fromWalletId, 'fromWalletId'),
    to_wallet_id: checkId(input.toWalletId, 'toWalletId'),
    amount_minor: checkAmount(input.amountMinor),
    currency: checkCurrency(input.currency),
    note: checkNote(input.note),
  };
}

export function checkPayMerchantInput(input) {
  return {
    key: requireIdempotencyKey(input.idempotencyKey),
    from_wallet_id: checkId(input.fromWalletId, 'fromWalletId'),
    merchant_id: checkId(input.merchantId, 'merchantId'),
    amount_minor: checkAmount(input.amountMinor),
    currency: checkCurrency(input.currency),
    note: checkNote(input.note),
  };
}
