package com.ubicompsystem.document.service;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.exception.DocumentServiceException;
import com.ubicompsystem.document.model.DocumentExtractionRequest;
import com.ubicompsystem.document.model.ErrorCode;
import com.ubicompsystem.document.model.ProviderExtractionResult;
import com.ubicompsystem.document.model.ProviderStatus;
import com.ubicompsystem.document.provider.DocumentExtractionProvider;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class ProviderRouter {

    private final ServiceConfig config;
    private final Map<String, DocumentExtractionProvider> providersByName = new LinkedHashMap<String, DocumentExtractionProvider>();

    @Autowired
    public ProviderRouter(ServiceConfig config, List<DocumentExtractionProvider> providers) {
        this.config = config;
        if (providers != null) {
            for (DocumentExtractionProvider provider : providers) {
                providersByName.put(provider.getProviderName().toUpperCase(), provider);
            }
        }
    }

    public ProviderExtractionResult routeAndExtract(DocumentExtractionRequest request) {
        String targetName = resolveTargetProviderName(request.getRequestedProvider());
        DocumentExtractionProvider provider = providersByName.get(targetName);
        if (provider == null) {
            throw new DocumentServiceException(
                    ErrorCode.PROVIDER_NOT_CONFIGURED,
                    "Requested provider '" + targetName + "' is not configured."
            );
        }
        if (!provider.supports(request.getDocumentType())) {
            throw new DocumentServiceException(
                    ErrorCode.UNSUPPORTED_DOCUMENT,
                    "Provider '" + targetName + "' does not support document type " + request.getDocumentType()
            );
        }
        return provider.extract(request);
    }

    public Map<String, ProviderStatus> checkAllProviderHealth() {
        Map<String, ProviderStatus> statuses = new LinkedHashMap<String, ProviderStatus>();
        for (Map.Entry<String, DocumentExtractionProvider> entry : providersByName.entrySet()) {
            statuses.put(entry.getKey(), entry.getValue().checkHealth());
        }
        return statuses;
    }

    public ProviderStatus checkProviderHealth(String providerName) {
        if (providerName == null || providerName.trim().isEmpty()) {
            throw new DocumentServiceException(ErrorCode.INVALID_REQUEST, "Provider name is required.");
        }
        DocumentExtractionProvider provider = providersByName.get(providerName.trim().toUpperCase());
        if (provider == null) {
            throw new DocumentServiceException(
                    ErrorCode.PROVIDER_NOT_CONFIGURED,
                    "Provider '" + providerName + "' is not configured."
            );
        }
        return provider.checkHealth();
    }

    private String resolveTargetProviderName(String requestedProvider) {
        if (requestedProvider != null && !requestedProvider.trim().isEmpty()) {
            return requestedProvider.trim().toUpperCase();
        }
        String primary = config.getPrimaryProvider();
        return (primary != null && !primary.trim().isEmpty()) ? primary.trim().toUpperCase() : "PADDLE_OCR";
    }
}
