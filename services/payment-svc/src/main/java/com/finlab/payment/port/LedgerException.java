package com.finlab.payment.port;

public class LedgerException extends Exception {
    private final boolean insufficientFunds;

    public LedgerException(String message, boolean insufficientFunds, Throwable cause) {
        super(message, cause);
        this.insufficientFunds = insufficientFunds;
    }

    public boolean isInsufficientFunds() {
        return insufficientFunds;
    }
}
