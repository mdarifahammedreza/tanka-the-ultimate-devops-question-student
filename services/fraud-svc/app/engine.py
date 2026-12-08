"""Pure fraud rules: no I/O, so thresholds are trivially unit-testable."""

from dataclasses import dataclass

ALLOWED_CURRENCIES = frozenset({"USD", "BDT"})
ALLOWED_TYPES = frozenset({"TRANSFER", "MERCHANT"})
MAX_ID_LEN = 64
MAX_AMOUNT_MINOR = 100_000_000

LARGE_AMOUNT = 1_000_000
VERY_LARGE_AMOUNT = 10_000_000
VELOCITY_LIMIT = 5
VELOCITY_WINDOW_SECONDS = 60
BLOCK_THRESHOLD = 80
REVIEW_THRESHOLD = 50


class ValidationError(ValueError):
    pass


@dataclass(frozen=True)
class Payment:
    payment_id: str
    user_id: str
    amount_minor: int
    currency: str
    payment_type: str
    counterparty_id: str


@dataclass(frozen=True)
class Assessment:
    score: int
    decision: str  # ALLOW | REVIEW | BLOCK
    reasons: tuple[str, ...]


def validate(p: Payment) -> None:
    """Reject, never coerce. Raises ValidationError with a client-safe message."""
    for name in ("payment_id", "user_id", "counterparty_id"):
        value = getattr(p, name)
        if not value or len(value) > MAX_ID_LEN:
            raise ValidationError(f"{name} must be 1-{MAX_ID_LEN} characters")
        if not value.isprintable():
            raise ValidationError(f"{name} contains invalid characters")
    if not 0 < p.amount_minor <= MAX_AMOUNT_MINOR:
        raise ValidationError(f"amount_minor must be in 1..{MAX_AMOUNT_MINOR}")
    if p.currency not in ALLOWED_CURRENCIES:
        raise ValidationError("currency must be USD or BDT")
    if p.payment_type not in ALLOWED_TYPES:
        raise ValidationError("payment_type must be TRANSFER or MERCHANT")


class RiskEngine:
    def assess(self, p: Payment, recent_events: int) -> Assessment:
        """recent_events = this user's scored events in the last 60s, excluding this one."""
        score = 0
        reasons: list[str] = []
        if p.amount_minor > LARGE_AMOUNT:
            score += 50
            reasons.append("large_amount")
        if p.amount_minor > VERY_LARGE_AMOUNT:
            score += 30
            reasons.append("very_large_amount")
        if recent_events > VELOCITY_LIMIT:
            score += 40
            reasons.append("high_velocity")
        score = min(score, 100)
        return Assessment(score, self._decide(score), tuple(reasons))

    @staticmethod
    def _decide(score: int) -> str:
        if score >= BLOCK_THRESHOLD:
            return "BLOCK"
        if score >= REVIEW_THRESHOLD:
            return "REVIEW"
        return "ALLOW"
