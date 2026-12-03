package com.ubicompsystem.document.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.exception.DocumentServiceException;
import com.ubicompsystem.document.model.ErrorCode;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class ApiTokenServiceTest {

    @Test
    public void emptyConfigAllowsRequests() {
        ApiTokenService service = newService("");
        service.validateCallerToken(null, null);
    }

    @Test
    public void missingTokenThrowsUnauthorized() {
        ApiTokenService service = newService("secret-123");
        try {
            service.validateCallerToken(null, null);
            fail("Expected DocumentServiceException");
        } catch (DocumentServiceException ex) {
            assertEquals(ErrorCode.UNAUTHORIZED, ex.getErrorCode());
        }
    }

    @Test
    public void wrongTokenThrowsUnauthorized() {
        ApiTokenService service = newService("secret-123");
        try {
            service.validateCallerToken("wrong", null);
            fail("Expected DocumentServiceException");
        } catch (DocumentServiceException ex) {
            assertEquals(ErrorCode.UNAUTHORIZED, ex.getErrorCode());
        }
    }

    @Test
    public void correctXApiTokenPasses() {
        ApiTokenService service = newService("secret-123");
        service.validateCallerToken("secret-123", null);
    }

    @Test
    public void correctBearerTokenPasses() {
        ApiTokenService service = newService("secret-123");
        service.validateCallerToken(null, "Bearer secret-123");
    }

    private static ApiTokenService newService(String token) {
        ServiceConfig config = new ServiceConfig();
        ReflectionTestUtils.setField(config, "apiToken", token);
        return new ApiTokenService(config);
    }
}
