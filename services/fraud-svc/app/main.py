import asyncio
import contextlib
import logging
import signal

import grpc
import uvicorn
from fintech.fraud.v1 import fraud_pb2, fraud_pb2_grpc
from grpc_health.v1 import health, health_pb2, health_pb2_grpc
from pymongo import AsyncMongoClient

from app.config import Settings
from app.engine import RiskEngine
from app.http_ops import create_app
from app.interceptor import InternalAuthInterceptor
from app.logging_setup import log, setup_logging
from app.servicer import FraudServicer
from app.store import MongoEventStore

logger = logging.getLogger("main")


class _Server(uvicorn.Server):
    """Signals are owned by main(); stop uvicorn's own handler install."""

    def capture_signals(self):
        return contextlib.nullcontext()


async def run(settings: Settings) -> None:
    client = AsyncMongoClient(settings.mongo_url, serverSelectionTimeoutMS=5000)
    store = MongoEventStore(client, settings.mongo_db)
    await store.ensure_indexes()

    grpc_server = grpc.aio.server(
        interceptors=[InternalAuthInterceptor(settings.internal_token)],
        options=[("grpc.max_receive_message_length", 64 * 1024)],
    )
    fraud_pb2_grpc.add_FraudServiceServicer_to_server(
        FraudServicer(RiskEngine(), store), grpc_server
    )
    # The aio server needs the asyncio health servicer; the sync one returns non-awaitables.
    health_servicer = health.aio.HealthServicer()
    health_pb2_grpc.add_HealthServicer_to_server(health_servicer, grpc_server)
    await health_servicer.set("", health_pb2.HealthCheckResponse.SERVING)
    await health_servicer.set(
        fraud_pb2.DESCRIPTOR.services_by_name["FraudService"].full_name,
        health_pb2.HealthCheckResponse.SERVING,
    )
    grpc_server.add_insecure_port(f"0.0.0.0:{settings.grpc_port}")  # noqa: S104

    http_server = _Server(
        uvicorn.Config(
            create_app(store),
            host="0.0.0.0",  # noqa: S104
            port=settings.http_port,
            log_config=None,
            access_log=False,
        )
    )

    stop = asyncio.Event()
    loop = asyncio.get_running_loop()
    for sig in (signal.SIGTERM, signal.SIGINT):
        loop.add_signal_handler(sig, stop.set)

    await grpc_server.start()
    http_task = asyncio.create_task(http_server.serve())
    log(logger, logging.INFO, "started", grpc_port=settings.grpc_port, http_port=settings.http_port)

    await stop.wait()
    log(logger, logging.INFO, "shutting down")
    await health_servicer.enter_graceful_shutdown()
    http_server.should_exit = True
    await grpc_server.stop(settings.shutdown_grace_seconds)
    await http_task
    await store.close()


def main() -> None:
    settings = Settings()  # raises on missing INTERNAL_TOKEN / MONGO_URL
    setup_logging(settings.log_level)
    asyncio.run(run(settings))


if __name__ == "__main__":
    main()
