package com.finlab.payment.domain;

import java.time.Instant;

/** Immutable merchant record. The webhook secret is never part of toString. */
public record Merchant(
        String id,
        String ownerUserId,
        String name,
        String walletId,
        String webhookUrl,
        String webhookSecret,
        String currency,
        Instant createdAt) {

    public boolean isOwnedBy(String userId) {
        return ownerUserId.equals(userId);
    }

    @Override
    public String toString() {
        return "Merchant[id=" + id + ", name=" + name + "]";
    }
}
