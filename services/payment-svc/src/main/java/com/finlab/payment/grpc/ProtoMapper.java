package com.finlab.payment.grpc;

import com.finlab.payment.domain.Merchant;
import com.finlab.payment.domain.Payment;

final class ProtoMapper {
    private ProtoMapper() {}

    static com.finlab.proto.payment.v1.Payment toProto(Payment p) {
        return com.finlab.proto.payment.v1.Payment.newBuilder()
                .setId(p.id())
                .setType(p.type().name())
                .setStatus(p.status().name())
                .setUserId(p.userId())
                .setFromWalletId(p.fromWalletId())
                .setToWalletId(p.toWalletId())
                .setMerchantId(p.merchantId() == null ? "" : p.merchantId())
                .setAmountMinor(p.amountMinor())
                .setCurrency(p.currency())
                .setNote(p.note())
                .setRiskScore(p.riskScore())
                .setRiskDecision(p.riskDecisionName())
                .setFailureReason(p.failureReason())
                .setLedgerTxnId(p.ledgerTxnId())
                .setCreatedAt(p.createdAt().toString())
                .setUpdatedAt(p.updatedAt().toString())
                .build();
    }

    static com.finlab.proto.payment.v1.Merchant toProto(Merchant m) {
        return com.finlab.proto.payment.v1.Merchant.newBuilder()
                .setId(m.id())
                .setOwnerUserId(m.ownerUserId())
                .setName(m.name())
                .setWalletId(m.walletId())
                .setWebhookUrl(m.webhookUrl())
                .setCurrency(m.currency())
                .setCreatedAt(m.createdAt().toString())
                .build();
    }
}
