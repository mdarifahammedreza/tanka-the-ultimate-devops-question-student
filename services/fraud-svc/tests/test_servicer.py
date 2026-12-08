import grpc
import pytest
from fintech.fraud.v1 import fraud_pb2, fraud_pb2_grpc

from app.engine import RiskEngine
from app.interceptor import InternalAuthInterceptor
from app.servicer import FraudServicer
from app.store import EventStore


class FakeStore(EventStore):
    def __init__(self, recent=0):
        self.recent, self.saved = recent, []

    async def count_recent(self, user_id, window_seconds, exclude_payment_id):
        return self.recent

    async def save(self, p, a):
        self.saved.append((p, a))

    async def ping(self):
        pass


@pytest.fixture
async def channel_and_store():
    store = FakeStore(recent=6)
    server = grpc.aio.server(interceptors=[InternalAuthInterceptor("tok")])
    fraud_pb2_grpc.add_FraudServiceServicer_to_server(FraudServicer(RiskEngine(), store), server)
    port = server.add_insecure_port("127.0.0.1:0")
    await server.start()
    async with grpc.aio.insecure_channel(f"127.0.0.1:{port}") as ch:
        yield fraud_pb2_grpc.FraudServiceStub(ch), store
    await server.stop(0)


def req(**kw):
    base = {
        "payment_id": "p1",
        "user_id": "u1",
        "amount_minor": 100,
        "currency": "USD",
        "payment_type": "TRANSFER",
        "counterparty_id": "w2",
    }
    return fraud_pb2.ScoreRequest(**{**base, **kw})


async def test_score_ok(channel_and_store):
    stub, store = channel_and_store
    resp = await stub.Score(req(), metadata=(("x-internal-token", "tok"),))
    assert resp.score == 40 and list(resp.reasons) == ["high_velocity"]
    assert len(store.saved) == 1


async def test_missing_token(channel_and_store):
    stub, _ = channel_and_store
    with pytest.raises(grpc.aio.AioRpcError) as e:
        await stub.Score(req())
    assert e.value.code() == grpc.StatusCode.UNAUTHENTICATED


async def test_invalid_not_stored(channel_and_store):
    stub, store = channel_and_store
    with pytest.raises(grpc.aio.AioRpcError) as e:
        await stub.Score(req(currency="EUR"), metadata=(("x-internal-token", "tok"),))
    assert e.value.code() == grpc.StatusCode.INVALID_ARGUMENT
    assert store.saved == []
