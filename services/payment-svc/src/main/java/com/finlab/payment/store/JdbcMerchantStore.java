package com.finlab.payment.store;

import com.finlab.payment.domain.Merchant;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcMerchantStore implements MerchantStore {
    private static final RowMapper<Merchant> MAPPER = JdbcMerchantStore::map;
    private final JdbcTemplate jdbc;

    public JdbcMerchantStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(Merchant m) {
        jdbc.update("INSERT INTO merchants (id, owner_user_id, name, wallet_id, webhook_url, webhook_secret,"
                        + " currency, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                m.id(), m.ownerUserId(), m.name(), m.walletId(), m.webhookUrl(), m.webhookSecret(),
                m.currency(), m.createdAt().atOffset(ZoneOffset.UTC));
    }

    @Override
    public Optional<Merchant> findById(String id) {
        return jdbc.query("SELECT * FROM merchants WHERE id = ?", MAPPER, id).stream().findFirst();
    }

    private static Merchant map(ResultSet rs, int row) throws SQLException {
        return new Merchant(rs.getString("id"), rs.getString("owner_user_id"), rs.getString("name"),
                rs.getString("wallet_id"), rs.getString("webhook_url"), rs.getString("webhook_secret"),
                rs.getString("currency"), rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
