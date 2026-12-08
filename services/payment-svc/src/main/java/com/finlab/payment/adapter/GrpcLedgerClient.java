package com.finlab.payment.adapter;

import com.finlab.payment.port.LedgerClient;
import com.finlab.payment.port.LedgerException;
import com.finlab.proto.wallet.v1.CreateWalletRequest;
import com.finlab.proto.wallet.v1.PostTransferRequest;
import com.finlab.proto.wallet.v1.WalletServiceGrpc;
import io.grpc.Channel;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;

public class GrpcLedgerClient implements LedgerClient {
    private final WalletServiceGrpc.WalletServiceBlockingStub stub;

    public GrpcLedgerClient(Channel walletChannel) {
        this.stub = WalletServiceGrpc.newBlockingStub(walletChannel);
    }

    @Override
    public String transfer(String key, String actingUserId, String from, String to, long amountMinor,
                           String currency, String reference) throws LedgerException {
        try {
            return stub.postTransfer(PostTransferRequest.newBuilder()
                    .setIdempotencyKey(key)
                    .setActingUserId(actingUserId)
                    .setFromWalletId(from)
                    .setToWalletId(to)
                    .setAmountMinor(amountMinor)
                    .setCurrency(currency)
                    .setReference(reference)
                    .build()).getTxnId();
        } catch (StatusRuntimeException e) {
            // wallet-svc also uses FAILED_PRECONDITION for currency_mismatch, so match the reason too.
            boolean insufficient = e.getStatus().getCode() == Status.Code.FAILED_PRECONDITION
                    && "insufficient_funds".equals(e.getStatus().getDescription());
            throw new LedgerException("wallet PostTransfer failed: " + e.getStatus().getCode(), insufficient, e);
        }
    }

    @Override
    public String createWallet(String ownerId, String currency) throws LedgerException {
        try {
            return stub.createWallet(CreateWalletRequest.newBuilder().setOwnerId(ownerId).setCurrency(currency)
                    .build()).getWallet().getId();
        } catch (StatusRuntimeException e) {
            throw new LedgerException("wallet CreateWallet failed: " + e.getStatus().getCode(), false, e);
        }
    }
}
