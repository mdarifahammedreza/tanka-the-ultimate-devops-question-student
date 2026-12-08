import uuid

from fastapi import FastAPI, Request, Response
from fastapi.responses import JSONResponse
from prometheus_client import CONTENT_TYPE_LATEST, generate_latest

from app.store import EventStore


def _rid(request: Request) -> str:
    raw = request.headers.get("x-request-id", "")
    return raw if raw and len(raw) <= 64 and raw.isprintable() else str(uuid.uuid4())


def create_app(store: EventStore) -> FastAPI:
    app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)

    @app.get("/healthz")
    async def healthz(request: Request):
        return {"data": {"status": "ok"}, "request_id": _rid(request)}

    @app.get("/readyz")
    async def readyz(request: Request):
        try:
            await store.ping()
        except Exception:
            return JSONResponse(
                status_code=503,
                content={
                    "error": {
                        "type": "internal",
                        "code": "not_ready",
                        "message": "mongo unreachable",
                        "request_id": _rid(request),
                    }
                },
            )
        return {"data": {"status": "ready"}, "request_id": _rid(request)}

    @app.get("/metrics")
    async def metrics():
        return Response(generate_latest(), media_type=CONTENT_TYPE_LATEST)

    return app
