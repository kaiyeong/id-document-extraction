package com.ubicompsystem.document.parser.profile;

import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.MrzCandidate;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.parser.MrzParseResult;
import java.util.List;

/**
 * Extensible document profile contract. Each country/document profile contributes
 * its own classification score and, for national IDs, extraction/validation rules.
 */
public interface DocumentProfile {

    String getProfileId();

    DocumentType getDocumentType();

    String getIssuingCountry();

    boolean isSupported();

    ProfileMatchScore score(
            List<OcrTextBlock> textBlocks,
            List<MrzCandidate> mrzCandidates,
            MrzParseResult mrzResult);
}
