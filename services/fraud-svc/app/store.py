from abc import ABC, abstractmethod
from datetime import UTC, datetime, timedelta

from pymongo import AsyncMongoClient

from app.engine import Assessment, Payment

TTL_SECONDS = 30 * 24 * 3600


class EventStore(ABC):
    @abstractmethod
    async def count_recent(self, user_id: str, window_seconds: int, exclude_payment_id: str) -> int:
        """Scored events for user in the window, not counting exclude_payment_id."""

    @abstractmethod
    async def save(self, p: Payment, a: Assessment) -> None: ...

    @abstractmethod
    async def ping(self) -> None: ...


class MongoEventStore(EventStore):
    def __init__(self, client: AsyncMongoClient, db_name: str):
        self._client = client
        self._events = client[db_name]["risk_events"]

    async def ensure_indexes(self) -> None:
        # (user_id, created_at) serves the velocity count as an index range scan: O(log n + k).
        await self._events.create_index([("user_id", 1), ("created_at", -1)])
        await self._events.create_index("created_at", expireAfterSeconds=TTL_SECONDS)

    async def count_recent(self, user_id: str, window_seconds: int, exclude_payment_id: str) -> int:
        since = datetime.now(UTC) - timedelta(seconds=window_seconds)
        return await self._events.count_documents(
            {
                "user_id": user_id,
                "created_at": {"$gte": since},
                "payment_id": {"$ne": exclude_payment_id},
            }
        )

    async def save(self, p: Payment, a: Assessment) -> None:
        await self._events.insert_one(
            {
                "payment_id": p.payment_id,
                "user_id": p.user_id,
                "amount_minor": p.amount_minor,
                "currency": p.currency,
                "payment_type": p.payment_type,
                "counterparty_id": p.counterparty_id,
                "score": a.score,
                "decision": a.decision,
                "reasons": list(a.reasons),
                "created_at": datetime.now(UTC),
            }
        )

    async def ping(self) -> None:
        await self._client.admin.command("ping")

    async def close(self) -> None:
        await self._client.close()
