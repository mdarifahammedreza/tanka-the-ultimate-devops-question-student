package com.finlab.payment.service;

import com.finlab.payment.domain.ErrorCode;
import com.finlab.payment.domain.Merchant;
import com.finlab.payment.domain.Payment;
import com.finlab.payment.domain.PaymentException;
import com.finlab.payment.domain.PaymentStatus;
import com.finlab.payment.domain.PaymentType;
import com.finlab.payment.domain.RiskDecision;
import com.finlab.payment.port.EventPublisher;
import com.finlab.payment.port.LedgerClient;
import com.finlab.payment.port.LedgerException;
import com.finlab.payment.port.RiskAssessment;
import com.finlab.payment.port.RiskScorer;
import com.finlab.payment.store.MerchantStore;
import com.finlab.payment.store.PaymentStore;
import com.finlab.payment.validation.RequestValidator;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Orchestrates Transfer, PayMerchant and Refund. All collaborators are interfaces. */
@Service
public class PaymentProcessor {
    private static final Logger log = LoggerFactory.getLogger(PaymentProcessor.class);

    private final PaymentStore payments;
    private final MerchantStore merchants;
    private final RiskScorer risk;
    private final LedgerClient ledger;
    private final EventPublisher events;

    public PaymentProcessor(PaymentStore payments, MerchantStore merchants, RiskScorer risk, LedgerClient ledger,
                            EventPublisher events) {
        this.payments = payments;
        this.merchants = merchants;
        this.risk = risk;
        this.ledger = ledger;
        this.events = events;
    }

    public Payment transfer(PaymentRequest req) {
        validateCommon(req);
        RequestValidator.id("to_wallet_id", req.toWalletId());
        if (req.fromWalletId().equals(req.toWalletId())) {
            throw new PaymentException(ErrorCode.INVALID_ARGUMENT, "from_wallet_id and to_wallet_id must differ");
        }
        Optional<Payment> replay = payments.findByIdempotencyKey(req.userId(), req.idempotencyKey());
        if (replay.isPresent()) {
            return replay.get();
        }
        Payment p = Payment.newPending(PaymentType.TRANSFER, req.userId(), req.fromWalletId(), req.toWalletId(),
                null, req.amountMinor(), req.currency(), req.note(), req.idempotencyKey());
        return process(p, req.toWalletId());
    }

    public Payment payMerchant(PaymentRequest req) {
        validateCommon(req);
        RequestValidator.id("merchant_id", req.merchantId());
        Optional<Payment> replay = payments.findByIdempotencyKey(req.userId(), req.idempotencyKey());
        if (replay.isPresent()) {
            return replay.get();
        }
        Merchant m = merchants.findById(req.merchantId())
                .orElseThrow(() -> new PaymentException(ErrorCode.NOT_FOUND, "merchant not found"));
        if (!m.currency().equals(req.currency())) {
            throw new PaymentException(ErrorCode.INVALID_ARGUMENT, "currency does not match merchant currency");
        }
        if (m.walletId().equals(req.fromWalletId())) {
            throw new PaymentException(ErrorCode.INVALID_ARGUMENT, "cannot pay a merchant from its own wallet");
        }
        Payment p = Payment.newPending(PaymentType.MERCHANT, req.userId(), req.fromWalletId(), m.walletId(),
                m.id(), req.amountMinor(), req.currency(), req.note(), req.idempotencyKey());
        return process(p, m.id());
    }

