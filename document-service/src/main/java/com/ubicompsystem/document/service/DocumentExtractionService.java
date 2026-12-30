package com.ubicompsystem.document.service;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.model.DocumentExtractionRequest;
import com.ubicompsystem.document.model.DocumentExtractionResponse;
import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.NormalizedDocument;
import com.ubicompsystem.document.model.ProviderExtractionResult;
import com.ubicompsystem.document.service.ImageValidationService.ValidatedImageDimensions;
import java.io.File;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class DocumentExtractionService {

    private static final Logger log = LoggerFactory.getLogger(DocumentExtractionService.class);

    private final ImageValidationService imageValidationService;
    private final ProviderRouter providerRouter;
    private final TempFileService tempFileService;
    private final DocumentInterpretationService interpretationService;
    private final ServiceConfig config;

    @Autowired
    public DocumentExtractionService(
            ImageValidationService imageValidationService,
            ProviderRouter providerRouter,
            TempFileService tempFileService,
            DocumentInterpretationService interpretationService,
            ServiceConfig config) {
        this.imageValidationService = imageValidationService;
        this.providerRouter = providerRouter;
        this.tempFileService = tempFileService;
        this.interpretationService = interpretationService;
        this.config = config;
    }

    public DocumentExtractionResponse extract(
            String requestId,
            byte[] imageBytes,
            String filename,
            String contentType,
            String documentType,
            String issuingCountry,
            String requestedProvider) {
        return extract(requestId, imageBytes, filename, contentType, documentType, issuingCountry, requestedProvider, false);
    }

    public DocumentExtractionResponse extract(
            String requestId,
            byte[] imageBytes,
            String filename,
            String contentType,
            String documentType,
            String issuingCountry,
            String requestedProvider,
            boolean debugRequested) {

        long startMs = System.currentTimeMillis();
        File tempFile = null;
        try {
            ValidatedImageDimensions dims = imageValidationService.validate(imageBytes, contentType);

            DocumentExtractionRequest req = new DocumentExtractionRequest();
            req.setRequestId(requestId);
            req.setImageBytes(imageBytes);
            req.setFilename(filename);
            req.setContentType(contentType);
            req.setDocumentType(DocumentType.fromString(documentType));
            req.setIssuingCountry(issuingCountry);
            req.setRequestedProvider(requestedProvider);
            req.setImageWidth(dims.getWidth());
            req.setImageHeight(dims.getHeight());

            ProviderExtractionResult providerResult = providerRouter.routeAndExtract(req);
            boolean includeDebug = debugRequested || config.isIncludeDebug();
            NormalizedDocument normalized = providerResult.getNormalizedDocument();
            if (normalized == null) {
                normalized = interpretationService.interpret(req, providerResult, includeDebug);
                providerResult.setNormalizedDocument(normalized);
            }
            long totalMs = System.currentTimeMillis() - startMs;

            log.info("Extraction completed requestId={} provider={} blocks={} mrzCandidates={} durationMs={}",
                    requestId,
                    providerResult.getProviderName(),
                    providerResult.getTextBlocks().size(),
                    providerResult.getMrzCandidates().size(),
                    totalMs);

            DocumentExtractionResponse response = new DocumentExtractionResponse();
            response.setSuccess(true);
            response.setRequestId(requestId);
            response.setProvider(providerResult.getProviderName());
            response.setProcessingTimeMs(totalMs);
            response.setDocument(providerResult.getNormalizedDocument());
            GuestActionResolver.Result guestAction = GuestActionResolver.resolve(providerResult.getNormalizedDocument());
            response.setGuestAction(guestAction.getGuestAction());
            if (!guestAction.getFieldsToCheck().isEmpty()) {
                response.setFieldsToCheck(guestAction.getFieldsToCheck());
            }
            if (includeDebug) {
                response.setRawTextBlocks(providerResult.getTextBlocks());
                response.setMrzCandidates(providerResult.getMrzCandidates());
            }
            response.setWarnings(providerResult.getWarnings());
            return response;
        } finally {
            tempFileService.deleteQuietly(tempFile);
        }
    }
}
