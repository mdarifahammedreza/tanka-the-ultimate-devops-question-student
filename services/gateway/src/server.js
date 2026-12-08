import { Redis } from 'ioredis';
import { loadConfig } from './config.js';
import { createLogger } from './logger.js';
import { createBackends } from './grpc.js';
import { createApp } from './app.js';

const SHUTDOWN_TIMEOUT_MS = 10_000;

let config;
try {
  config = loadConfig();
} catch (err) {
  process.stderr.write(`${JSON.stringify({ ts: new Date().toISOString(), level: 'fatal', service: 'gateway', msg: err.message })}\n`);
  process.exit(1);
}

const logger = createLogger(config.logLevel);
const redis = new Redis(config.redisUrl, { maxRetriesPerRequest: 1, enableOfflineQueue: false });
redis.on('error', (err) => logger.warn({ err: err.message }, 'redis error'));
const backends = createBackends(config);
const app = createApp({ config, backends, redis, logger });

const server = app.listen(config.port, () => logger.info({ port: config.port }, 'gateway listening'));

function shutdown(signal) {
  logger.info({ signal }, 'shutting down');
  const force = setTimeout(() => process.exit(1), SHUTDOWN_TIMEOUT_MS);
  force.unref();
  server.close(async () => {
    backends.close();
    await redis.quit().catch(() => {});
    logger.info('shutdown complete');
    process.exit(0);
  });
  server.closeIdleConnections();
}

process.on('SIGTERM', () => shutdown('SIGTERM'));
process.on('SIGINT', () => shutdown('SIGINT'));
