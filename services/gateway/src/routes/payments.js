import { Router } from 'express';
import { sendOk } from '../envelope.js';
import { requireIdempotencyKey } from '../idempotency.js';
import { ctxOf, limitOf } from './helpers.js';

export function paymentRoutes({ backends }) {
  const r = Router();

  r.post('/transfers', async (req, res) => {
    const key = requireIdempotencyKey(req.get('idempotency-key'));
    const { from_wallet_id, to_wallet_id, amount_minor, currency, note } = req.body;
    const { payment } = await backends.call(
      'payment',
      'Transfer',
      {
        idempotency_key: key,
        user_id: req.userId,
        from_wallet_id,
        to_wallet_id,
        amount_minor,
        currency,
        note: note || '',
      },
      ctxOf(res),
    );
    sendOk(res, payment, 201);
  });

  r.post('/merchant-payments', async (req, res) => {
    const key = requireIdempotencyKey(req.get('idempotency-key'));
    const { from_wallet_id, merchant_id, amount_minor, currency, note } = req.body;
    const { payment } = await backends.call(
      'payment',
      'PayMerchant',
      {
        idempotency_key: key,
        user_id: req.userId,
        from_wallet_id,
        merchant_id,
        amount_minor,
        currency,
        note: note || '',
      },
      ctxOf(res),
    );
    sendOk(res, payment, 201);
  });

  r.post('/payments/:id/refund', async (req, res) => {
    const key = requireIdempotencyKey(req.get('idempotency-key'));
    const { payment } = await backends.call(
      'payment',
      'Refund',
      { idempotency_key: key, user_id: req.userId, payment_id: req.params.id },
      ctxOf(res),
    );
    sendOk(res, payment);
  });

  r.get('/payments', async (req, res) => {
    const { payments } = await backends.call(
      'payment',
      'ListPayments',
      { user_id: req.userId, limit: limitOf(req.query) },
      ctxOf(res),
    );
    sendOk(res, payments);
  });

  r.get('/payments/:id', async (req, res) => {
    const { payment } = await backends.call(
      'payment',
      'GetPayment',
      { payment_id: req.params.id, user_id: req.userId },
      ctxOf(res),
    );
    sendOk(res, payment);
  });

  return r;
}
