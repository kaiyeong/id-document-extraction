package com.ubicompsystem.document.service;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.exception.DocumentServiceException;
import com.ubicompsystem.document.model.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class ApiTokenService {

    private static final Logger log = LoggerFactory.getLogger(ApiTokenService.class);
    private final ServiceConfig config;

    @Autowired
    public ApiTokenService(ServiceConfig config) {
        this.config = config;
    }

    @PostConstruct
    public void warnIfDisabled() {
        String configuredToken = config.getApiToken();
        if (configuredToken == null || configuredToken.trim().isEmpty()) {
            log.warn("DOCUMENT_API_TOKEN is empty; API token authentication is DISABLED (local dev only).");
        }
    }

    public void validateCallerToken(String xApiToken, String authorizationHeader) {
        String configuredToken = config.getApiToken();
        if (configuredToken == null || configuredToken.trim().isEmpty()) {
            return;
        }
        String expected = configuredToken.trim();
        if (xApiToken != null && constantTimeEquals(expected, xApiToken.trim())) {
            return;
        }
        if (authorizationHeader != null && authorizationHeader.startsWith("Bearer ")) {
            String bearer = authorizationHeader.substring("Bearer ".length()).trim();
            if (constantTimeEquals(expected, bearer)) {
                return;
            }
        }
        throw new DocumentServiceException(ErrorCode.UNAUTHORIZED, "Invalid or missing API token.");
    }

    private static boolean constantTimeEquals(String expected, String provided) {
        if (expected == null || provided == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8)
        );
    }
}
