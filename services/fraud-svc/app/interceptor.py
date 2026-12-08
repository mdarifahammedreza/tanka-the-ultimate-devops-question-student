import hmac
import logging
import time
import uuid

import grpc

from app.logging_setup import log, request_id_var
from app.metrics import DURATION, REQUESTS

logger = logging.getLogger("grpc")
HEALTH_PREFIX = "/grpc.health.v1.Health/"
MAX_REQUEST_ID_LEN = 64


def _clean_request_id(raw: str | None) -> str:
    if raw and len(raw) <= MAX_REQUEST_ID_LEN and raw.isprintable():
        return raw
    return str(uuid.uuid4())


class InternalAuthInterceptor(grpc.aio.ServerInterceptor):
    """Checks x-internal-token (except health), sets request id, records metrics."""

    def __init__(self, token: str):
        self._token = token.encode()

    async def intercept_service(self, continuation, handler_call_details):
        handler = await continuation(handler_call_details)
        if handler is None or handler.unary_unary is None:
            return handler
        method = handler_call_details.method
        inner = handler.unary_unary
        check_auth = not method.startswith(HEALTH_PREFIX)

        async def wrapped(request, context):
            md = dict(context.invocation_metadata())
            token = request_id_var.set(_clean_request_id(md.get("x-request-id")))
            start = time.perf_counter()
            code = grpc.StatusCode.OK
            try:
                if check_auth and not self._authorized(md.get("x-internal-token", "")):
                    log(logger, logging.WARNING, "unauthenticated call", method=method)
                    await context.abort(grpc.StatusCode.UNAUTHENTICATED, "invalid internal token")
                return await inner(request, context)
            except grpc.aio.AbortError:
                code = context.code() or grpc.StatusCode.UNKNOWN
                raise
            except Exception:
                code = grpc.StatusCode.INTERNAL
                logger.exception("unhandled error")
                await context.abort(grpc.StatusCode.INTERNAL, "internal error")
            finally:
                REQUESTS.labels(method, code.name).inc()
                DURATION.labels(method).observe(time.perf_counter() - start)
                request_id_var.reset(token)

        return grpc.unary_unary_rpc_method_handler(
            wrapped,
            request_deserializer=handler.request_deserializer,
            response_serializer=handler.response_serializer,
        )

    def _authorized(self, presented: str) -> bool:
        return hmac.compare_digest(presented.encode(), self._token)
