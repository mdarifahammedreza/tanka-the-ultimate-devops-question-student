// DESIGN rule 1: the only two response shapes the gateway emits over REST.
export const ERROR_TYPES = [
  'invalid_request',
  'unauthenticated',
  'forbidden',
  'not_found',
  'conflict',
  'rate_limited',
  'internal',
];

export function okBody(data, requestId) {
  return { data, request_id: requestId };
}

export function errorBody({ type, code, message }, requestId) {
  return { error: { type, code, message, request_id: requestId } };
}

export function sendOk(res, data, status = 200) {
  res.status(status).json(okBody(data, res.locals.requestId));
}

export function sendError(res, err) {
  res.status(err.status).json(errorBody(err, res.locals.requestId));
}
