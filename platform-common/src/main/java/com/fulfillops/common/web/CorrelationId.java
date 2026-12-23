package com.fulfillops.common.web;

import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;

public final class CorrelationId {

    public static final String HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "correlationId";
    /** Restricting the alphabet stops callers from injecting line breaks into logs. */
    private static final Pattern SAFE_VALUE = Pattern.compile("[A-Za-z0-9_-]{8,64}");

    private CorrelationId() {
    }

    public static String acceptOrGenerate(String candidate) {
        return candidate != null && SAFE_VALUE.matcher(candidate).matches() ? candidate : UUID.randomUUID().toString();
    }

    public static String current() {
        return MDC.get(MDC_KEY);
    }

    public static String currentOrGenerate() {
        return acceptOrGenerate(current());
    }
}
