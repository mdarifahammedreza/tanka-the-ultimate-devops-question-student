import { status as G } from '@grpc/grpc-js';

export class AppError extends Error {
  constructor(status, type, code, message) {
    super(message);
    this.status = status;
    this.type = type;
    this.code = code;
  }
}

export const badRequest = (code, message) => new AppError(400, 'invalid_request', code, message);
export const notFound = (message = 'resource not found') =>
  new AppError(404, 'not_found', 'not_found', message);

const GENERIC_INTERNAL = 'internal error';
const GENERIC_UNAVAILABLE = 'service temporarily unavailable';

const MAP = {
  [G.INVALID_ARGUMENT]: (m) => new AppError(400, 'invalid_request', 'invalid_argument', m),
  [G.UNAUTHENTICATED]: (m) => new AppError(401, 'unauthenticated', 'unauthenticated', m),
  [G.PERMISSION_DENIED]: (m) => new AppError(403, 'forbidden', 'permission_denied', m),
  [G.NOT_FOUND]: (m) => new AppError(404, 'not_found', 'not_found', m),
  [G.ALREADY_EXISTS]: (m) => new AppError(409, 'conflict', 'already_exists', m),
  [G.FAILED_PRECONDITION]: (m) => new AppError(422, 'invalid_request', preconditionCode(m), m),
  [G.RESOURCE_EXHAUSTED]: (m) => new AppError(429, 'rate_limited', 'resource_exhausted', m),
  [G.UNAVAILABLE]: () => new AppError(503, 'internal', 'unavailable', GENERIC_UNAVAILABLE),
  [G.DEADLINE_EXCEEDED]: () => new AppError(503, 'internal', 'timeout', GENERIC_UNAVAILABLE),
};

// FAILED_PRECONDITION carries a machine code (e.g. insufficient_funds) as its message.
function preconditionCode(message) {
  return /^[a-z][a-z0-9_]{0,63}$/.test(message) ? message : 'failed_precondition';
}

// Never leaks backend details for 5xx classes; 4xx messages come from our own services.
export function mapError(err) {
  if (err instanceof AppError) return err;
  const mapper = typeof err?.code === 'number' ? MAP[err.code] : undefined;
  if (!mapper) return new AppError(500, 'internal', 'internal', GENERIC_INTERNAL);
  return mapper(String(err.details || err.message || '').slice(0, 300));
}
