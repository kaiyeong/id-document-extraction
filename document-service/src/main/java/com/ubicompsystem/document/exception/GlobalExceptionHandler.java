package com.ubicompsystem.document.exception;

import com.ubicompsystem.document.model.DocumentExtractionResponse;
import com.ubicompsystem.document.model.DocumentExtractionResponse.ErrorDetail;
import com.ubicompsystem.document.model.ErrorCode;
import com.ubicompsystem.document.util.RequestIdGenerator;
import javax.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

@ControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(DocumentServiceException.class)
    public ResponseEntity<DocumentExtractionResponse> handleDocumentException(
            DocumentServiceException ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        ErrorCode code = ex.getErrorCode() != null ? ex.getErrorCode() : ErrorCode.INTERNAL_ERROR;
        log.warn("Request failed requestId={} errorCode={}", requestId, code.name());
        return buildErrorResponse(requestId, code, ex.getMessage());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<DocumentExtractionResponse> handleMaxUploadSize(
            MaxUploadSizeExceededException ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        log.warn("Upload size exceeded requestId={}", requestId);
        return buildErrorResponse(requestId, ErrorCode.IMAGE_TOO_LARGE, "Uploaded file exceeds maximum allowed size.");
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<DocumentExtractionResponse> handleMissingPart(
            MissingServletRequestPartException ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        return buildErrorResponse(requestId, ErrorCode.INVALID_REQUEST, "Missing required multipart field.");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<DocumentExtractionResponse> handleGenericException(
            Exception ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        log.error("Unhandled exception requestId={} type={}", requestId, ex.getClass().getSimpleName());
        return buildErrorResponse(requestId, ErrorCode.INTERNAL_ERROR, "An internal error occurred while processing the request.");
    }

    private static String resolveRequestId(HttpServletRequest request) {
        Object attr = request != null ? request.getAttribute("requestId") : null;
        if (attr instanceof String) {
            return (String) attr;
        }
        return RequestIdGenerator.resolveOrGenerate(null);
    }

    private static ResponseEntity<DocumentExtractionResponse> buildErrorResponse(
            String requestId, ErrorCode code, String message) {
        DocumentExtractionResponse resp = new DocumentExtractionResponse();
        resp.setSuccess(false);
        resp.setRequestId(requestId);
        resp.setError(new ErrorDetail(code.name(), message));
        return new ResponseEntity<DocumentExtractionResponse>(resp, HttpStatus.valueOf(code.getHttpStatus()));
    }
}
