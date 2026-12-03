package com.ubicompsystem.document.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ServiceConfig {

    @Value("${document.provider.primary:PADDLE_OCR}")
    private String primaryProvider;

    @Value("${document.provider.fallback:GEMINI_VISION}")
    private String fallbackProvider;

    @Value("${document.storage.enabled:false}")
    private boolean storageEnabled;

    @Value("${document.max.upload.bytes:10485760}")
    private long maxUploadBytes;

    @Value("${document.min.image.width:200}")
    private int minImageWidth;

    @Value("${document.min.image.height:200}")
    private int minImageHeight;

    @Value("${document.max.image.width:10000}")
    private int maxImageWidth;

    @Value("${document.max.image.height:10000}")
    private int maxImageHeight;

    @Value("${paddleocr.url:http://localhost:8000}")
    private String paddleOcrUrl;

    @Value("${paddleocr.connect.timeout.ms:5000}")
    private int paddleOcrConnectTimeoutMs;

    @Value("${paddleocr.read.timeout.ms:30000}")
    private int paddleOcrReadTimeoutMs;

    @Value("${paddleocr.connect.retries:1}")
    private int paddleOcrConnectRetries;

    @Value("${document.api.token:}")
    private String apiToken;

    @Value("${paddleocr.api.token:}")
    private String paddleOcrApiToken;

    private static String envOrDefault(String envName, String fallback) {
        String val = System.getenv(envName);
        return (val != null && !val.trim().isEmpty()) ? val.trim() : fallback;
    }

    private static int envIntOrDefault(String envName, int fallback) {
        String val = System.getenv(envName);
        if (val != null && !val.trim().isEmpty()) {
            try {
                return Integer.parseInt(val.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static boolean envBoolOrDefault(String envName, boolean fallback) {
        String val = System.getenv(envName);
        if (val != null && !val.trim().isEmpty()) {
            return Boolean.parseBoolean(val.trim());
        }
        return fallback;
    }

    public String getPrimaryProvider() {
        return envOrDefault("DOCUMENT_PROVIDER_PRIMARY", primaryProvider);
    }

    public String getFallbackProvider() {
        return envOrDefault("DOCUMENT_PROVIDER_FALLBACK", fallbackProvider);
    }

    public boolean isStorageEnabled() {
        return envBoolOrDefault("DOCUMENT_STORAGE_ENABLED", storageEnabled);
    }

    public long getMaxUploadBytes() {
        return maxUploadBytes;
    }

    public int getMinImageWidth() {
        return minImageWidth;
    }

    public int getMinImageHeight() {
        return minImageHeight;
    }

    public int getMaxImageWidth() {
        return maxImageWidth;
    }

    public int getMaxImageHeight() {
        return maxImageHeight;
    }

    public String getPaddleOcrUrl() {
        return envOrDefault("PADDLEOCR_URL", paddleOcrUrl);
    }

    public int getPaddleOcrConnectTimeoutMs() {
        return envIntOrDefault("PADDLEOCR_CONNECT_TIMEOUT_MS", paddleOcrConnectTimeoutMs);
    }

    public int getPaddleOcrReadTimeoutMs() {
        return envIntOrDefault("PADDLEOCR_READ_TIMEOUT_MS", paddleOcrReadTimeoutMs);
    }

    public int getPaddleOcrConnectRetries() {
        return envIntOrDefault("PADDLEOCR_CONNECT_RETRIES", paddleOcrConnectRetries);
    }

    public String getApiToken() {
        return envOrDefault("DOCUMENT_API_TOKEN", apiToken);
    }

    public String getPaddleOcrApiToken() {
        return envOrDefault("PADDLEOCR_API_TOKEN", paddleOcrApiToken);
    }
}
