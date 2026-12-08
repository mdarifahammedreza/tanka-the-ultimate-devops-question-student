const REQUIRED = [
  'JWT_SECRET',
  'INTERNAL_TOKEN',
  'REDIS_URL',
  'USER_SVC_ADDR',
  'WALLET_SVC_ADDR',
  'PAYMENT_SVC_ADDR',
  'FRAUD_SVC_ADDR',
  'NOTIFY_SVC_ADDR',
];

function positiveInt(value, name, fallback) {
  if (value === undefined || value === '') return fallback;
  const n = Number(value);
  if (!Number.isInteger(n) || n <= 0) throw new Error(`${name} must be a positive integer`);
  return n;
}

export function loadConfig(env = process.env) {
  const missing = REQUIRED.filter((k) => !env[k]);
  if (missing.length > 0) {
    throw new Error(`missing required env vars: ${missing.join(', ')}`);
  }
  if (env.JWT_SECRET.length < 32) {
    throw new Error('JWT_SECRET must be at least 32 characters');
  }
  return {
    port: positiveInt(env.PORT, 'PORT', 8080),
    logLevel: env.LOG_LEVEL || 'info',
    jwtSecret: env.JWT_SECRET,
    internalToken: env.INTERNAL_TOKEN,
    redisUrl: env.REDIS_URL,
    rateLimitPerMin: positiveInt(env.RATE_LIMIT_PER_MIN, 'RATE_LIMIT_PER_MIN', 100),
    trustProxy: Number(env.TRUST_PROXY || 0),
    protoDir: env.PROTO_DIR || new URL('../../../proto', import.meta.url).pathname,
    grpcTimeoutMs: positiveInt(env.GRPC_TIMEOUT_MS, 'GRPC_TIMEOUT_MS', 5000),
    addrs: {
      user: env.USER_SVC_ADDR,
      wallet: env.WALLET_SVC_ADDR,
      payment: env.PAYMENT_SVC_ADDR,
      fraud: env.FRAUD_SVC_ADDR,
      notify: env.NOTIFY_SVC_ADDR,
    },
  };
}
