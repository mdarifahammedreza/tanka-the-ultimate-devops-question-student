import { notFound } from '../errors.js';

export const ctxOf = (res) => ({ requestId: res.locals.requestId });

// Owner-only merchant lookup: someone else's merchant is indistinguishable from a missing one.
export async function getOwnedMerchant(backends, merchantId, userId, ctx) {
  const { merchant } = await backends.call('payment', 'GetMerchant', { merchant_id: merchantId }, ctx);
  if (!merchant || merchant.owner_user_id !== userId) throw notFound('merchant not found');
  return merchant;
}

export function limitOf(query) {
  const n = Number(query.limit);
  return Number.isInteger(n) ? n : 0;
}
