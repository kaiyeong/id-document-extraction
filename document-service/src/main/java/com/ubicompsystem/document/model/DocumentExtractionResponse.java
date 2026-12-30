package com.ubicompsystem.document.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class DocumentExtractionResponse {
    private boolean success;
    private String requestId;
    private String provider;
    private long processingTimeMs;
    private NormalizedDocument document;
    private List<OcrTextBlock> rawTextBlocks;
    private List<MrzCandidate> mrzCandidates;
    private List<String> warnings;
    private String guestAction;
    private List<String> fieldsToCheck;
    private ErrorDetail error;

    public static class ErrorDetail {
        private String code;
        private String message;

        public ErrorDetail() {
        }

        public ErrorDetail(String code, String message) {
            this.code = code;
            this.message = message;
        }

        public String getCode() {
            return code;
        }

        public void setCode(String code) {
            this.code = code;
        }

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public long getProcessingTimeMs() {
        return processingTimeMs;
    }

    public void setProcessingTimeMs(long processingTimeMs) {
        this.processingTimeMs = processingTimeMs;
    }

    public NormalizedDocument getDocument() {
        return document;
    }

    public void setDocument(NormalizedDocument document) {
        this.document = document;
    }

    public List<OcrTextBlock> getRawTextBlocks() {
        return rawTextBlocks;
    }

    public void setRawTextBlocks(List<OcrTextBlock> rawTextBlocks) {
        this.rawTextBlocks = rawTextBlocks;
    }

    public List<MrzCandidate> getMrzCandidates() {
        return mrzCandidates;
    }

    public void setMrzCandidates(List<MrzCandidate> mrzCandidates) {
        this.mrzCandidates = mrzCandidates;
    }

    public List<String> getWarnings() {
        return warnings;
    }

    public void setWarnings(List<String> warnings) {
        this.warnings = warnings;
    }

    public ErrorDetail getError() {
        return error;
    }

    public void setError(ErrorDetail error) {
        this.error = error;
    }

    public String getGuestAction() {
        return guestAction;
    }

    public void setGuestAction(String guestAction) {
        this.guestAction = guestAction;
    }

    public List<String> getFieldsToCheck() {
        return fieldsToCheck;
    }

    public void setFieldsToCheck(List<String> fieldsToCheck) {
        this.fieldsToCheck = fieldsToCheck;
    }
}
