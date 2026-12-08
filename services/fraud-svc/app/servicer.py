import logging

import grpc
from fintech.fraud.v1 import fraud_pb2, fraud_pb2_grpc

from app.engine import VELOCITY_WINDOW_SECONDS, Payment, RiskEngine, ValidationError, validate
from app.logging_setup import log
from app.store import EventStore

logger = logging.getLogger("fraud")
_DECISIONS = {
    "ALLOW": fraud_pb2.DECISION_ALLOW,
    "REVIEW": fraud_pb2.DECISION_REVIEW,
    "BLOCK": fraud_pb2.DECISION_BLOCK,
}


class FraudServicer(fraud_pb2_grpc.FraudServiceServicer):
    def __init__(self, engine: RiskEngine, store: EventStore):
        self._engine = engine
        self._store = store

    async def Score(self, request, context):  # noqa: N802 (generated name)
        payment = Payment(
            request.payment_id,
            request.user_id,
            request.amount_minor,
            request.currency,
            request.payment_type,
            request.counterparty_id,
        )
        try:
            validate(payment)
        except ValidationError as exc:
            log(logger, logging.WARNING, "invalid score request", reason=str(exc))
            await context.abort(grpc.StatusCode.INVALID_ARGUMENT, str(exc))

        recent = await self._store.count_recent(
            payment.user_id, VELOCITY_WINDOW_SECONDS, payment.payment_id
        )
        assessment = self._engine.assess(payment, recent)
        await self._store.save(payment, assessment)
        log(
            logger,
            logging.INFO,
            "scored",
            payment_id=payment.payment_id,
            score=assessment.score,
            decision=assessment.decision,
        )
        return fraud_pb2.ScoreResponse(
            score=assessment.score,
            decision=_DECISIONS[assessment.decision],
            reasons=list(assessment.reasons),
        )
