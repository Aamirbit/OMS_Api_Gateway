package com.oms.apiGateway.correlation;

import java.util.regex.Pattern;

public final class CorrelationIdContext {

    public static final String HEADER_NAME = "X-Correlation-ID";
    public static final String EXCHANGE_ATTRIBUTE = CorrelationIdContext.class.getName() + ".correlationId";
    public static final String REACTOR_CONTEXT_KEY = CorrelationIdContext.class.getName() + ".correlationId";

    private static final Pattern VALID_CORRELATION_ID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    private CorrelationIdContext() {
    }

    public static boolean isValid(String correlationId) {
        return correlationId != null && VALID_CORRELATION_ID.matcher(correlationId).matches();
    }
}
