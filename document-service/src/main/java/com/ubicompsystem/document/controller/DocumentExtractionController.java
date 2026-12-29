package com.ubicompsystem.document.controller;

import com.ubicompsystem.document.exception.DocumentServiceException;
import com.ubicompsystem.document.model.DocumentExtractionResponse;
import com.ubicompsystem.document.model.ErrorCode;
import com.ubicompsystem.document.service.ApiTokenService;
import com.ubicompsystem.document.service.DocumentExtractionService;
import com.ubicompsystem.document.util.RequestIdGenerator;
import java.io.IOException;
import javax.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;

@Controller
@RequestMapping("/api/v1/documents")
public class DocumentExtractionController {

    private final DocumentExtractionService extractionService;
    private final ApiTokenService apiTokenService;

    @Autowired
    public DocumentExtractionController(
            DocumentExtractionService extractionService,
            ApiTokenService apiTokenService) {
        this.extractionService = extractionService;
        this.apiTokenService = apiTokenService;
    }

    @RequestMapping(
            value = "/extract",
            method = RequestMethod.POST,
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    @ResponseBody
    public ResponseEntity<DocumentExtractionResponse> extract(
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "documentType", required = false) String documentType,
            @RequestParam(value = "issuingCountry", required = false) String issuingCountry,
            @RequestParam(value = "provider", required = false) String provider,
            @RequestParam(value = "requestId", required = false) String requestIdParam,
            @RequestParam(value = "debug", required = false, defaultValue = "false") boolean debug,
            @RequestHeader(value = "X-Request-Id", required = false) String requestIdHeader,
            @RequestHeader(value = "X-API-Token", required = false) String apiTokenHeader,
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            HttpServletRequest servletRequest) {

        String resolvedRequestId = RequestIdGenerator.resolveOrGenerate(
                requestIdParam != null ? requestIdParam : requestIdHeader
        );
        servletRequest.setAttribute("requestId", resolvedRequestId);

        apiTokenService.validateCallerToken(apiTokenHeader, authHeader);

        if (file == null || file.isEmpty()) {
            throw new DocumentServiceException(ErrorCode.INVALID_REQUEST, "Multipart parameter 'file' is required.");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new DocumentServiceException(ErrorCode.INVALID_IMAGE, "Failed to read uploaded file bytes.", ex);
        }

        DocumentExtractionResponse response = debug
                ? extractionService.extract(
                        resolvedRequestId,
                        bytes,
                        file.getOriginalFilename(),
                        file.getContentType(),
                        documentType,
                        issuingCountry,
                        provider,
                        true)
                : extractionService.extract(
                        resolvedRequestId,
                        bytes,
                        file.getOriginalFilename(),
                        file.getContentType(),
                        documentType,
                        issuingCountry,
                        provider);
        return new ResponseEntity<DocumentExtractionResponse>(response, HttpStatus.OK);
    }
}
