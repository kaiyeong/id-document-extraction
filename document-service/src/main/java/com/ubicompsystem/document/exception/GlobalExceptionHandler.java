package com.ubicompsystem.document.exception;

import com.ubicompsystem.document.model.DocumentExtractionResponse;
import com.ubicompsystem.document.model.DocumentExtractionResponse.ErrorDetail;
import com.ubicompsystem.document.model.ErrorCode;
import com.ubicompsystem.document.service.GuestActionResolver;
import com.ubicompsystem.document.util.RequestIdGenerator;
import javax.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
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
        return buildErrorResponse(requestId, code, HttpStatus.valueOf(code.getHttpStatus()), ex.getMessage());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<DocumentExtractionResponse> handleMaxUploadSize(
            MaxUploadSizeExceededException ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        log.warn("Upload size exceeded requestId={} type={}", requestId, ex.getClass().getSimpleName());
        return buildErrorResponse(
                requestId,
                ErrorCode.IMAGE_TOO_LARGE,
                HttpStatus.valueOf(ErrorCode.IMAGE_TOO_LARGE.getHttpStatus()),
                "Uploaded file exceeds maximum allowed size.");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<DocumentExtractionResponse> handleUnsupportedMediaType(
            HttpMediaTypeNotSupportedException ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        log.warn("Client error requestId={} type={}", requestId, ex.getClass().getSimpleName());
        return buildErrorResponse(
                requestId,
                ErrorCode.INVALID_REQUEST,
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                "Request must be multipart/form-data with a \"file\" part.");
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<DocumentExtractionResponse> handleMissingPart(
            MissingServletRequestPartException ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        log.warn("Client error requestId={} type={}", requestId, ex.getClass().getSimpleName());
        return buildErrorResponse(
                requestId,
                ErrorCode.INVALID_REQUEST,
                HttpStatus.BAD_REQUEST,
                "Missing required multipart \"file\" part.");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<DocumentExtractionResponse> handleMissingParameter(
            MissingServletRequestParameterException ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        log.warn("Client error requestId={} type={}", requestId, ex.getClass().getSimpleName());
        return buildErrorResponse(
                requestId,
                ErrorCode.INVALID_REQUEST,
                HttpStatus.BAD_REQUEST,
                "Missing required request parameter.");
    }

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<DocumentExtractionResponse> handleMultipartException(
            MultipartException ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        log.warn("Client error requestId={} type={}", requestId, ex.getClass().getSimpleName());
        return buildErrorResponse(
                requestId,
                ErrorCode.INVALID_REQUEST,
                HttpStatus.BAD_REQUEST,
                "Request must be valid multipart/form-data with a \"file\" part.");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<DocumentExtractionResponse> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        log.warn("Client error requestId={} type={}", requestId, ex.getClass().getSimpleName());
        return buildErrorResponse(
                requestId,
                ErrorCode.INVALID_REQUEST,
                HttpStatus.METHOD_NOT_ALLOWED,
                "HTTP method is not supported for this endpoint.");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<DocumentExtractionResponse> handleMessageNotReadable(
            HttpMessageNotReadableException ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        log.warn("Client error requestId={} type={}", requestId, ex.getClass().getSimpleName());
        return buildErrorResponse(
                requestId,
                ErrorCode.INVALID_REQUEST,
                HttpStatus.BAD_REQUEST,
                "Malformed or unreadable request body.");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<DocumentExtractionResponse> handleGenericException(
            Exception ex, HttpServletRequest request) {
        String requestId = resolveRequestId(request);
        log.error("Unhandled exception requestId={} type={}", requestId, ex.getClass().getSimpleName());
        return buildErrorResponse(
                requestId,
                ErrorCode.INTERNAL_ERROR,
                HttpStatus.INTERNAL_SERVER_ERROR,
                "An internal error occurred while processing the request.");
    }

    private static String resolveRequestId(HttpServletRequest request) {
        Object attr = request != null ? request.getAttribute("requestId") : null;
        if (attr instanceof String) {
            return (String) attr;
        }
        return RequestIdGenerator.resolveOrGenerate(null);
    }

    private static ResponseEntity<DocumentExtractionResponse> buildErrorResponse(
            String requestId, ErrorCode code, HttpStatus status, String message) {
        DocumentExtractionResponse resp = new DocumentExtractionResponse();
        resp.setSuccess(false);
        resp.setRequestId(requestId);
        resp.setGuestAction(GuestActionResolver.resolveForError(code));
        resp.setError(new ErrorDetail(code.name(), message));
        return new ResponseEntity<DocumentExtractionResponse>(resp, status);
    }
}
