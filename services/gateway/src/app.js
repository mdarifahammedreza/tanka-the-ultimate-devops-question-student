import express from 'express';
import helmet from 'helmet';
import * as OpenApiValidator from 'express-openapi-validator';
import { fileURLToPath } from 'node:url';
import { AppError, badRequest, mapError } from './errors.js';
import { sendError } from './envelope.js';
import { requestId } from './middleware/requestId.js';
import { authenticate } from './middleware/auth.js';
import { ipRateLimit, userRateLimit } from './middleware/rateLimit.js';
import { createMetrics } from './middleware/metrics.js';
import { opsRoutes } from './routes/ops.js';
import { authRoutes } from './routes/auth.js';
import { walletRoutes } from './routes/wallets.js';
import { merchantRoutes } from './routes/merchants.js';
import { paymentRoutes } from './routes/payments.js';
import { graphqlHandler } from './graphql/handler.js';

const SPEC = fileURLToPath(new URL('../openapi.yaml', import.meta.url));

// Validator failures carry an HTTP status; fold them into the shared envelope.
function fromValidatorError(err) {
  const msg = err.message || 'invalid request';
  switch (err.status) {
    case 400: return badRequest('validation_failed', msg);
    case 404: return new AppError(404, 'not_found', 'route_not_found', 'route not found');
    case 405: return new AppError(405, 'invalid_request', 'method_not_allowed', 'method not allowed');
    case 413: return new AppError(413, 'invalid_request', 'payload_too_large', 'payload too large');
    case 415: return new AppError(415, 'invalid_request', 'unsupported_media_type', 'unsupported media type');
    default: return null;
  }
}

function normalizeError(err) {
  if (err instanceof AppError) return err;
  if (err?.type === 'entity.parse.failed') return badRequest('malformed_json', 'request body is not valid JSON');
  if (err?.type === 'entity.too.large') return fromValidatorError({ status: 413 });
  if (typeof err?.status === 'number' && err.status < 500) return fromValidatorError(err) ?? mapError(err);
  return mapError(err);
}

export function createApp({ config, backends, redis, logger }) {
  const app = express();
  const metrics = createMetrics();
  const deps = { config, backends, redis, registry: metrics.registry };

  app.disable('x-powered-by');
  app.set('trust proxy', config.trustProxy);
  app.use(requestId(logger));
  app.use(metrics.middleware);
  app.use(helmet());
  app.use(opsRoutes(deps));
  app.use(express.json({ limit: '100kb' }));
  app.use(ipRateLimit(redis, config.rateLimitPerMin));
  app.use(['/v1', '/graphql'], authenticate(config.jwtSecret), userRateLimit(redis, config.rateLimitPerMin));

  app.use(
    OpenApiValidator.middleware({
      apiSpec: SPEC,
      validateRequests: { allowUnknownQueryParameters: false },
      validateResponses: false,
      validateSecurity: false,
      ignorePaths: (path) => !path.startsWith('/v1/'),
    }),
  );

  app.use('/v1', authRoutes(deps), walletRoutes(deps), merchantRoutes(deps), paymentRoutes(deps));
  app.post('/graphql', graphqlHandler(deps));

  app.use((_req, _res, next) => next(new AppError(404, 'not_found', 'route_not_found', 'route not found')));

  app.use((err, req, res, _next) => {
    const mapped = normalizeError(err);
    if (mapped.status >= 500) req.log.error({ err: err?.message, code: mapped.code }, 'request failed');
    else req.log.warn({ code: mapped.code, status: mapped.status }, 'request rejected');
    sendError(res, mapped);
  });

  return app;
}

