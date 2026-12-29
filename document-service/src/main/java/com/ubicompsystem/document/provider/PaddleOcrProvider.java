package com.ubicompsystem.document.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.exception.ProviderException;
import com.ubicompsystem.document.model.DocumentExtractionRequest;
import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.ErrorCode;
import com.ubicompsystem.document.model.MrzCandidate;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.model.ProviderExtractionResult;
import com.ubicompsystem.document.model.ProviderStatus;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import org.apache.http.HttpEntity;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.conn.ConnectTimeoutException;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.mime.MultipartEntityBuilder;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class PaddleOcrProvider implements DocumentExtractionProvider {

    public static final String PROVIDER_NAME = "PADDLE_OCR";
    private static final Logger log = LoggerFactory.getLogger(PaddleOcrProvider.class);

    private final ServiceConfig config;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public PaddleOcrProvider(ServiceConfig config) {
        this.config = config;
    }

    @Override
    public String getProviderName() {
        return PROVIDER_NAME;
    }

    @Override
    public boolean supports(DocumentType documentType) {
        return true;
    }

    @Override
    public ProviderStatus checkHealth() {
        String baseUrl = trimTrailingSlash(config.getPaddleOcrUrl());
        if (baseUrl.isEmpty()) {
            return new ProviderStatus(PROVIDER_NAME, false, false, "NOT_CONFIGURED", "paddleocr.url is not set");
        }

        RequestConfig reqConfig = RequestConfig.custom()
                .setConnectTimeout(config.getPaddleOcrConnectTimeoutMs())
                .setSocketTimeout(config.getPaddleOcrConnectTimeoutMs())
                .setConnectionRequestTimeout(config.getPaddleOcrConnectTimeoutMs())
                .build();

        try (CloseableHttpClient client = HttpClients.custom().setDefaultRequestConfig(reqConfig).build()) {
            HttpGet get = new HttpGet(baseUrl + "/health");
            try (CloseableHttpResponse resp = client.execute(get)) {
                int code = resp.getStatusLine().getStatusCode();
                String body = resp.getEntity() != null ? EntityUtils.toString(resp.getEntity(), "UTF-8") : "";
                if (code == 200) {
                    return new ProviderStatus(PROVIDER_NAME, true, true, "UP", "PaddleOCR model ready");
                }
                return new ProviderStatus(PROVIDER_NAME, true, false, "DOWN",
                        "PaddleOCR health returned HTTP " + code + (body.isEmpty() ? "" : ": " + summarizeHealthBody(body)));
            }
        } catch (IOException ex) {
            return new ProviderStatus(PROVIDER_NAME, true, false, "UNAVAILABLE",
                    "Cannot reach PaddleOCR service: " + ex.getClass().getSimpleName());
        }
    }

    @Override
    public ProviderExtractionResult extract(DocumentExtractionRequest request) {
        String baseUrl = trimTrailingSlash(config.getPaddleOcrUrl());
        if (baseUrl.isEmpty()) {
            throw new ProviderException(PROVIDER_NAME, ErrorCode.PROVIDER_NOT_CONFIGURED, "paddleocr.url is not configured.");
        }

        int maxAttempts = 1 + Math.max(0, config.getPaddleOcrConnectRetries());
        IOException lastConnectException = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return executeExtractOnce(baseUrl, request);
            } catch (ConnectException | UnknownHostException ex) {
                lastConnectException = ex;
                log.warn("PaddleOCR connect failure requestId={} attempt={}/{}", request.getRequestId(), attempt, maxAttempts);
                if (attempt == maxAttempts) {
                    throw new ProviderException(PROVIDER_NAME, ErrorCode.PROVIDER_UNAVAILABLE,
                            "PaddleOCR service is unavailable.", ex);
                }
            } catch (ConnectTimeoutException | SocketTimeoutException ex) {
                throw new ProviderException(PROVIDER_NAME, ErrorCode.PROVIDER_TIMEOUT,
                        "PaddleOCR service timed out.", ex);
            } catch (IOException ex) {
                throw new ProviderException(PROVIDER_NAME, ErrorCode.PROVIDER_UNAVAILABLE,
                        "I/O failure communicating with PaddleOCR service.", ex);
            }
        }

        throw new ProviderException(PROVIDER_NAME, ErrorCode.PROVIDER_UNAVAILABLE,
                "PaddleOCR service is unavailable.", lastConnectException);
    }

    private ProviderExtractionResult executeExtractOnce(String baseUrl, DocumentExtractionRequest request) throws IOException {
        RequestConfig reqConfig = RequestConfig.custom()
                .setConnectTimeout(config.getPaddleOcrConnectTimeoutMs())
                .setSocketTimeout(config.getPaddleOcrReadTimeoutMs())
                .setConnectionRequestTimeout(config.getPaddleOcrConnectTimeoutMs())
                .build();

        try (CloseableHttpClient client = HttpClients.custom().setDefaultRequestConfig(reqConfig).build()) {
            HttpPost post = new HttpPost(baseUrl + "/api/v1/ocr/extract");
            if (request.getRequestId() != null) {
                post.setHeader("X-Request-Id", request.getRequestId());
            }
            String token = config.getPaddleOcrApiToken();
            if (token != null && !token.isEmpty()) {
                post.setHeader("X-API-Token", token);
            }

            ContentType contentType = parseContentType(request.getContentType());
            String filename = (request.getFilename() != null && !request.getFilename().isEmpty())
                    ? request.getFilename()
                    : "document.img";

            HttpEntity entity = MultipartEntityBuilder.create()
                    .addBinaryBody("file", request.getImageBytes(), contentType, filename)
                    .build();
            post.setEntity(entity);

            try (CloseableHttpResponse response = client.execute(post)) {
                int statusCode = response.getStatusLine().getStatusCode();
                String body = response.getEntity() != null ? EntityUtils.toString(response.getEntity(), "UTF-8") : "";
                return parseResponse(statusCode, body);
            }
        }
    }

    private ProviderExtractionResult parseResponse(int statusCode, String body) throws IOException {
        if (body == null || body.trim().isEmpty()) {
            if (statusCode == 503) {
                throw new ProviderException(PROVIDER_NAME, ErrorCode.PROVIDER_UNAVAILABLE, "PaddleOCR returned HTTP 503.");
            }
            throw new ProviderException(PROVIDER_NAME, ErrorCode.OCR_FAILED, "Empty response from PaddleOCR (HTTP " + statusCode + ").");
        }

        JsonNode root = objectMapper.readTree(body);
        boolean success = root.path("success").asBoolean(false);
        if (!success || statusCode >= 400) {
            String remoteCode = root.path("error").path("code").asText("");
            String remoteMsg = root.path("error").path("message").asText("PaddleOCR processing failed.");
            ErrorCode mappedCode = mapRemoteErrorCode(statusCode, remoteCode);
            throw new ProviderException(PROVIDER_NAME, mappedCode, remoteMsg);
        }

        ProviderExtractionResult result = new ProviderExtractionResult();
        result.setSuccess(true);
        result.setProviderName(PROVIDER_NAME);
        result.setEngineVersion(root.path("version").asText(""));
        result.setProcessingTimeMs(root.path("processingTimeMs").asLong(0L));
        result.setImageWidth(root.path("image").path("width").asInt(0));
        result.setImageHeight(root.path("image").path("height").asInt(0));

        List<OcrTextBlock> blocks = new ArrayList<OcrTextBlock>();
        for (JsonNode node : root.path("textBlocks")) {
            blocks.add(new OcrTextBlock(
                    node.path("text").asText(""),
                    node.path("confidence").asDouble(0.0),
                    parseBox(node.path("boundingBox"))
            ));
        }
        result.setTextBlocks(blocks);

        List<MrzCandidate> candidates = new ArrayList<MrzCandidate>();
        for (JsonNode node : root.path("mrzCandidates")) {
            MrzCandidate mc = new MrzCandidate(
                    node.path("text").asText(""),
                    node.path("confidence").asDouble(0.0),
                    parseBox(node.path("boundingBox"))
            );
            if (node.hasNonNull("refinedText")) {
                mc.setRefinedText(node.path("refinedText").asText());
            }
            if (node.hasNonNull("refinedConfidence")) {
                mc.setRefinedConfidence(node.path("refinedConfidence").asDouble());
            }
            if (node.path("refineMismatch").asBoolean(false)) {
                mc.setRefineMismatch(Boolean.TRUE);
            }
            candidates.add(mc);
        }
        result.setMrzCandidates(candidates);

        List<String> warnings = new ArrayList<String>();
        for (JsonNode node : root.path("warnings")) {
            warnings.add(node.asText());
        }
        result.setWarnings(warnings);
        return result;
    }

    private static ErrorCode mapRemoteErrorCode(int statusCode, String remoteCode) {
        if ("INVALID_IMAGE".equals(remoteCode)) {
            return ErrorCode.INVALID_IMAGE;
        }
        if ("IMAGE_TOO_LARGE".equals(remoteCode)) {
            return ErrorCode.IMAGE_TOO_LARGE;
        }
        if ("IMAGE_QUALITY_TOO_LOW".equals(remoteCode)) {
            return ErrorCode.IMAGE_QUALITY_TOO_LOW;
        }
        if ("DOCUMENT_NOT_RECOGNIZED".equals(remoteCode)) {
            return ErrorCode.DOCUMENT_NOT_RECOGNIZED;
        }
        if (statusCode == 503) {
            return ErrorCode.PROVIDER_UNAVAILABLE;
        }
        return ErrorCode.OCR_FAILED;
    }

    private static List<List<Double>> parseBox(JsonNode boxNode) {
        List<List<Double>> box = new ArrayList<List<Double>>();
        if (boxNode != null && boxNode.isArray()) {
            for (JsonNode pt : boxNode) {
                if (pt.isArray() && pt.size() >= 2) {
                    List<Double> coords = new ArrayList<Double>(2);
                    coords.add(pt.get(0).asDouble());
                    coords.add(pt.get(1).asDouble());
                    box.add(coords);
                }
            }
        }
        return box;
    }

    private static ContentType parseContentType(String contentType) {
        if (contentType == null || contentType.trim().isEmpty()) {
            return ContentType.APPLICATION_OCTET_STREAM;
        }
        try {
            return ContentType.create(contentType.split(";")[0].trim());
        } catch (IllegalArgumentException ex) {
            return ContentType.APPLICATION_OCTET_STREAM;
        }
    }

    private static String trimTrailingSlash(String url) {
        if (url == null) {
            return "";
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private String summarizeHealthBody(String body) {
        try {
            JsonNode node = objectMapper.readTree(body);
            return "status=" + node.path("status").asText("unknown") + ", ready=" + node.path("ready").asBoolean(false);
        } catch (IOException ex) {
            return "unparseable";
        }
    }
}
