import { AppError } from '../errors.js';

const WINDOW_SECONDS = 60;
const SCRIPT = `local c = redis.call('INCR', KEYS[1])
if c == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
return c`;

// Fixed window: O(1) per request, one atomic round trip. Fails open if Redis is down.
async function overLimit(redis, key, limit, log) {
  try {
    const window = Math.floor(Date.now() / (WINDOW_SECONDS * 1000));
    const count = await redis.eval(SCRIPT, 1, `rl:${key}:${window}`, WINDOW_SECONDS);
    return count > limit;
  } catch (err) {
    log.warn({ err: err.message }, 'rate limiter unavailable, failing open');
    return false;
  }
}

function limiter(keyFor, redis, limit) {
  return async (req, res, next) => {
    const key = keyFor(req);
    if (key && (await overLimit(redis, key, limit, req.log))) {
      res.set('Retry-After', String(WINDOW_SECONDS));
      throw new AppError(429, 'rate_limited', 'rate_limit_exceeded', 'too many requests');
    }
    next();
  };
}

export const ipRateLimit = (redis, limit) => limiter((req) => `ip:${req.ip}`, redis, limit);

export const userRateLimit = (redis, limit) =>
  limiter((req) => (req.userId ? `user:${req.userId}` : null), redis, limit);
