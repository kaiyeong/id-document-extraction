package com.ubicompsystem.document.service;

import com.ubicompsystem.document.model.DocumentExtractionRequest;
import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.MrzCandidate;
import com.ubicompsystem.document.model.NormalizedDocument;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.model.ProviderExtractionResult;
import com.ubicompsystem.document.parser.MrzParseResult;
import com.ubicompsystem.document.parser.MrzParser;
import com.ubicompsystem.document.parser.NationalIdParser;
import com.ubicompsystem.document.parser.ParsedDocumentData;
import com.ubicompsystem.document.parser.PassportParser;
import com.ubicompsystem.document.parser.UprightCoordinateNormalizer;
import com.ubicompsystem.document.parser.UprightCoordinateNormalizer.NormalizedLayout;
import com.ubicompsystem.document.parser.profile.ClassificationResult;
import com.ubicompsystem.document.parser.profile.DocumentClassifier;
import com.ubicompsystem.document.service.ProviderReconciliationService.ReconciliationOutcome;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class DocumentInterpretationService {

    private final MrzParser mrzParser;
    private final DocumentClassifier classifier;
    private final PassportParser passportParser;
    private final NationalIdParser nationalIdParser;
    private final ProviderReconciliationService reconciliationService;
    private final ConfidenceEvaluationService confidenceEvaluationService;
    private final DocumentValidationService validationService;

    @Autowired
    public DocumentInterpretationService(
            MrzParser mrzParser,
            DocumentClassifier classifier,
            PassportParser passportParser,
            NationalIdParser nationalIdParser,
            ProviderReconciliationService reconciliationService,
            ConfidenceEvaluationService confidenceEvaluationService,
            DocumentValidationService validationService) {
        this.mrzParser = mrzParser;
        this.classifier = classifier;
        this.passportParser = passportParser;
        this.nationalIdParser = nationalIdParser;
        this.reconciliationService = reconciliationService;
        this.confidenceEvaluationService = confidenceEvaluationService;
        this.validationService = validationService;
    }

    public NormalizedDocument interpret(
            DocumentExtractionRequest request,
            ProviderExtractionResult providerResult) {
        return interpret(request, providerResult, false);
    }

    public NormalizedDocument interpret(
            DocumentExtractionRequest request,
            ProviderExtractionResult providerResult,
            boolean includeDebug) {

        // Normalize boxes once into an upright coordinate frame sorted in reading order.
        // Original providerResult blocks/candidates are untouched for debug output.
        NormalizedLayout layout = UprightCoordinateNormalizer.normalize(
                providerResult.getTextBlocks(),
                providerResult.getMrzCandidates());

        MrzParseResult mrzResult = mrzParser.parse(layout.getMrzCandidates());
        ClassificationResult classification = classifier.classify(
                request,
                layout.getTextBlocks(),
                layout.getMrzCandidates(),
                mrzResult
        );

        ParsedDocumentData merged;
        List<Map<String, Object>> discrepancies = null;
        if (classification.getDocumentType() == DocumentType.PASSPORT
                || classification.getDocumentType() == DocumentType.TRAVEL_DOCUMENT) {
            List<OcrTextBlock> nonMrzBlocks = filterNonMrzBlocks(layout.getTextBlocks(), layout.getMrzCandidates());
            ParsedDocumentData visual = passportParser.parseVisualZone(layout.getTextBlocks());
            ReconciliationOutcome outcome = reconciliationService.reconcile(visual, mrzResult, nonMrzBlocks);
            merged = outcome.getMergedData();
            discrepancies = outcome.getDiscrepancies();
        } else {
            merged = nationalIdParser.parse(classification.getMatchedProfile(), layout.getTextBlocks());
            discrepancies = merged.getDiscrepancies();
        }

        if (merged.getIssuingCountry() == null && classification.getIssuingCountry() != null) {
            merged.setIssuingCountry(classification.getIssuingCountry());
        }

        Map<String, Object> confidenceMap = confidenceEvaluationService.evaluate(merged);
        Map<String, Object> validationMap = validationService.validate(
                merged, classification, mrzResult, discrepancies);

        NormalizedDocument doc = new NormalizedDocument();
        doc.setDocumentType(merged.getDocumentType());
        doc.setDocumentNumber(merged.getDocumentNumber());
        doc.setFirstName(merged.getFirstName());
        doc.setMiddleName(merged.getMiddleName());
        doc.setLastName(merged.getLastName());
        doc.setFullName(merged.getFullName());
        doc.setNationality(merged.getNationality());
        doc.setDateOfBirth(merged.getDateOfBirth());
        doc.setGender(merged.getGender());
        doc.setIssueDate(merged.getIssueDate());
        doc.setExpiryDate(merged.getExpiryDate());
        doc.setAddress(merged.getAddress());
        doc.setIssuingCountry(merged.getIssuingCountry());
        doc.setProvider(providerResult.getProviderName());
        doc.setConfidence(confidenceMap);
        doc.setValidation(validationMap);

        if (mrzResult != null) {
            Map<String, Object> mrzMap = new LinkedHashMap<String, Object>();
            mrzMap.put("format", mrzResult.getFormat());
            mrzMap.put("valid", mrzResult.isValid());
            mrzMap.put("fillersNormalized", mrzResult.isFillersNormalized());
            mrzMap.put("checkDigits", mrzResult.getCheckDigits());
            if (includeDebug) {
                mrzMap.put("rawLines", mrzResult.getRawLines());
                if (!mrzResult.getOcrCorrections().isEmpty()) {
                    mrzMap.put("ocrCorrections", mrzResult.getOcrCorrections());
                }
            }
            doc.setMrz(mrzMap);
        }

        @SuppressWarnings("unchecked")
        List<String> allWarnings = (List<String>) validationMap.get("warnings");
        if (allWarnings != null) {
            for (String w : allWarnings) {
                if (!providerResult.getWarnings().contains(w)) {
                    providerResult.getWarnings().add(w);
                }
            }
        }

        return doc;
    }

    private static List<OcrTextBlock> filterNonMrzBlocks(
            List<OcrTextBlock> blocks, List<MrzCandidate> candidates) {
        java.util.Set<String> mrzTexts = new java.util.HashSet<String>();
        if (candidates != null) {
            for (MrzCandidate c : candidates) {
                if (c.getText() != null) {
                    mrzTexts.add(c.getText().trim().toUpperCase());
                }
            }
        }
        java.util.Set<OcrTextBlock> excludedAlias = PassportParser.findExcludedAliasBlocks(blocks);
        List<OcrTextBlock> out = new java.util.ArrayList<OcrTextBlock>();
        if (blocks != null) {
            for (OcrTextBlock b : blocks) {
                String t = b.getText() != null ? b.getText().trim().toUpperCase() : "";
                if (!t.isEmpty() && !mrzTexts.contains(t) && !t.contains("<<") && !excludedAlias.contains(b)) {
                    out.add(b);
                }
            }
        }
        return out;
    }
}
