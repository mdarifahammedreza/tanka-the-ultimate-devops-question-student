import { createHmac, timingSafeEqual } from 'node:crypto';

export const TOLERANCE_SECONDS = 300;

function parseHeader(header) {
  const parts = Object.fromEntries(
    String(header || '')
      .split(',')
      .map((p) => p.trim().split('='))
      .filter((kv) => kv.length === 2),
  );
  return { t: parts.t, v1: parts.v1 };
}

export function sign(secret, timestamp, rawBody) {
  return createHmac('sha256', secret).update(`${timestamp}.`).update(rawBody).digest('hex');
}

// Returns { ok: true } or { ok: false, reason }. Signature is checked before the clock so
// a forged header leaks nothing about tolerance handling.
export function verify({ header, rawBody, secret, now = Date.now() }) {
  if (!secret) return { ok: false, reason: 'secret_not_configured' };
  const { t, v1 } = parseHeader(header);
  if (!/^\d{1,12}$/.test(t || '') || !/^[0-9a-f]{64}$/.test(v1 || '')) {
    return { ok: false, reason: 'malformed_signature' };
  }
  const expected = Buffer.from(sign(secret, t, rawBody), 'hex');
  if (!timingSafeEqual(expected, Buffer.from(v1, 'hex'))) return { ok: false, reason: 'signature_mismatch' };
  if (Math.abs(now / 1000 - Number(t)) > TOLERANCE_SECONDS) return { ok: false, reason: 'timestamp_out_of_tolerance' };
  return { ok: true };
}
