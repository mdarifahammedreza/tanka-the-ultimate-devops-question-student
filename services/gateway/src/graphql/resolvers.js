import { GraphQLError } from 'graphql';
import { mapError } from '../errors.js';
import { checkId, checkLimit, checkPayMerchantInput, checkTransferInput } from '../validation.js';

function toGraphQLError(err) {
  const mapped = mapError(err);
  return new GraphQLError(mapped.message, {
    extensions: { type: mapped.type, code: mapped.code, http_status: mapped.status },
  });
}

// Every resolver goes through here so backend errors never surface raw.
function guarded(fn) {
  return async (args, ctx) => {
    try {
      return await fn(args, ctx);
    } catch (err) {
      throw toGraphQLError(err);
    }
  };
}

export function createRoot(backends) {
  const call = (ctx, svc, method, req) => backends.call(svc, method, req, { requestId: ctx.requestId });

  return {
    me: guarded(async (_a, ctx) => (await call(ctx, 'user', 'GetUser', { id: ctx.userId })).user),
    wallets: guarded(async (_a, ctx) => (await call(ctx, 'wallet', 'ListWallets', { owner_id: ctx.userId })).wallets),
    wallet: guarded(async ({ id }, ctx) =>
      (await call(ctx, 'wallet', 'GetWallet', { wallet_id: checkId(id, 'id'), acting_user_id: ctx.userId })).wallet),
    entries: guarded(async ({ walletId, limit }, ctx) =>
      (await call(ctx, 'wallet', 'ListEntries', {
        wallet_id: checkId(walletId, 'walletId'),
        acting_user_id: ctx.userId,
        limit: checkLimit(limit),
      })).entries),
    payments: guarded(async ({ limit }, ctx) =>
      (await call(ctx, 'payment', 'ListPayments', { user_id: ctx.userId, limit: checkLimit(limit) })).payments),
    payment: guarded(async ({ id }, ctx) =>
      (await call(ctx, 'payment', 'GetPayment', { payment_id: checkId(id, 'id'), user_id: ctx.userId })).payment),
    deliveries: guarded(async ({ merchantId, limit }, ctx) => {
      const id = checkId(merchantId, 'merchantId');
      const { merchant } = await call(ctx, 'payment', 'GetMerchant', { merchant_id: id });
      if (!merchant || merchant.owner_user_id !== ctx.userId) {
        throw new GraphQLError('merchant not found', { extensions: { type: 'not_found', code: 'not_found', http_status: 404 } });
      }
      return (await call(ctx, 'notify', 'ListDeliveries', { merchant_id: id, limit: checkLimit(limit) })).deliveries;
    }),
    transfer: guarded(async ({ input }, ctx) => {
      const { key, ...rest } = checkTransferInput(input);
      const res = await call(ctx, 'payment', 'Transfer', { idempotency_key: key, user_id: ctx.userId, ...rest });
      return res.payment;
    }),
    payMerchant: guarded(async ({ input }, ctx) => {
      const { key, ...rest } = checkPayMerchantInput(input);
      const res = await call(ctx, 'payment', 'PayMerchant', { idempotency_key: key, user_id: ctx.userId, ...rest });
      return res.payment;
    }),
  };
}
