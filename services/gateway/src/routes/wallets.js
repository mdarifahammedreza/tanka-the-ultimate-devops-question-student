import { Router } from 'express';
import { sendOk } from '../envelope.js';
import { requireIdempotencyKey } from '../idempotency.js';
import { ctxOf, limitOf } from './helpers.js';

export function walletRoutes({ backends }) {
  const r = Router();

  r.post('/wallets', async (req, res) => {
    const { wallet } = await backends.call(
      'wallet',
      'CreateWallet',
      { owner_id: req.userId, currency: req.body.currency },
      ctxOf(res),
    );
    sendOk(res, wallet, 201);
  });

  r.get('/wallets', async (req, res) => {
    const { wallets } = await backends.call('wallet', 'ListWallets', { owner_id: req.userId }, ctxOf(res));
    sendOk(res, wallets);
  });

  r.get('/wallets/:id', async (req, res) => {
    const { wallet } = await backends.call(
      'wallet',
      'GetWallet',
      { wallet_id: req.params.id, acting_user_id: req.userId },
      ctxOf(res),
    );
    sendOk(res, wallet);
  });

  r.get('/wallets/:id/entries', async (req, res) => {
    const { entries } = await backends.call(
      'wallet',
      'ListEntries',
      { wallet_id: req.params.id, acting_user_id: req.userId, limit: limitOf(req.query) },
      ctxOf(res),
    );
    sendOk(res, entries);
  });

  r.post('/wallets/:id/deposits', async (req, res) => {
    const key = requireIdempotencyKey(req.get('idempotency-key'));
    const { txn_id, wallet } = await backends.call(
      'wallet',
      'Deposit',
      {
        idempotency_key: key,
        acting_user_id: req.userId,
        wallet_id: req.params.id,
        amount_minor: req.body.amount_minor,
        reference: req.body.reference || '',
      },
      ctxOf(res),
    );
    sendOk(res, { txn_id, wallet }, 201);
  });

  return r;
}
