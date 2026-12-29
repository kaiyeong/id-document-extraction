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

    @Value("${document.confidence.minimum:0.80}")
    private double confidenceMinimum;

    @Value("${document.confidence.critical.min:0.75}")
    private double criticalConfidenceMinimum;

    @Value("${document.confidence.noncritical.min:0.50}")
    private double nonCriticalConfidenceMinimum;

    @Value("${document.classification.min.score:0.45}")
    private double classificationMinScore;

    @Value("${document.classification.review.threshold:0.70}")
    private double classificationReviewThreshold;

    @Value("${document.reconciliation.prefer.valid.mrz:true}")
    private boolean preferValidMrz;

    @Value("${document.validation.expired.action:REVIEW}")
    private String expiredAction;

    @Value("${document.mykad.gender.conflict.prefer:IC_PARITY}")
    private String myKadGenderConflictPrefer;

    @Value("${document.mrz.ocr.iso.correction.penalty:0.95}")
    private double mrzIsoCorrectionPenalty;

    @Value("${document.mrz.ocr.unchecked.penalty:0.85}")
    private double mrzUncheckedCorrectionPenalty;

    @Value("${document.response.include.debug:false}")
    private boolean includeDebug;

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

    public double getConfidenceMinimum() {
        return confidenceMinimum;
    }

    public double getCriticalConfidenceMinimum() {
        return criticalConfidenceMinimum;
    }

    public double getNonCriticalConfidenceMinimum() {
        return nonCriticalConfidenceMinimum;
    }

    public double getClassificationMinScore() {
        return classificationMinScore;
    }

    public double getClassificationReviewThreshold() {
        return classificationReviewThreshold;
    }

    public boolean isPreferValidMrz() {
        return preferValidMrz;
    }

    public String getExpiredAction() {
        return envOrDefault("DOCUMENT_VALIDATION_EXPIRED_ACTION", expiredAction);
    }

    public String getMyKadGenderConflictPrefer() {
        return envOrDefault("DOCUMENT_MYKAD_GENDER_CONFLICT_PREFER", myKadGenderConflictPrefer);
    }

    public double getMrzIsoCorrectionPenalty() {
        return mrzIsoCorrectionPenalty;
    }

    public double getMrzUncheckedCorrectionPenalty() {
        return mrzUncheckedCorrectionPenalty;
    }

    public boolean isIncludeDebug() {
        return envBoolOrDefault("DOCUMENT_INCLUDE_DEBUG", includeDebug);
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
