package com.ubicompsystem.document.exception;

import com.ubicompsystem.document.model.ErrorCode;

public class ProviderException extends DocumentServiceException {
    private final String providerName;

    public ProviderException(String providerName, ErrorCode errorCode, String message) {
        super(errorCode, message);
        this.providerName = providerName;
    }

    public ProviderException(String providerName, ErrorCode errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
        this.providerName = providerName;
    }

    public String getProviderName() {
        return providerName;
    }
}