    public Payment refund(String idempotencyKey, String userId, String paymentId) {
        RequestValidator.idempotencyKey(idempotencyKey);
        RequestValidator.id("user_id", userId);
        RequestValidator.id("payment_id", paymentId);
        Payment p = payments.findById(paymentId)
                .orElseThrow(() -> new PaymentException(ErrorCode.NOT_FOUND, "payment not found"));
        Merchant m = refundableMerchant(p, userId);
        if (p.status() == PaymentStatus.REFUNDED) {
            return p;
        }
        if (p.status() != PaymentStatus.COMPLETED) {
            throw new PaymentException(ErrorCode.FAILED_PRECONDITION, "payment is not completed");
        }
        moveRefundFunds(p, m, userId);
        p.refund();
        if (!payments.update(p, PaymentStatus.COMPLETED)) {
            return payments.findById(paymentId).orElse(p);
        }
        events.publishRefunded(p);
        return p;
    }

    private Merchant refundableMerchant(Payment p, String userId) {
        if (p.type() != PaymentType.MERCHANT) {
            throw new PaymentException(ErrorCode.FAILED_PRECONDITION, "only merchant payments can be refunded");
        }
        Merchant m = merchants.findById(p.merchantId())
                .orElseThrow(() -> new PaymentException(ErrorCode.NOT_FOUND, "merchant not found"));
        if (!m.isOwnedBy(userId)) {
            throw new PaymentException(ErrorCode.PERMISSION_DENIED, "only the merchant owner can refund");
        }
        return m;
    }

    private void moveRefundFunds(Payment p, Merchant m, String ownerId) {
        try {
            ledger.transfer("refund-" + p.id(), ownerId, m.walletId(), p.fromWalletId(), p.amountMinor(),
                    p.currency(), "refund:" + p.id());
        } catch (LedgerException e) {
            if (e.isInsufficientFunds()) {
                throw new PaymentException(ErrorCode.FAILED_PRECONDITION, "insufficient_funds");
            }
            log.error("refund ledger call failed payment_id={}", p.id(), e);
            throw new PaymentException(ErrorCode.INTERNAL, "ledger_error");
        }
    }

    private Payment process(Payment p, String counterpartyId) {
        if (!payments.insert(p)) {
            return payments.findByIdempotencyKey(p.userId(), p.idempotencyKey()).orElseThrow(
                    () -> new PaymentException(ErrorCode.INTERNAL, "idempotency conflict"));
        }
        Optional<RiskAssessment> assessment = assess(p, counterpartyId);
        if (assessment.isEmpty()) {
            return finish(p, () -> p.fail("risk_unavailable"));
        }
        p.applyRisk(assessment.get().score(), assessment.get().decision());
        if (assessment.get().decision() == RiskDecision.BLOCK) {
            return finish(p, p::reject);
        }
        return postToLedger(p);
    }

    private Optional<RiskAssessment> assess(Payment p, String counterpartyId) {
        try {
            return Optional.of(risk.score(p, counterpartyId));
        } catch (RuntimeException e) {
            log.error("risk scoring failed payment_id={}", p.id(), e);
            return Optional.empty();
        }
    }

    private Payment postToLedger(Payment p) {
        try {
            String txnId = ledger.transfer(p.id(), p.userId(), p.fromWalletId(), p.toWalletId(), p.amountMinor(),
                    p.currency(), "payment:" + p.id());
            Payment done = finish(p, () -> p.complete(txnId));
            events.publishCompleted(done);
            return done;
        } catch (LedgerException e) {
            String reason = e.isInsufficientFunds() ? "insufficient_funds" : "ledger_error";
            if (!e.isInsufficientFunds()) {
                log.error("ledger transfer failed payment_id={}", p.id(), e);
            }
            return finish(p, () -> p.fail(reason));
        }
    }

    private Payment finish(Payment p, Runnable transition) {
        transition.run();
        payments.update(p, PaymentStatus.PENDING);
        return p;
    }

    private void validateCommon(PaymentRequest req) {
        RequestValidator.idempotencyKey(req.idempotencyKey());
        RequestValidator.id("user_id", req.userId());
        RequestValidator.id("from_wallet_id", req.fromWalletId());
        RequestValidator.amount(req.amountMinor());
        RequestValidator.currency(req.currency());
        RequestValidator.note(req.note());
    }
}
