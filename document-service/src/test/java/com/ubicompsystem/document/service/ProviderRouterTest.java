package com.ubicompsystem.document.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.exception.DocumentServiceException;
import com.ubicompsystem.document.model.DocumentExtractionRequest;
import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.ErrorCode;
import com.ubicompsystem.document.model.ProviderExtractionResult;
import com.ubicompsystem.document.model.ProviderStatus;
import com.ubicompsystem.document.provider.DocumentExtractionProvider;
import java.util.Collections;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class ProviderRouterTest {

    private DocumentExtractionProvider paddleProvider;
    private ProviderRouter router;

    @Before
    public void setUp() {
        ServiceConfig config = new ServiceConfig();
        ReflectionTestUtils.setField(config, "primaryProvider", "PADDLE_OCR");

        paddleProvider = mock(DocumentExtractionProvider.class);
        when(paddleProvider.getProviderName()).thenReturn("PADDLE_OCR");
        when(paddleProvider.supports(DocumentType.PASSPORT)).thenReturn(true);
        when(paddleProvider.checkHealth()).thenReturn(
                new ProviderStatus("PADDLE_OCR", true, true, "UP", "ok"));

        router = new ProviderRouter(config, Collections.singletonList(paddleProvider));
    }

    @Test
    public void routesToPrimaryProvider() {
        DocumentExtractionRequest req = new DocumentExtractionRequest();
        req.setDocumentType(DocumentType.PASSPORT);

        ProviderExtractionResult expected = new ProviderExtractionResult();
        expected.setSuccess(true);
        expected.setProviderName("PADDLE_OCR");
        when(paddleProvider.extract(req)).thenReturn(expected);

        ProviderExtractionResult actual = router.routeAndExtract(req);
        assertEquals("PADDLE_OCR", actual.getProviderName());
        assertTrue(actual.isSuccess());
    }

    @Test
    public void unconfiguredProviderThrowsProviderNotConfigured() {
        DocumentExtractionRequest req = new DocumentExtractionRequest();
        req.setRequestedProvider("GEMINI_VISION");
        req.setDocumentType(DocumentType.PASSPORT);

        try {
            router.routeAndExtract(req);
            fail("Expected DocumentServiceException");
        } catch (DocumentServiceException ex) {
            assertEquals(ErrorCode.PROVIDER_NOT_CONFIGURED, ex.getErrorCode());
        }
    }

    @Test
    public void checkAllProviderHealthReturnsMap() {
        Map<String, ProviderStatus> statuses = router.checkAllProviderHealth();
        assertTrue(statuses.containsKey("PADDLE_OCR"));
        assertTrue(statuses.get("PADDLE_OCR").isHealthy());
    }
}
