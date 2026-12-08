import { createHandler } from 'graphql-http/lib/use/express';
import { GraphQLError, specifiedRules } from 'graphql';
import { schema } from './schema.js';
import { createRoot } from './resolvers.js';
import { depthLimitRule } from './depth.js';

function withRequestId(err, requestId) {
  return new GraphQLError(err.message, {
    nodes: err.nodes,
    source: err.source,
    positions: err.positions,
    path: err.path,
    originalError: err.originalError,
    extensions: { ...err.extensions, request_id: requestId },
  });
}

// Built per request so request_id can be stamped on every response, errors included.
export function graphqlHandler({ backends }) {
  const rootValue = createRoot(backends);
  return (req, res, next) => {
    const requestId = res.locals.requestId;
    const handler = createHandler({
      schema,
      rootValue,
      context: { userId: req.userId, requestId },
      validationRules: [...specifiedRules, depthLimitRule()],
      formatError: (err) => withRequestId(err, requestId),
      onOperation: (_req, _args, result) => ({
        ...result,
        extensions: { ...result.extensions, request_id: requestId },
      }),
    });
    return handler(req, res, next);
  };
}
