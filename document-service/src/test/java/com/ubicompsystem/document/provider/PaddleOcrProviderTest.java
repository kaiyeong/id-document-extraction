package com.ubicompsystem.document.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.exception.ProviderException;
import com.ubicompsystem.document.model.DocumentExtractionRequest;
import com.ubicompsystem.document.model.ErrorCode;
import com.ubicompsystem.document.model.ProviderExtractionResult;
import com.ubicompsystem.document.model.ProviderStatus;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import org.junit.After;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class PaddleOcrProviderTest {

    private HttpServer server;

    @After
    public void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void extractsTextBlocksAndMrzCandidatesFromMockServer() throws Exception {
        String json = "{"
                + "\"success\":true,"
                + "\"engine\":\"paddleocr\","
                + "\"version\":\"2.8.1\","
                + "\"processingTimeMs\":120,"
                + "\"image\":{\"width\":800,\"height\":500},"
                + "\"textBlocks\":[{\"text\":\"PASSPORT\",\"confidence\":0.99,\"boundingBox\":[[10,10],[100,10],[100,30],[10,30]]}],"
                + "\"mrzCandidates\":[{\"text\":\"P<UTODOE<<JOHN<<<<\",\"confidence\":0.95,\"boundingBox\":[[10,400],[700,400],[700,430],[10,430]]}],"
                + "\"warnings\":[]"
                + "}";

        startServer(200, json, 0);
        PaddleOcrProvider provider = newProvider("http://localhost:" + server.getAddress().getPort(), 2000, 2000);

        ProviderStatus health = provider.checkHealth();
        assertTrue(health.isHealthy());

        ProviderExtractionResult result = provider.extract(sampleRequest());
        assertTrue(result.isSuccess());
        assertEquals("PADDLE_OCR", result.getProviderName());
        assertEquals(1, result.getTextBlocks().size());
        assertEquals("PASSPORT", result.getTextBlocks().get(0).getText());
        assertEquals(1, result.getMrzCandidates().size());
    }

    @Test
    public void mapsConnectionRefusedToProviderUnavailable() throws Exception {
        int unusedPort;
        try (ServerSocket ss = new ServerSocket(0)) {
            unusedPort = ss.getLocalPort();
        }
        PaddleOcrProvider provider = newProvider("http://localhost:" + unusedPort, 500, 500);

        ProviderStatus health = provider.checkHealth();
        assertFalse(health.isHealthy());

        try {
            provider.extract(sampleRequest());
            fail("Expected ProviderException");
        } catch (ProviderException ex) {
            assertEquals(ErrorCode.PROVIDER_UNAVAILABLE, ex.getErrorCode());
        }
    }

    @Test
    public void mapsReadTimeoutToProviderTimeout() throws Exception {
        startServer(200, "{\"success\":true}", 600);
        PaddleOcrProvider provider = newProvider("http://localhost:" + server.getAddress().getPort(), 500, 150);

        try {
            provider.extract(sampleRequest());
            fail("Expected ProviderException");
        } catch (ProviderException ex) {
            assertEquals(ErrorCode.PROVIDER_TIMEOUT, ex.getErrorCode());
        }
    }

    @Test
    public void mapsRemote503ToProviderUnavailable() throws Exception {
        startServer(503, "{\"success\":false,\"error\":{\"code\":\"OCR_FAILED\",\"message\":\"not ready\"}}", 0);
        PaddleOcrProvider provider = newProvider("http://localhost:" + server.getAddress().getPort(), 1000, 1000);

        try {
            provider.extract(sampleRequest());
            fail("Expected ProviderException");
        } catch (ProviderException ex) {
            assertEquals(ErrorCode.PROVIDER_UNAVAILABLE, ex.getErrorCode());
        }
    }

    private void startServer(final int status, final String body, final long delayMs) throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                if (delayMs > 0) {
                    try {
                        Thread.sleep(delayMs);
                    } catch (InterruptedException ignored) {
                    }
                }
                byte[] respBytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, respBytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(respBytes);
                }
            }
        });
        server.start();
    }

    private static PaddleOcrProvider newProvider(String url, int connectMs, int readMs) {
        ServiceConfig config = new ServiceConfig();
        ReflectionTestUtils.setField(config, "paddleOcrUrl", url);
        ReflectionTestUtils.setField(config, "paddleOcrConnectTimeoutMs", connectMs);
        ReflectionTestUtils.setField(config, "paddleOcrReadTimeoutMs", readMs);
        ReflectionTestUtils.setField(config, "paddleOcrConnectRetries", 1);
        return new PaddleOcrProvider(config);
    }

    private static DocumentExtractionRequest sampleRequest() {
        DocumentExtractionRequest req = new DocumentExtractionRequest();
        req.setRequestId("req-test");
        req.setFilename("test.png");
        req.setContentType("image/png");
        req.setImageBytes(new byte[]{1, 2, 3, 4});
        return req;
    }
}
