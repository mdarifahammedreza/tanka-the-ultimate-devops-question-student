import pino from 'pino';
import { createApp } from './app.js';

const logger = pino({
  level: process.env.LOG_LEVEL || 'info',
  base: { service: 'merchant-sim' },
  timestamp: () => `,"ts":"${new Date().toISOString()}"`,
  formatters: { level: (label) => ({ level: label }) },
  redact: ['secret', '*.secret', 'authorization', 'req.headers.authorization'],
});

const failRate = Number(process.env.FAIL_RATE || 0);
if (!(failRate >= 0 && failRate <= 1)) {
  logger.fatal('FAIL_RATE must be between 0 and 1');
  process.exit(1);
}
if (!process.env.ADMIN_TOKEN) {
  logger.fatal('missing required env var: ADMIN_TOKEN');
  process.exit(1);
}

const app = createApp({
  logger,
  adminToken: process.env.ADMIN_TOKEN,
  initialSecret: process.env.MERCHANT_WEBHOOK_SECRET || '',
  failRate,
});
const port = Number(process.env.PORT || 9000);
const server = app.listen(port, () => logger.info({ port, fail_rate: failRate }, 'merchant-sim listening'));

function shutdown(signal) {
  logger.info({ signal }, 'shutting down');
  setTimeout(() => process.exit(1), 10_000).unref();
  server.close(() => process.exit(0));
  server.closeIdleConnections();
}
process.on('SIGTERM', () => shutdown('SIGTERM'));
process.on('SIGINT', () => shutdown('SIGINT'));
