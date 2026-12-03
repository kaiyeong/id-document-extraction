package com.ubicompsystem.document.model;

public enum ErrorCode {
    INVALID_REQUEST(400),
    UNAUTHORIZED(401),
    INVALID_IMAGE(400),
    IMAGE_TOO_LARGE(413),
    IMAGE_QUALITY_TOO_LOW(422),
    DOCUMENT_NOT_RECOGNIZED(422),
    OCR_FAILED(502),
    PROVIDER_UNAVAILABLE(503),
    PROVIDER_TIMEOUT(504),
    MRZ_INVALID(422),
    LOW_CONFIDENCE(422),
    UNSUPPORTED_DOCUMENT(422),
    PROVIDER_NOT_CONFIGURED(501),
    INTERNAL_ERROR(500);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int getHttpStatus() {
        return httpStatus;
    }
}
