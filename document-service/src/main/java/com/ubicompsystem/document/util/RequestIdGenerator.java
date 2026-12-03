package com.ubicompsystem.document.util;

import java.util.UUID;

public final class RequestIdGenerator {

    private RequestIdGenerator() {
    }

    public static String resolveOrGenerate(String callerRequestId) {
        if (callerRequestId != null && !callerRequestId.trim().isEmpty()) {
            return callerRequestId.trim();
        }
        return "req-" + UUID.randomUUID().toString();
    }
}
