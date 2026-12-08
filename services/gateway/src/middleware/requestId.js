import { randomUUID } from 'node:crypto';

const ID_RE = /^[A-Za-z0-9-]{8,64}$/;

export function requestId(logger) {
  return (req, res, next) => {
    const incoming = req.get('x-request-id');
    const id = incoming && ID_RE.test(incoming) ? incoming : randomUUID();
    res.locals.requestId = id;
    res.set('X-Request-Id', id);
    req.log = logger.child({ request_id: id });
    next();
  };
}
