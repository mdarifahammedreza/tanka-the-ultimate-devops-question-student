import client from 'prom-client';

export function createMetrics() {
  const registry = new client.Registry();
  client.collectDefaultMetrics({ register: registry });
  const requests = new client.Counter({
    name: 'http_requests_total',
    help: 'HTTP requests',
    labelNames: ['method', 'route', 'status'],
    registers: [registry],
  });
  const duration = new client.Histogram({
    name: 'http_request_duration_seconds',
    help: 'HTTP request duration',
    labelNames: ['method', 'route', 'status'],
    buckets: [0.005, 0.01, 0.025, 0.05, 0.1, 0.25, 0.5, 1, 2.5, 5],
    registers: [registry],
  });

  // Route labels use the matched template, never the raw URL, to keep cardinality bounded.
  function routeLabel(req) {
    return req.openapi?.expressRoute || req.route?.path || (req.originalUrl.startsWith('/graphql') ? '/graphql' : 'unmatched');
  }

  const middleware = (req, res, next) => {
    const start = process.hrtime.bigint();
    res.on('finish', () => {
      const labels = { method: req.method, route: routeLabel(req), status: res.statusCode };
      requests.inc(labels);
      duration.observe(labels, Number(process.hrtime.bigint() - start) / 1e9);
      req.log.info({ method: req.method, path: labels.route, status: res.statusCode }, 'request');
    });
    next();
  };

  return { registry, middleware };
}
