package com.finlab.payment.store;

import com.finlab.payment.domain.Payment;
import com.finlab.payment.domain.PaymentStatus;
import com.finlab.payment.domain.PaymentType;
import com.finlab.payment.domain.RiskDecision;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcPaymentStore implements PaymentStore {
    private static final RowMapper<Payment> MAPPER = JdbcPaymentStore::map;
    private final JdbcTemplate jdbc;

    public JdbcPaymentStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insert(Payment p) {
        int rows = jdbc.update("INSERT INTO payments (id, type, status, user_id, from_wallet_id, to_wallet_id,"
                        + " merchant_id, amount_minor, currency, note, risk_score, risk_decision, failure_reason,"
                        + " ledger_txn_id, idempotency_key, created_at, updated_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
                        + " ON CONFLICT (user_id, idempotency_key) DO NOTHING",
                p.id(), p.type().name(), p.status().name(), p.userId(), p.fromWalletId(), p.toWalletId(),
                p.merchantId() == null ? "" : p.merchantId(), p.amountMinor(), p.currency(), p.note(),
                p.riskScore(), p.riskDecisionName(), p.failureReason(), p.ledgerTxnId(), p.idempotencyKey(),
                p.createdAt().atOffset(ZoneOffset.UTC), p.updatedAt().atOffset(ZoneOffset.UTC));
        return rows == 1;
    }

    @Override
    public Optional<Payment> findById(String id) {
        return jdbc.query("SELECT * FROM payments WHERE id = ?", MAPPER, id).stream().findFirst();
    }

    @Override
    public Optional<Payment> findByIdempotencyKey(String userId, String key) {
        return jdbc.query("SELECT * FROM payments WHERE user_id = ? AND idempotency_key = ?", MAPPER, userId, key)
                .stream().findFirst();
    }

    @Override
    public boolean update(Payment p, PaymentStatus expected) {
        int rows = jdbc.update("UPDATE payments SET status = ?, risk_score = ?, risk_decision = ?,"
                        + " failure_reason = ?, ledger_txn_id = ?, updated_at = ? WHERE id = ? AND status = ?",
                p.status().name(), p.riskScore(), p.riskDecisionName(), p.failureReason(), p.ledgerTxnId(),
                p.updatedAt().atOffset(ZoneOffset.UTC), p.id(), expected.name());
        return rows == 1;
    }

    @Override
    public List<Payment> listByUser(String userId, int limit) {
        return jdbc.query("SELECT * FROM payments WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                MAPPER, userId, limit);
    }

    private static Payment map(ResultSet rs, int row) throws SQLException {
        String decision = rs.getString("risk_decision");
        String merchantId = rs.getString("merchant_id");
        return Payment.restore(rs.getString("id"), PaymentType.valueOf(rs.getString("type")),
                PaymentStatus.valueOf(rs.getString("status")), rs.getString("user_id"),
                rs.getString("from_wallet_id"), rs.getString("to_wallet_id"),
                merchantId.isEmpty() ? null : merchantId, rs.getLong("amount_minor"), rs.getString("currency"),
                rs.getString("note"), rs.getInt("risk_score"),
                decision.isEmpty() ? null : RiskDecision.valueOf(decision), rs.getString("failure_reason"),
                rs.getString("ledger_txn_id"), rs.getString("idempotency_key"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("updated_at", OffsetDateTime.class).toInstant());
    }
}
