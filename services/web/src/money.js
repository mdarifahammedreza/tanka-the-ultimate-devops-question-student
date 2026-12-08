// Money is always integer minor units on the wire (DESIGN rule 8). Never use floats for amounts.
const SYMBOLS = { USD: '$', BDT: '৳' };
export const MAX_MINOR = 100_000_000;

export function formatMinor(minor, currency) {
  const n = Number(minor) || 0;
  const sign = n < 0 ? '-' : '';
  const abs = Math.abs(n);
  const major = Math.floor(abs / 100).toLocaleString('en-US');
  const cents = String(abs % 100).padStart(2, '0');
  return `${sign}${SYMBOLS[currency] ?? ''}${major}.${cents}${SYMBOLS[currency] ? '' : ` ${currency}`}`;
}

// "12.5" -> 1250. Returns null for anything that is not a positive amount with at most 2 decimals.
export function parseMajor(text) {
  const m = /^\s*(\d{1,7})(?:\.(\d{1,2}))?\s*$/.exec(String(text));
  if (!m) return null;
  const minor = Number(m[1]) * 100 + Number((m[2] || '0').padEnd(2, '0'));
  return minor > 0 && minor <= MAX_MINOR ? minor : null;
}

export function newIdempotencyKey(prefix = 'web') {
  return `${prefix}-${crypto.randomUUID()}`;
}
