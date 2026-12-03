package com.ubicompsystem.document.exception;

import com.ubicompsystem.document.model.ErrorCode;

public class DocumentServiceException extends RuntimeException {
    private final ErrorCode errorCode;

    public DocumentServiceException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public DocumentServiceException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
