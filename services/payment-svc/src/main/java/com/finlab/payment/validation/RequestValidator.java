package com.finlab.payment.validation;

import com.finlab.payment.domain.ErrorCode;
import com.finlab.payment.domain.PaymentException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Boundary validation for every client-supplied value. Invalid input is rejected, never coerced.
 * Error messages never echo the offending value (log/XSS injection).
 */
public final class RequestValidator {
    public static final long MAX_AMOUNT_MINOR = 100_000_000L;
    private static final Set<String> CURRENCIES = Set.of("USD", "BDT");
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");
    private static final Pattern ID = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    private RequestValidator() {}

    public static void idempotencyKey(String v) {
        require(v != null && IDEMPOTENCY_KEY.matcher(v).matches(),
                "idempotency_key must be 8-64 chars of [A-Za-z0-9_-]");
    }

    public static void id(String field, String v) {
        require(v != null && ID.matcher(v).matches(), field + " is missing or malformed");
    }

    public static void amount(long minor) {
        require(minor > 0 && minor <= MAX_AMOUNT_MINOR, "amount_minor must be between 1 and " + MAX_AMOUNT_MINOR);
    }

    public static void currency(String v) {
        require(v != null && CURRENCIES.contains(v), "currency must be USD or BDT");
    }

    public static void note(String v) {
        require(v != null, "note is missing");
        text("note", v, 0, 140);
    }

    public static void merchantName(String v) {
        require(v != null, "name is missing");
        text("name", v, 1, 100);
    }

    public static void webhookUrl(String v) {
        require(v != null && !v.isEmpty() && v.length() <= 2048, "webhook_url must be 1-2048 chars");
        URI uri;
        try {
            uri = new URI(v);
        } catch (URISyntaxException e) {
            throw invalid("webhook_url is not a valid URL");
        }
        String scheme = uri.getScheme();
        require(("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) && uri.getHost() != null
                && uri.getUserInfo() == null, "webhook_url must be an http(s) URL without credentials");
        require(v.chars().noneMatch(Character::isISOControl), "webhook_url contains control characters");
    }

    public static void listLimit(int limit) {
        require(limit >= 0 && limit <= 100, "limit must be between 1 and 100");
    }

    private static void text(String field, String v, int min, int max) {
        int len = v.codePointCount(0, v.length());
        require(len >= min && len <= max, field + " must be " + min + "-" + max + " characters");
        boolean bad = v.chars().anyMatch(c -> Character.isISOControl(c) || c == '<' || c == '>');
        require(!bad, field + " contains forbidden characters");
    }

    private static void require(boolean ok, String message) {
        if (!ok) {
            throw invalid(message);
        }
    }

    private static PaymentException invalid(String message) {
        return new PaymentException(ErrorCode.INVALID_ARGUMENT, message);
    }
}
