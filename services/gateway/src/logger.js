import pino from 'pino';

export function createLogger(level = 'info', destination) {
  return pino(
    {
      level,
      base: { service: 'gateway' },
      messageKey: 'msg',
      timestamp: () => `,"ts":"${new Date().toISOString()}"`,
      formatters: { level: (label) => ({ level: label }) },
      redact: {
        paths: [
          'authorization',
          'password',
          'secret',
          'token',
          'webhook_secret',
          '*.authorization',
          '*.password',
          '*.secret',
          '*.token',
          '*.webhook_secret',
          'req.headers.authorization',
        ],
        censor: '[redacted]',
      },
    },
    destination,
  );
}
