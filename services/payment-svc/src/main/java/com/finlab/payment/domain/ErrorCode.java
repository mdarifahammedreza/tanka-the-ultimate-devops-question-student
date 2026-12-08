package com.finlab.payment.domain;

/** Transport-neutral error kinds; the gRPC layer maps them to status codes. */
public enum ErrorCode { INVALID_ARGUMENT, NOT_FOUND, PERMISSION_DENIED, FAILED_PRECONDITION, INTERNAL }
