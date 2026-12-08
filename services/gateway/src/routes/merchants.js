import { Router } from 'express';
import { sendOk } from '../envelope.js';
import { ctxOf, getOwnedMerchant, limitOf } from './helpers.js';

export function merchantRoutes({ backends }) {
  const r = Router();

  r.post('/merchants', async (req, res) => {
    const { name, webhook_url, currency } = req.body;
    const { merchant, webhook_secret } = await backends.call(
      'payment',
      'CreateMerchant',
      { owner_user_id: req.userId, name, webhook_url, currency },
      ctxOf(res),
    );
    sendOk(res, { merchant, webhook_secret }, 201);
  });

  r.get('/merchants/:id', async (req, res) => {
    sendOk(res, await getOwnedMerchant(backends, req.params.id, req.userId, ctxOf(res)));
  });

  r.get('/merchants/:id/deliveries', async (req, res) => {
    const ctx = ctxOf(res);
    await getOwnedMerchant(backends, req.params.id, req.userId, ctx);
    const { deliveries } = await backends.call(
      'notify',
      'ListDeliveries',
      { merchant_id: req.params.id, limit: limitOf(req.query) },
      ctx,
    );
    sendOk(res, deliveries);
  });

  return r;
}
