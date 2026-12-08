import { Router } from 'express';
import { sendOk, sendError } from '../envelope.js';
import { AppError } from '../errors.js';

export function opsRoutes({ backends, redis, registry }) {
  const r = Router();

  r.get('/healthz', (_req, res) => sendOk(res, { status: 'ok' }));

  r.get('/readyz', async (_req, res) => {
    const checks = await backends.checkAll();
    checks.redis = await redis.ping().then((p) => p === 'PONG', () => false);
    const failing = Object.keys(checks).filter((k) => !checks[k]);
    if (failing.length > 0) {
      return sendError(res, new AppError(503, 'internal', 'not_ready', `not ready: ${failing.join(', ')}`));
    }
    sendOk(res, { status: 'ready', checks });
  });

  r.get('/metrics', async (_req, res) => {
    res.set('Content-Type', registry.contentType);
    res.send(await registry.metrics());
  });

  return r;
}
