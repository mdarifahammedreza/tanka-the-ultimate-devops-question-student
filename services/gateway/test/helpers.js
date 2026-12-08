import { createApp } from '../src/app.js';
import { createLogger } from '../src/logger.js';

export const config = {
  jwtSecret: 'x'.repeat(40),
  internalToken: 'tok',
  rateLimitPerMin: 100,
  trustProxy: 0,
};

export function fakeRedis(overrides = {}) {
  return { eval: async () => 1, ping: async () => 'PONG', ...overrides };
}

export function fakeBackends(handlers = {}) {
  const calls = [];
  return {
    calls,
    call: async (service, method, req, ctx) => {
      calls.push({ service, method, req, ctx });
      const h = handlers[`${service}.${method}`];
      if (!h) throw new Error(`unexpected call ${service}.${method}`);
      return h(req);
    },
    checkAll: async () => ({ user: true }),
    close() {},
  };
}

export async function startApp({ backends = fakeBackends(), redis = fakeRedis() } = {}) {
  const logger = createLogger('silent');
  const app = createApp({ config, backends, redis, logger });
  const server = await new Promise((resolve) => {
    const s = app.listen(0, '127.0.0.1', () => resolve(s));
  });
  const base = `http://127.0.0.1:${server.address().port}`;
  return { base, backends, close: () => new Promise((r) => server.close(r)) };
}
