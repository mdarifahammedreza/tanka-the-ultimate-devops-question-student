package com.finlab.payment.service;

/** Validated-at-the-boundary input for Transfer and PayMerchant. merchantId is empty for transfers. */
public record PaymentRequest(
        String idempotencyKey,
        String userId,
        String fromWalletId,
        String toWalletId,
        String merchantId,
        long amountMinor,
        String currency,
        String note) {}
