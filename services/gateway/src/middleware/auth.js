import jwt from 'jsonwebtoken';
import { AppError } from '../errors.js';

const TTL_SECONDS = 3600;
const BEARER_RE = /^Bearer ([A-Za-z0-9._-]+)$/;

export function signToken(userId, secret) {
  return jwt.sign({}, secret, { algorithm: 'HS256', subject: userId, expiresIn: TTL_SECONDS });
}

const unauthenticated = (code, message) => new AppError(401, 'unauthenticated', code, message);

export function verifyBearer(header, secret) {
  const match = BEARER_RE.exec(header || '');
  if (!match) throw unauthenticated('missing_token', 'Bearer token required');
  try {
    const claims = jwt.verify(match[1], secret, { algorithms: ['HS256'] });
    if (typeof claims.sub !== 'string' || claims.sub === '') throw new Error('no subject');
    return claims.sub;
  } catch {
    throw unauthenticated('invalid_token', 'invalid or expired token');
  }
}

const PUBLIC_PREFIX = '/v1/auth/';

// Everything behind this middleware sees a trusted req.userId taken only from the JWT.
export function authenticate(secret) {
  return (req, _res, next) => {
    if (req.originalUrl.split('?')[0].startsWith(PUBLIC_PREFIX)) return next();
    req.userId = verifyBearer(req.get('authorization'), secret);
    next();
  };
}
