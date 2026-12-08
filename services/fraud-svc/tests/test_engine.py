import pytest

from app.engine import Payment, RiskEngine, ValidationError, validate


def pay(**kw) -> Payment:
    base = {
        "payment_id": "p1",
        "user_id": "u1",
        "amount_minor": 100,
        "currency": "USD",
        "payment_type": "TRANSFER",
        "counterparty_id": "w2",
    }
    return Payment(**{**base, **kw})


@pytest.mark.parametrize(
    ("amount", "recent", "score", "decision", "reasons"),
    [
        (1_000_000, 0, 0, "ALLOW", ()),
        (1_000_001, 0, 50, "REVIEW", ("large_amount",)),
        (10_000_000, 0, 50, "REVIEW", ("large_amount",)),
        (10_000_001, 0, 80, "BLOCK", ("large_amount", "very_large_amount")),
        (100, 5, 0, "ALLOW", ()),
        (100, 6, 40, "ALLOW", ("high_velocity",)),
        (1_000_001, 6, 90, "BLOCK", ("large_amount", "high_velocity")),
        (10_000_001, 6, 100, "BLOCK", ("large_amount", "very_large_amount", "high_velocity")),
    ],
)
def test_assess(amount, recent, score, decision, reasons):
    a = RiskEngine().assess(pay(amount_minor=amount), recent)
    assert (a.score, a.decision, a.reasons) == (score, decision, reasons)


@pytest.mark.parametrize(
    "kw",
    [
        {"payment_id": ""},
        {"user_id": "x" * 65},
        {"counterparty_id": ""},
        {"user_id": "a\nb"},
        {"amount_minor": 0},
        {"amount_minor": -5},
        {"amount_minor": 100_000_001},
        {"currency": "EUR"},
        {"currency": "usd"},
        {"payment_type": "REFUND"},
    ],
)
def test_validate_rejects(kw):
    with pytest.raises(ValidationError):
        validate(pay(**kw))


def test_validate_accepts_boundaries():
    validate(pay(amount_minor=1, user_id="x" * 64))
    validate(pay(amount_minor=100_000_000, currency="BDT", payment_type="MERCHANT"))
