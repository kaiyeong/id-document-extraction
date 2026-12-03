package com.ubicompsystem.document.provider;

import com.ubicompsystem.document.model.DocumentExtractionRequest;
import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.ProviderExtractionResult;
import com.ubicompsystem.document.model.ProviderStatus;

public interface DocumentExtractionProvider {

    ProviderExtractionResult extract(DocumentExtractionRequest request);

    String getProviderName();

    boolean supports(DocumentType documentType);

    ProviderStatus checkHealth();
}
