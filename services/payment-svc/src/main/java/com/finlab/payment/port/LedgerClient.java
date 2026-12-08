package com.finlab.payment.port;

public interface LedgerClient {
    /** Idempotent on idempotencyKey. Returns the ledger txn id. */
    String transfer(String idempotencyKey, String actingUserId, String fromWalletId, String toWalletId,
                    long amountMinor, String currency, String reference) throws LedgerException;

    /** Returns the new wallet id. */
    String createWallet(String ownerId, String currency) throws LedgerException;
}
