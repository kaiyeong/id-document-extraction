package com.ubicompsystem.document.service;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.normalizer.DateNormalizer;
import com.ubicompsystem.document.parser.MrzParseResult;
import com.ubicompsystem.document.parser.ParsedDocumentData;
import com.ubicompsystem.document.parser.profile.ClassificationResult;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class DocumentValidationService {

    public static final String STATUS_ACCEPTED = "ACCEPTED";
    public static final String STATUS_REVIEW_REQUIRED = "REVIEW_REQUIRED";
    public static final String STATUS_REJECTED = "REJECTED";

    private final ServiceConfig config;

    public DocumentValidationService() {
        this(new ServiceConfig());
    }

    @Autowired
    public DocumentValidationService(ServiceConfig config) {
        this.config = config != null ? config : new ServiceConfig();
    }

    public Map<String, Object> validate(
            ParsedDocumentData data,
            ClassificationResult classification,
            MrzParseResult mrzResult,
            List<Map<String, Object>> discrepancies) {

        List<String> errors = new ArrayList<String>(data.getValidationErrors());
        List<String> warnings = new ArrayList<String>(data.getWarnings());
        Set<String> reasons = new LinkedHashSet<String>(data.getReasons());

        boolean hasDocumentNumber = data.getDocumentNumber() != null && !data.getDocumentNumber().trim().isEmpty();
        boolean recognizedType = classification != null
                && classification.getDocumentType() != null
                && classification.getDocumentType() != com.ubicompsystem.document.model.DocumentType.UNKNOWN;

        if (!hasDocumentNumber) {
            errors.add("Required field 'documentNumber' is missing.");
            reasons.add("MISSING_REQUIRED_FIELD");
        }
        if ((data.getFullName() == null || data.getFullName().trim().isEmpty())
                && (data.getLastName() == null || data.getLastName().trim().isEmpty())) {
            reasons.add("MISSING_REQUIRED_FIELD");
            if (recognizedType && hasDocumentNumber) {
                warnings.add("Required field 'fullName' / 'lastName' is missing; manual verification required.");
                data.setManualVerificationRequired(true);
            } else {
                errors.add("Required field 'fullName' / 'lastName' is missing.");
            }
        }

        if (data.getDateOfBirth() != null && !DateNormalizer.isValidIsoDate(data.getDateOfBirth())) {
            warnings.add("Invalid dateOfBirth format (expected yyyy-MM-dd); returned as null for manual review.");
            reasons.add("INVALID_DATE_FORMAT");
            data.setDateOfBirth(null);
            data.setManualVerificationRequired(true);
        }
        if (data.getIssueDate() != null) {
            if (!DateNormalizer.isValidIsoDate(data.getIssueDate())) {
                warnings.add("Invalid issueDate format (expected yyyy-MM-dd); returned as null.");
                data.setIssueDate(null);
            } else {
                LocalDate issue = LocalDate.parse(data.getIssueDate());
                boolean invalidIssue = issue.isAfter(LocalDate.now());
                if (!invalidIssue && data.getExpiryDate() != null && DateNormalizer.isValidIsoDate(data.getExpiryDate())) {
                    LocalDate expForCheck = LocalDate.parse(data.getExpiryDate());
                    if (!issue.isBefore(expForCheck)) {
                        invalidIssue = true;
                    }
                }
                if (invalidIssue) {
                    warnings.add("Issue date is in the future or not before expiry date; returned as null.");
                    data.setIssueDate(null);
                }
            }
        }
        if (data.getExpiryDate() != null) {
            if (!DateNormalizer.isValidIsoDate(data.getExpiryDate())) {
                warnings.add("Invalid expiryDate format (expected yyyy-MM-dd); returned as null for manual review.");
                reasons.add("INVALID_DATE_FORMAT");
                data.setExpiryDate(null);
                data.setManualVerificationRequired(true);
            } else {
                LocalDate exp = LocalDate.parse(data.getExpiryDate());
                if (exp.isBefore(LocalDate.now())) {
                    String action = config.getExpiredAction();
                    String msg = "Document appears to be expired (" + data.getExpiryDate() + ").";
                    reasons.add("EXPIRED");
                    if ("REJECT".equalsIgnoreCase(action)) {
                        errors.add(msg);
                    } else if ("WARN".equalsIgnoreCase(action)) {
                        warnings.add(msg);
                    } else {
                        // Default REVIEW
                        warnings.add(msg);
                        data.setManualVerificationRequired(true);
                    }
                }
            }
        }

        if (mrzResult != null && mrzResult.isLine1Missing()) {
            reasons.add("MRZ_LINE1_MISSING");
            data.setManualVerificationRequired(true);
        }

        if (mrzResult != null && mrzResult.isLengthMismatch()) {
            reasons.add("MRZ_LENGTH_MISMATCH");
            data.setManualVerificationRequired(true);
        }

        if (mrzResult != null && mrzResult.hasFailedCheckDigit()) {
            reasons.add("MRZ_CHECKSUM_FAILED");
            data.setManualVerificationRequired(true);
        } else if (mrzResult != null && !mrzResult.isValid()) {
            data.setManualVerificationRequired(true);
        }

        if (discrepancies != null && !discrepancies.isEmpty()) {
            reasons.add("FIELD_DISCREPANCY");
            data.setManualVerificationRequired(true);
        }

        if (classification != null) {
            if (classification.getConfidence() < config.getClassificationReviewThreshold()) {
                reasons.add("LOW_CLASSIFICATION_CONFIDENCE");
                warnings.add("Classification confidence (" + classification.getConfidence()
                        + ") is below review threshold (" + config.getClassificationReviewThreshold() + ").");
                data.setManualVerificationRequired(true);
            }
            if (classification.isManualVerificationRequired()) {
                reasons.add("HINT_CONFLICT");
                data.setManualVerificationRequired(true);
                warnings.addAll(classification.getWarnings());
            }
        }

        // Approved policy: MyKad name is printed once and cannot be cross-checked -> never ACCEPTED.
        if (classification != null && classification.getDocumentType() == com.ubicompsystem.document.model.DocumentType.MYKAD) {
            reasons.add("NAME_NOT_CONFIRMED");
            data.setManualVerificationRequired(true);
        }

        String status;
        if (!errors.isEmpty()) {
            status = STATUS_REJECTED;
        } else if (data.isManualVerificationRequired()
                || (mrzResult != null && !mrzResult.isValid())
                || (discrepancies != null && !discrepancies.isEmpty())) {
            status = STATUS_REVIEW_REQUIRED;
        } else {
            status = STATUS_ACCEPTED;
        }

        boolean valid = STATUS_ACCEPTED.equals(status);

        Map<String, Object> validation = new LinkedHashMap<String, Object>();
        validation.put("status", status);
        validation.put("valid", valid);
        validation.put("manualVerificationRequired", !valid);
        if (mrzResult != null) {
            validation.put("mrzChecksumValid", mrzResult.isValid());
        }
        validation.put("reasons", new ArrayList<String>(reasons));
        validation.put("errors", errors);
        validation.put("warnings", warnings);
        validation.put("discrepancies", discrepancies != null ? discrepancies : new ArrayList<Map<String, Object>>());

        if (classification != null) {
            Map<String, Object> clsMeta = new LinkedHashMap<String, Object>();
            clsMeta.put("profileId", classification.getMatchedProfile().getProfileId());
            clsMeta.put("documentType", classification.getDocumentType().name());
            clsMeta.put("confidence", classification.getConfidence());
            clsMeta.put("signals", classification.getSignals());
            validation.put("classification", clsMeta);
        }

        return validation;
    }
}
