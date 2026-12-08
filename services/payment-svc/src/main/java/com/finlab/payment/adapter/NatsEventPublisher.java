package com.finlab.payment.adapter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finlab.payment.domain.Payment;
import com.finlab.payment.port.EventPublisher;
import io.micrometer.core.instrument.MeterRegistry;
import io.nats.client.impl.Headers;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class NatsEventPublisher implements EventPublisher {
    private static final Logger log = LoggerFactory.getLogger(NatsEventPublisher.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final NatsClient nats;
    private final MeterRegistry metrics;

    public NatsEventPublisher(NatsClient nats, MeterRegistry metrics) {
        this.nats = nats;
        this.metrics = metrics;
    }

    @Override
    public void publishCompleted(Payment p) {
        publish("payments.completed", p);
    }

    @Override
    public void publishRefunded(Payment p) {
        publish("payments.refunded", p);
    }

    private void publish(String subject, Payment p) {
        String eventId = UUID.randomUUID().toString();
        try {
            byte[] body = JSON.writeValueAsBytes(envelope(eventId, subject, p));
            Headers headers = new Headers().add("Nats-Msg-Id", eventId);
            nats.jetStream().publish(subject, headers, body);
            metrics.counter("payment_svc_events_published", "subject", subject).increment();
        } catch (Exception e) {
            metrics.counter("payment_svc_events_publish_failures", "subject", subject).increment();
            log.error("event publish failed subject={} payment_id={}", subject, p.id(), e);
        }
    }

    static Map<String, Object> envelope(String eventId, String subject, Payment p) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("id", eventId);
        e.put("type", subject);
        e.put("created_at", Instant.now().toString());
        e.put("data", data(p));
        return e;
    }

    static Map<String, Object> data(Payment p) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("id", p.id());
        d.put("type", p.type().name());
        d.put("status", p.status().name());
        d.put("user_id", p.userId());
        d.put("from_wallet_id", p.fromWalletId());
        d.put("to_wallet_id", p.toWalletId());
        d.put("merchant_id", p.merchantId() == null ? "" : p.merchantId());
        d.put("amount_minor", p.amountMinor());
        d.put("currency", p.currency());
        d.put("note", p.note());
        d.put("risk_score", p.riskScore());
        d.put("risk_decision", p.riskDecisionName());
        d.put("failure_reason", p.failureReason());
        d.put("ledger_txn_id", p.ledgerTxnId());
        d.put("created_at", p.createdAt().toString());
        d.put("updated_at", p.updatedAt().toString());
        return d;
    }
}
