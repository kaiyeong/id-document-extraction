package com.ubicompsystem.document.parser.profile;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.exception.DocumentServiceException;
import com.ubicompsystem.document.model.DocumentExtractionRequest;
import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.ErrorCode;
import com.ubicompsystem.document.model.MrzCandidate;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.normalizer.NationalityNormalizer;
import com.ubicompsystem.document.parser.MrzParseResult;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class DocumentClassifier {

    private static final Logger log = LoggerFactory.getLogger(DocumentClassifier.class);

    private final ServiceConfig config;
    private final List<DocumentProfile> profiles;

    @Autowired
    public DocumentClassifier(ServiceConfig config, List<DocumentProfile> profiles) {
        this.config = config;
        this.profiles = profiles;
    }

    public ClassificationResult classify(
            DocumentExtractionRequest request,
            List<OcrTextBlock> textBlocks,
            List<MrzCandidate> mrzCandidates,
            MrzParseResult mrzResult) {

        DocumentProfile bestProfile = null;
        ProfileMatchScore bestScore = null;
        ProfileMatchScore secondScore = null;

        for (DocumentProfile profile : profiles) {
            ProfileMatchScore candidate = profile.score(textBlocks, mrzCandidates, mrzResult);
            if (bestScore == null || candidate.getScore() > bestScore.getScore()) {
                secondScore = bestScore;
                bestScore = candidate;
                bestProfile = profile;
            } else if (secondScore == null || candidate.getScore() > secondScore.getScore()) {
                secondScore = candidate;
            }
        }

        double minThreshold = config.getClassificationMinScore();
        if (bestScore == null || bestScore.getScore() < minThreshold) {
            String unsupportedHeader = detectUnsupportedIdCardHeader(textBlocks);
            if (unsupportedHeader != null) {
                log.warn("Recognized unsupported identity card header requestId={} hint={}",
                        request.getRequestId(), unsupportedHeader);
                throw new DocumentServiceException(
                        ErrorCode.UNSUPPORTED_DOCUMENT,
                        "Recognized identity card (" + unsupportedHeader + ") is not yet supported."
                );
            }
            log.warn("Document classification below threshold requestId={} topScore={} threshold={}",
                    request.getRequestId(), bestScore != null ? bestScore.getScore() : 0.0, minThreshold);
            throw new DocumentServiceException(
                    ErrorCode.DOCUMENT_NOT_RECOGNIZED,
                    "Document could not be recognized with sufficient confidence."
            );
        }

        // Check for ambiguous tie between two different document types
        if (secondScore != null
                && secondScore.getScore() >= minThreshold
                && Math.abs(bestScore.getScore() - secondScore.getScore()) < 0.05
                && bestScore.getDocumentType() != secondScore.getDocumentType()) {
            throw new DocumentServiceException(
                    ErrorCode.DOCUMENT_NOT_RECOGNIZED,
                    "Document classification is ambiguous between "
                            + bestScore.getDocumentType() + " and " + secondScore.getDocumentType() + "."
            );
        }

        if (!bestScore.isSupported()) {
            log.warn("Recognized unsupported document requestId={} profile={} signals={}",
                    request.getRequestId(), bestScore.getProfileId(), bestScore.getSignals());
            throw new DocumentServiceException(
                    ErrorCode.UNSUPPORTED_DOCUMENT,
                    "Document type " + bestScore.getDocumentType() + " (" + bestScore.getProfileId()
                            + ") is recognized but not yet supported."
            );
        }

        ClassificationResult result = new ClassificationResult();
        result.setMatchedProfile(bestProfile);
        result.setDocumentType(bestScore.getDocumentType());
        result.setIssuingCountry(bestScore.getIssuingCountry());
        result.setConfidence(bestScore.getScore());
        result.setSignals(bestScore.getSignals());

        // Check caller hints for conflicts (keep detection, warn, flag manual verification)
        if (request.getDocumentType() != null && request.getDocumentType() != DocumentType.UNKNOWN
                && request.getDocumentType() != bestScore.getDocumentType()) {
            result.getWarnings().add(
                    "Caller documentType hint '" + request.getDocumentType()
                            + "' conflicts with detected type '" + bestScore.getDocumentType() + "'."
            );
            result.setManualVerificationRequired(true);
        }
        String hintCountry = NationalityNormalizer.normalizeToIso3(request.getIssuingCountry());
        if (hintCountry != null && bestScore.getIssuingCountry() != null
                && !hintCountry.equals(bestScore.getIssuingCountry())) {
            result.getWarnings().add(
                    "Caller issuingCountry hint '" + hintCountry
                            + "' conflicts with detected issuingCountry '" + bestScore.getIssuingCountry() + "'."
            );
            result.setManualVerificationRequired(true);
        }

        log.info("Classified document requestId={} type={} country={} score={} signals={}",
                request.getRequestId(), result.getDocumentType(), result.getIssuingCountry(),
                result.getConfidence(), result.getSignals());
        return result;
    }

    /**
     * Detects a clear identity-card header when no supported profile reached the minimum threshold,
     * so recognizable unsupported cards return UNSUPPORTED_DOCUMENT instead of DOCUMENT_NOT_RECOGNIZED.
     * Random text, shopping lists, and blank images return null.
     */
    static String detectUnsupportedIdCardHeader(List<OcrTextBlock> textBlocks) {
        if (textBlocks == null || textBlocks.isEmpty()) {
            return null;
        }
        boolean hasIdentityCardHeader = false;
        boolean hasIdentificationCardHeader = false;
        boolean hasNationalIdHeader = false;
        boolean hasRepublicHeader = false;
        boolean hasCardOrCitizenTerm = false;

        for (OcrTextBlock block : textBlocks) {
            if (block == null || block.getText() == null) {
                continue;
            }
            String compact = block.getText().toUpperCase(java.util.Locale.ENGLISH).replaceAll("[^A-Z]", "");
            if (compact.isEmpty()) {
                continue;
            }
            if (compact.contains("IDENTITYCARD") || fuzzyContains(compact, "IDENTITYCARD", 2)) {
                hasIdentityCardHeader = true;
            }
            if (compact.contains("IDENTIFICATIONCARD") || fuzzyContains(compact, "IDENTIFICATIONCARD", 2)) {
                hasIdentificationCardHeader = true;
            }
            if (compact.contains("NATIONALID") || compact.contains("NATIONALIDENTITY")
                    || compact.contains("CITIZENSHIPCARD") || compact.contains("RESIDENCECARD")) {
                hasNationalIdHeader = true;
            }
            if (compact.contains("REPUBLICOF") || compact.contains("REPUBLIKA")
                    || compact.contains("REPUBLIQUE") || compact.contains("REPUBLICA")) {
                hasRepublicHeader = true;
            }
            if (compact.contains("CARD") || compact.contains("IDENTITY")
                    || compact.contains("IDENTIFICATION") || compact.contains("CITIZEN")
                    || compact.contains("RESIDENT")) {
                hasCardOrCitizenTerm = true;
            }
        }

        if (hasIdentificationCardHeader) {
            return "IDENTIFICATION_CARD";
        }
        if (hasIdentityCardHeader) {
            return "IDENTITY_CARD";
        }
        if (hasNationalIdHeader) {
            return "NATIONAL_ID";
        }
        if (hasRepublicHeader && hasCardOrCitizenTerm) {
            return "REPUBLIC_IDENTITY_CARD";
        }
        return null;
    }

    private static boolean fuzzyContains(String compact, String target, int maxDist) {
        int tLen = target.length();
        if (compact.length() < tLen - maxDist || compact.length() > tLen + maxDist) {
            return false;
        }
        return levenshtein(compact, target) <= maxDist;
    }

    private static int levenshtein(String a, String b) {
        int m = a.length();
        int n = b.length();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            for (int j = 1; j <= n; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[n];
    }
}
