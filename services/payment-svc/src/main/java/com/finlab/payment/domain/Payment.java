package com.finlab.payment.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** A payment owns its state machine: PENDING -> REJECTED|FAILED|COMPLETED, COMPLETED -> REFUNDED. */
public final class Payment {
    private final String id;
    private final PaymentType type;
    private final String userId;
    private final String fromWalletId;
    private final String toWalletId;
    private final String merchantId;
    private final long amountMinor;
    private final String currency;
    private final String note;
    private final String idempotencyKey;
    private final Instant createdAt;

    private PaymentStatus status;
    private int riskScore;
    private RiskDecision riskDecision;
    private String failureReason;
    private String ledgerTxnId;
    private Instant updatedAt;

    private Payment(String id, PaymentType type, PaymentStatus status, String userId, String fromWalletId,
                    String toWalletId, String merchantId, long amountMinor, String currency, String note,
                    int riskScore, RiskDecision riskDecision, String failureReason, String ledgerTxnId,
                    String idempotencyKey, Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.type = type;
        this.status = status;
        this.userId = userId;
        this.fromWalletId = fromWalletId;
        this.toWalletId = toWalletId;
        this.merchantId = merchantId;
        this.amountMinor = amountMinor;
        this.currency = currency;
        this.note = note;
        this.riskScore = riskScore;
        this.riskDecision = riskDecision;
        this.failureReason = failureReason;
        this.ledgerTxnId = ledgerTxnId;
        this.idempotencyKey = idempotencyKey;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static Payment newPending(PaymentType type, String userId, String fromWalletId, String toWalletId,
                                     String merchantId, long amountMinor, String currency, String note,
                                     String idempotencyKey) {
        Instant now = now();
        return new Payment(UUID.randomUUID().toString(), type, PaymentStatus.PENDING, userId, fromWalletId,
                toWalletId, merchantId, amountMinor, currency, note, 0, null, "", "", idempotencyKey, now, now);
    }

    /** Rebuilds a payment from persisted state (no invariants are re-applied). */
    public static Payment restore(String id, PaymentType type, PaymentStatus status, String userId,
                                  String fromWalletId, String toWalletId, String merchantId, long amountMinor,
                                  String currency, String note, int riskScore, RiskDecision riskDecision,
                                  String failureReason, String ledgerTxnId, String idempotencyKey,
                                  Instant createdAt, Instant updatedAt) {
        return new Payment(id, type, status, userId, fromWalletId, toWalletId, merchantId, amountMinor, currency,
                note, riskScore, riskDecision, failureReason, ledgerTxnId, idempotencyKey, createdAt, updatedAt);
    }

    public void applyRisk(int score, RiskDecision decision) {
        requireStatus(PaymentStatus.PENDING);
        this.riskScore = score;
        this.riskDecision = decision;
        touch();
    }

    public void reject() {
        requireStatus(PaymentStatus.PENDING);
        this.status = PaymentStatus.REJECTED;
        this.failureReason = "risk_blocked";
        touch();
    }

    public void complete(String ledgerTxnId) {
        requireStatus(PaymentStatus.PENDING);
        this.status = PaymentStatus.COMPLETED;
        this.ledgerTxnId = ledgerTxnId;
        touch();
    }

    public void fail(String reason) {
        requireStatus(PaymentStatus.PENDING);
        this.status = PaymentStatus.FAILED;
        this.failureReason = reason;
        touch();
    }

    public void refund() {
        requireStatus(PaymentStatus.COMPLETED);
        if (type != PaymentType.MERCHANT) {
            throw new IllegalStateException("only merchant payments can be refunded");
        }
        this.status = PaymentStatus.REFUNDED;
        touch();
    }

    private void requireStatus(PaymentStatus expected) {
        if (status != expected) {
            throw new IllegalStateException("payment is " + status + ", expected " + expected);
        }
    }

    private void touch() {
        this.updatedAt = now();
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public String id() { return id; }
    public PaymentType type() { return type; }
    public PaymentStatus status() { return status; }
    public String userId() { return userId; }
    public String fromWalletId() { return fromWalletId; }
    public String toWalletId() { return toWalletId; }
    public String merchantId() { return merchantId; }
    public long amountMinor() { return amountMinor; }
    public String currency() { return currency; }
    public String note() { return note; }
    public int riskScore() { return riskScore; }
    public RiskDecision riskDecision() { return riskDecision; }
    public String riskDecisionName() { return riskDecision == null ? "" : riskDecision.name(); }
    public String failureReason() { return failureReason; }
    public String ledgerTxnId() { return ledgerTxnId; }
    public String idempotencyKey() { return idempotencyKey; }
    public Instant createdAt() { return createdAt; }
    public Instant updatedAt() { return updatedAt; }
}
