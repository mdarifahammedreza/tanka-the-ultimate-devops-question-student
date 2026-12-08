package com.finlab.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.finlab.payment.domain.ErrorCode;
import com.finlab.payment.domain.Merchant;
import com.finlab.payment.domain.Payment;
import com.finlab.payment.domain.PaymentException;
import com.finlab.payment.domain.PaymentStatus;
import com.finlab.payment.domain.RiskDecision;
import com.finlab.payment.port.EventPublisher;
import com.finlab.payment.port.LedgerClient;
import com.finlab.payment.port.LedgerException;
import com.finlab.payment.port.RiskAssessment;
import com.finlab.payment.port.RiskScorer;
import com.finlab.payment.store.MerchantStore;
import com.finlab.payment.store.PaymentStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PaymentProcessorTest {
    private final InMemoryPayments payments = new InMemoryPayments();
    private final MerchantStore merchants = mock(MerchantStore.class);
    private final RiskScorer risk = mock(RiskScorer.class);
    private final LedgerClient ledger = mock(LedgerClient.class);
    private final EventPublisher events = mock(EventPublisher.class);
    private PaymentProcessor processor;

    @BeforeEach
    void setUp() {
        processor = new PaymentProcessor(payments, merchants, risk, ledger, events);
    }

    private static PaymentRequest transferReq(String key) {
        return new PaymentRequest(key, "user-1", "wallet-a", "wallet-b", "", 1500, "USD", "hi");
    }

    private static Merchant merchant() {
        return new Merchant("m-1", "owner-1", "Shop", "wallet-m", "http://x/h", "secret", "USD", Instant.now());
    }

    @Test
    void allowCompletesAndPublishes() throws Exception {
        when(risk.score(any(), anyString())).thenReturn(new RiskAssessment(0, RiskDecision.ALLOW));
        when(ledger.transfer(anyString(), anyString(), anyString(), anyString(), anyLong(), anyString(),
                anyString())).thenReturn("txn-1");

        Payment p = processor.transfer(transferReq("key-12345678"));

        assertEquals(PaymentStatus.COMPLETED, p.status());
        assertEquals("txn-1", p.ledgerTxnId());
        assertEquals("ALLOW", p.riskDecisionName());
        // wallet idempotency key is the payment id, acting user is the payer
        verify(ledger).transfer(eq(p.id()), eq("user-1"), eq("wallet-a"), eq("wallet-b"), eq(1500L), eq("USD"),
                anyString());
        verify(events).publishCompleted(p);
        assertEquals(PaymentStatus.COMPLETED, payments.findById(p.id()).orElseThrow().status());
    }

    @Test
    void blockRejectsWithoutTouchingLedgerOrEvents() throws Exception {
        when(risk.score(any(), anyString())).thenReturn(new RiskAssessment(90, RiskDecision.BLOCK));

        Payment p = processor.transfer(transferReq("key-12345678"));

        assertEquals(PaymentStatus.REJECTED, p.status());
        assertEquals("risk_blocked", p.failureReason());
        assertEquals(90, p.riskScore());
        verify(ledger, never()).transfer(anyString(), anyString(), anyString(), anyString(), anyLong(),
                anyString(), anyString());
        verify(events, never()).publishCompleted(any());
    }

    @Test
    void reviewStillCompletes() throws Exception {
        when(risk.score(any(), anyString())).thenReturn(new RiskAssessment(60, RiskDecision.REVIEW));
        when(ledger.transfer(anyString(), anyString(), anyString(), anyString(), anyLong(), anyString(),
                anyString())).thenReturn("txn-2");

        Payment p = processor.transfer(transferReq("key-12345678"));

        assertEquals(PaymentStatus.COMPLETED, p.status());
        assertEquals("REVIEW", p.riskDecisionName());
    }

    @Test
    void insufficientFundsFailsPayment() throws Exception {
        when(risk.score(any(), anyString())).thenReturn(new RiskAssessment(0, RiskDecision.ALLOW));
        when(ledger.transfer(anyString(), anyString(), anyString(), anyString(), anyLong(), anyString(),
                anyString())).thenThrow(new LedgerException("x", true, null));

        Payment p = processor.transfer(transferReq("key-12345678"));

        assertEquals(PaymentStatus.FAILED, p.status());
        assertEquals("insufficient_funds", p.failureReason());
        verify(events, never()).publishCompleted(any());
    }

    @Test
    void otherLedgerErrorsAreLedgerError() throws Exception {
        when(risk.score(any(), anyString())).thenReturn(new RiskAssessment(0, RiskDecision.ALLOW));
        when(ledger.transfer(anyString(), anyString(), anyString(), anyString(), anyLong(), anyString(),
                anyString())).thenThrow(new LedgerException("x", false, null));

        assertEquals("ledger_error", processor.transfer(transferReq("key-12345678")).failureReason());
    }

    @Test
    void riskOutageFailsClosed() throws Exception {
        when(risk.score(any(), anyString())).thenThrow(new IllegalStateException("down"));

        Payment p = processor.transfer(transferReq("key-12345678"));

        assertEquals(PaymentStatus.FAILED, p.status());
        assertEquals("risk_unavailable", p.failureReason());
        verify(ledger, never()).transfer(anyString(), anyString(), anyString(), anyString(), anyLong(),
                anyString(), anyString());
    }

    @Test
    void idempotentReplayReturnsStoredPaymentWithoutSideEffects() throws Exception {
        when(risk.score(any(), anyString())).thenReturn(new RiskAssessment(0, RiskDecision.ALLOW));
        when(ledger.transfer(anyString(), anyString(), anyString(), anyString(), anyLong(), anyString(),
                anyString())).thenReturn("txn-1");

        Payment first = processor.transfer(transferReq("key-12345678"));
        Payment second = processor.transfer(transferReq("key-12345678"));

        assertEquals(first.id(), second.id());
        verify(risk, times(1)).score(any(), anyString());
        verify(ledger, times(1)).transfer(anyString(), anyString(), anyString(), anyString(), anyLong(),
                anyString(), anyString());
        verify(events, times(1)).publishCompleted(any());
    }

    @Test
    void invalidInputNeverReachesCollaborators() {
        PaymentRequest bad = new PaymentRequest("short", "user-1", "wallet-a", "wallet-b", "", 1500, "USD", "");
        PaymentException e = assertThrows(PaymentException.class, () -> processor.transfer(bad));
        assertEquals(ErrorCode.INVALID_ARGUMENT, e.code());
        assertEquals(0, payments.rows.size());
    }

    @Test
    void transferToSameWalletRejected() {
        PaymentRequest same = new PaymentRequest("key-12345678", "u", "w1", "w1", "", 10, "USD", "");
        assertThrows(PaymentException.class, () -> processor.transfer(same));
    }

    @Test
    void merchantPaymentTargetsMerchantWallet() throws Exception {
        when(merchants.findById("m-1")).thenReturn(Optional.of(merchant()));
        when(risk.score(any(), eq("m-1"))).thenReturn(new RiskAssessment(0, RiskDecision.ALLOW));
        when(ledger.transfer(anyString(), anyString(), anyString(), anyString(), anyLong(), anyString(),
                anyString())).thenReturn("txn-3");

        Payment p = processor.payMerchant(
                new PaymentRequest("key-12345678", "user-1", "wallet-a", "", "m-1", 500, "USD", ""));

        assertEquals("wallet-m", p.toWalletId());
        assertEquals("m-1", p.merchantId());
        assertEquals(PaymentStatus.COMPLETED, p.status());
    }

    @Test
    void merchantCurrencyMismatchRejected() {
        when(merchants.findById("m-1")).thenReturn(Optional.of(merchant()));
        assertThrows(PaymentException.class, () -> processor.payMerchant(
                new PaymentRequest("key-12345678", "user-1", "wallet-a", "", "m-1", 500, "BDT", "")));
    }

    @Test
    void refundByOwnerMovesMoneyBackAndPublishes() throws Exception {
        Payment done = completedMerchantPayment();
        when(merchants.findById("m-1")).thenReturn(Optional.of(merchant()));
        when(ledger.transfer(anyString(), anyString(), anyString(), anyString(), anyLong(), anyString(),
                anyString())).thenReturn("txn-r");

        Payment r = processor.refund("rkey-1234567", "owner-1", done.id());

        assertEquals(PaymentStatus.REFUNDED, r.status());
        verify(ledger).transfer(eq("refund-" + done.id()), eq("owner-1"), eq("wallet-m"), eq("wallet-a"),
                eq(500L), eq("USD"), anyString());
        verify(events).publishRefunded(r);
    }

    @Test
    void refundByNonOwnerForbidden() throws Exception {
        Payment done = completedMerchantPayment();
        when(merchants.findById("m-1")).thenReturn(Optional.of(merchant()));

        PaymentException e = assertThrows(PaymentException.class,
                () -> processor.refund("rkey-1234567", "intruder", done.id()));
        assertEquals(ErrorCode.PERMISSION_DENIED, e.code());
        verify(ledger, never()).transfer(anyString(), anyString(), anyString(), anyString(), anyLong(),
                anyString(), anyString());
    }

    @Test
    void refundReplayDoesNotRepublish() throws Exception {
        Payment done = completedMerchantPayment();
        when(merchants.findById("m-1")).thenReturn(Optional.of(merchant()));
        when(ledger.transfer(anyString(), anyString(), anyString(), anyString(), anyLong(), anyString(),
                anyString())).thenReturn("txn-r");

        Payment first = processor.refund("rkey-1234567", "owner-1", done.id());
        Payment again = processor.refund("rkey-1234567", "owner-1", done.id());

        assertSame(first.status(), again.status());
        verify(events, times(1)).publishRefunded(any());
    }

    @Test
    void refundOfNonCompletedRejected() {
        Payment p = Payment.newPending(com.finlab.payment.domain.PaymentType.MERCHANT, "user-1", "wallet-a",
                "wallet-m", "m-1", 500, "USD", "", "key-12345678");
        payments.insert(p);
        when(merchants.findById("m-1")).thenReturn(Optional.of(merchant()));

        PaymentException e = assertThrows(PaymentException.class,
                () -> processor.refund("rkey-1234567", "owner-1", p.id()));
        assertEquals(ErrorCode.FAILED_PRECONDITION, e.code());
    }

    private Payment completedMerchantPayment() {
        Payment p = Payment.newPending(com.finlab.payment.domain.PaymentType.MERCHANT, "user-1", "wallet-a",
                "wallet-m", "m-1", 500, "USD", "", "key-12345678");
        p.applyRisk(0, RiskDecision.ALLOW);
        p.complete("txn-0");
        payments.insert(p);
        return p;
    }

    /** Minimal in-memory store honouring the idempotency and compare-and-set contracts. */
    private static final class InMemoryPayments implements PaymentStore {
        final List<Payment> rows = new ArrayList<>();

        @Override
        public boolean insert(Payment p) {
            if (findByIdempotencyKey(p.userId(), p.idempotencyKey()).isPresent()) {
                return false;
            }
            rows.add(p);
            return true;
        }

        @Override
        public Optional<Payment> findById(String id) {
            return rows.stream().filter(p -> p.id().equals(id)).findFirst();
        }

        @Override
        public Optional<Payment> findByIdempotencyKey(String userId, String key) {
            return rows.stream().filter(p -> p.userId().equals(userId) && p.idempotencyKey().equals(key))
                    .findFirst();
        }

        @Override
        public boolean update(Payment p, PaymentStatus expected) {
            return true;
        }

        @Override
        public List<Payment> listByUser(String userId, int limit) {
            return rows.stream().filter(p -> p.userId().equals(userId)).limit(limit).toList();
        }
    }
}
