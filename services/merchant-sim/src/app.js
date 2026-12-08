import { randomUUID } from 'node:crypto';
import express from 'express';
import client from 'prom-client';
import { timingSafeEqual } from 'node:crypto';
import { verify } from './signature.js';

const MAX_EVENTS = 100;

const body = (data, rid) => ({ data, request_id: rid });
const failure = (type, code, message, rid) => ({ error: { type, code, message, request_id: rid } });

function safeEqual(a, b) {
  const x = Buffer.from(String(a));
  const y = Buffer.from(String(b));
  return x.length === y.length && timingSafeEqual(x, y);
}

export function createApp({ logger, adminToken, initialSecret = '', failRate = 0, random = Math.random }) {
  const state = { secret: initialSecret, events: [] };
  const registry = new client.Registry();
  client.collectDefaultMetrics({ register: registry });
  const received = new client.Counter({
    name: 'merchant_sim_webhooks_total',
    help: 'Webhooks received by outcome',
    labelNames: ['outcome'],
    registers: [registry],
  });

  const app = express();
  app.disable('x-powered-by');

  app.use((req, res, next) => {
    res.locals.rid = randomUUID();
    res.set('X-Request-Id', res.locals.rid);
    res.on('finish', () =>
      logger.info({ request_id: res.locals.rid, method: req.method, path: req.path, status: res.statusCode }, 'request'),
    );
    next();
  });

  app.get('/healthz', (_req, res) => res.json(body({ status: 'ok' }, res.locals.rid)));

  app.get('/metrics', async (_req, res) => {
    res.set('Content-Type', registry.contentType);
    res.send(await registry.metrics());
  });

  // Raw bytes are required: the signature covers the body exactly as sent.
  app.post('/webhooks', express.raw({ type: () => true, limit: '1mb' }), (req, res) => {
    const rid = res.locals.rid;
    const rawBody = Buffer.isBuffer(req.body) ? req.body : Buffer.alloc(0);
    const result = verify({ header: req.get('x-finlab-signature'), rawBody, secret: state.secret });
    if (!result.ok) {
      received.inc({ outcome: 'rejected' });
      logger.warn({ request_id: rid, reason: result.reason }, 'webhook rejected');
      return res.status(401).json(failure('unauthenticated', result.reason, 'invalid webhook signature', rid));
    }
    let event;
    try {
      event = JSON.parse(rawBody.toString('utf8'));
    } catch {
      received.inc({ outcome: 'rejected' });
      return res.status(400).json(failure('invalid_request', 'malformed_json', 'body is not valid JSON', rid));
    }
    if (failRate > 0 && random() < failRate) {
      received.inc({ outcome: 'injected_failure' });
      return res.status(500).json(failure('internal', 'injected_failure', 'simulated failure', rid));
    }
    const eventId = req.get('x-finlab-event-id') || event.id || null;
    const duplicate = state.events.some((e) => e.event_id === eventId && eventId !== null);
    if (!duplicate) {
      state.events.push({ event_id: eventId, received_at: new Date().toISOString(), event });
      if (state.events.length > MAX_EVENTS) state.events.shift();
    }
    received.inc({ outcome: duplicate ? 'duplicate' : 'accepted' });
    logger.info({ request_id: rid, event_id: eventId, event_type: event.type, duplicate }, 'webhook accepted');
    res.json(body({ received: true, duplicate }, rid));
  });

  app.get('/events', (_req, res) => {
    res.json(body([...state.events].reverse(), res.locals.rid));
  });

  app.put('/config', express.json({ limit: '4kb' }), (req, res) => {
    const rid = res.locals.rid;
    if (!adminToken || !safeEqual(req.get('x-admin-token') || '', adminToken)) {
      return res.status(401).json(failure('unauthenticated', 'invalid_admin_token', 'admin token required', rid));
    }
    const secret = req.body?.secret;
    if (typeof secret !== 'string' || secret.length < 8 || secret.length > 256) {
      return res.status(400).json(failure('invalid_request', 'invalid_secret', 'secret must be a string of 8-256 chars', rid));
    }
    state.secret = secret;
    state.events = [];
    logger.info({ request_id: rid }, 'webhook secret updated');
    res.json(body({ configured: true }, rid));
  });

  app.use((req, res) =>
    res.status(404).json(failure('not_found', 'route_not_found', 'route not found', res.locals.rid)),
  );

  app.use((err, _req, res, _next) => {
    const rid = res.locals.rid;
    if (err.type === 'entity.parse.failed') {
      return res.status(400).json(failure('invalid_request', 'malformed_json', 'body is not valid JSON', rid));
    }
    logger.error({ request_id: rid, err: err.message }, 'request failed');
    res.status(500).json(failure('internal', 'internal', 'internal error', rid));
  });

  return app;
}
