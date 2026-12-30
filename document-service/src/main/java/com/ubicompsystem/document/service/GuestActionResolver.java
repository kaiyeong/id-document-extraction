package com.ubicompsystem.document.service;

import com.ubicompsystem.document.model.ErrorCode;
import com.ubicompsystem.document.model.NormalizedDocument;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Single authoritative mapping from extraction results and errors to {@code guestAction}
 * and {@code fieldsToCheck} for QikRes self-service guidance.
 *
 * Purely additive: never changes status, valid, reasons, HTTP codes, or extracted fields.
 */
public final class GuestActionResolver {

    public static final String ACTION_CONFIRM = "CONFIRM";
    public static final String ACTION_CHECK_AND_CORRECT = "CHECK_AND_CORRECT";
    public static final String ACTION_RETAKE = "RETAKE";
    public static final String ACTION_USE_OTHER_DOCUMENT = "USE_OTHER_DOCUMENT";
    public static final String ACTION_TRY_LATER = "TRY_LATER";

    private static final Set<String> NAME_FIELDS = new HashSet<String>(
            Arrays.asList("lastName", "firstName", "middleName", "fullName")
    );

    private static final Set<String> RETAKE_REASONS = new HashSet<String>(Arrays.asList(
            "LOW_CONFIDENCE_CRITICAL_FIELD",
            "LOW_CLASSIFICATION_CONFIDENCE",
            "MISSING_REQUIRED_FIELD",
            "INVALID_DATE_FORMAT",
            "IC_DATE_INVALID",
            "MRZ_LINE1_MISSING",
            "MRZ_LENGTH_MISMATCH",
            "MRZ_CHECKSUM_FAILED",
            "GENDER_PARITY_CONFLICT",
            "NRIC_CHECK_LETTER_FAILED",
            "NRIC_OCR_AMBIGUOUS_DIGIT"
    ));

    private static final Pattern UNCHECKED_CORRECTION_WARNING_PATTERN = Pattern.compile(
            "MRZ OCR character correction applied to unchecked field '([a-zA-Z]+)'"
    );

    private static final Set<ErrorCode> TRY_LATER_ERRORS = new HashSet<ErrorCode>(Arrays.asList(
            ErrorCode.PROVIDER_UNAVAILABLE,
            ErrorCode.PROVIDER_TIMEOUT,
            ErrorCode.OCR_FAILED,
            ErrorCode.INTERNAL_ERROR
    ));

    private static final Set<ErrorCode> RETAKE_ERRORS = new HashSet<ErrorCode>(Arrays.asList(
            ErrorCode.DOCUMENT_NOT_RECOGNIZED,
            ErrorCode.IMAGE_QUALITY_TOO_LOW,
            ErrorCode.INVALID_IMAGE,
            ErrorCode.IMAGE_TOO_LARGE
    ));

    private GuestActionResolver() {
    }

    public static class Result {
        private final String guestAction;
        private final List<String> fieldsToCheck;

        public Result(String guestAction, List<String> fieldsToCheck) {
            this.guestAction = guestAction;
            this.fieldsToCheck = fieldsToCheck;
        }

        public String getGuestAction() {
            return guestAction;
        }

        public List<String> getFieldsToCheck() {
            return fieldsToCheck;
        }
    }

    /**
     * Maps an ErrorCode to a guestAction. Returns {@code null} for developer/auth errors
     * (401 UNAUTHORIZED, INVALID_REQUEST, PROVIDER_NOT_CONFIGURED).
     */
    public static String resolveForError(ErrorCode code) {
        if (code == null) {
            return ACTION_TRY_LATER;
        }
        if (TRY_LATER_ERRORS.contains(code)) {
            return ACTION_TRY_LATER;
        }
        if (code == ErrorCode.UNSUPPORTED_DOCUMENT) {
            return ACTION_USE_OTHER_DOCUMENT;
        }
        if (RETAKE_ERRORS.contains(code)) {
            return ACTION_RETAKE;
        }
        // UNAUTHORIZED, INVALID_REQUEST, PROVIDER_NOT_CONFIGURED -> omitted (developer errors)
        return null;
    }

    @SuppressWarnings("unchecked")
    public static Result resolve(NormalizedDocument doc) {
        if (doc == null || doc.getValidation() == null) {
            return new Result(ACTION_CHECK_AND_CORRECT, Collections.<String>emptyList());
        }
        Map<String, Object> validation = doc.getValidation();
        String status = asString(validation.get("status"));
        List<String> reasons = asStringList(validation.get("reasons"));
        List<Map<String, Object>> discrepancies = validation.get("discrepancies") instanceof List
                ? (List<Map<String, Object>>) validation.get("discrepancies")
                : Collections.<Map<String, Object>>emptyList();

        List<String> fieldsToCheck = collectFieldsToCheck(doc, reasons, discrepancies);
        String action = computeAction(doc, status, reasons, discrepancies);
        if (ACTION_CHECK_AND_CORRECT.equals(action) && fieldsToCheck.isEmpty()) {
            addPresentNameFields(doc, fieldsToCheck);
            if (fieldsToCheck.isEmpty()) {
                fieldsToCheck.add("fullName");
            }
        }
        return new Result(action, fieldsToCheck);
    }

    private static String computeAction(
            NormalizedDocument doc,
            String status,
            List<String> reasons,
            List<Map<String, Object>> discrepancies) {

        // Rule 2: EXPIRED -> USE_OTHER_DOCUMENT
        if (reasons.contains("EXPIRED")) {
            return ACTION_USE_OTHER_DOCUMENT;
        }

        // Rule 3: status REJECTED -> RETAKE
        if ("REJECTED".equals(status)) {
            return ACTION_RETAKE;
        }

        // Check whether discrepancies are strictly name-only with a printed name read
        boolean hasDiscrepancy = reasons.contains("FIELD_DISCREPANCY") || !discrepancies.isEmpty();
        boolean nameOnlyDiscrepancy = false;
        if (hasDiscrepancy) {
            boolean hasPrintedName = notBlank(doc.getFullName())
                    || notBlank(doc.getLastName())
                    || notBlank(doc.getFirstName());
            boolean onlyNameFields = !discrepancies.isEmpty();
            for (Map<String, Object> disc : discrepancies) {
                String field = asString(disc.get("field"));
                if (field == null || !NAME_FIELDS.contains(field)) {
                    onlyNameFields = false;
                    break;
                }
            }
            if (!onlyNameFields || !hasPrintedName) {
                return ACTION_RETAKE;
            }
            nameOnlyDiscrepancy = true;
        }

        // Rule 4: RETAKE reasons (a name-only discrepancy's own confidence penalty on name fields
        // must not escalate CHECK_AND_CORRECT to RETAKE).
        for (String r : reasons) {
            if ("LOW_CONFIDENCE_CRITICAL_FIELD".equals(r)
                    && nameOnlyDiscrepancy
                    && allLowConfidenceCriticalFieldsAreNames(doc)) {
                continue;
            }
            if (RETAKE_REASONS.contains(r)) {
                return ACTION_RETAKE;
            }
        }

        // Rule 5: status ACCEPTED -> CONFIRM
        if ("ACCEPTED".equals(status)) {
            return ACTION_CONFIRM;
        }

        // Rule 6: everything else -> CHECK_AND_CORRECT
        return ACTION_CHECK_AND_CORRECT;
    }

    @SuppressWarnings("unchecked")
    private static boolean allLowConfidenceCriticalFieldsAreNames(NormalizedDocument doc) {
        if (doc.getConfidence() == null || !(doc.getConfidence().get("fields") instanceof Map)) {
            return false;
        }
        Map<String, Object> fMap = (Map<String, Object>) doc.getConfidence().get("fields");
        boolean foundAny = false;
        for (Map.Entry<String, Object> entry : fMap.entrySet()) {
            if (entry.getValue() instanceof Map) {
                Map<String, Object> meta = (Map<String, Object>) entry.getValue();
                boolean critical = Boolean.TRUE.equals(meta.get("critical"));
                boolean meets = Boolean.TRUE.equals(meta.get("meetsThreshold"));
                if (critical && !meets) {
                    foundAny = true;
                    if (!NAME_FIELDS.contains(entry.getKey())) {
                        return false;
                    }
                }
            }
        }
        return foundAny;
    }

    @SuppressWarnings("unchecked")
    private static List<String> collectFieldsToCheck(
            NormalizedDocument doc,
            List<String> reasons,
            List<Map<String, Object>> discrepancies) {
        Set<String> fields = new LinkedHashSet<String>();

        for (Map<String, Object> disc : discrepancies) {
            String field = asString(disc.get("field"));
            if (notBlank(field)) {
                fields.add(field);
            }
        }

        if (reasons.contains("NAME_NOT_CONFIRMED")
                || reasons.contains("MRZ_NAME_SEPARATOR_MISSING")
                || reasons.contains("MYKAD_NAME_ADDRESS_AMBIGUOUS")
                || reasons.contains("MRZ_REFINE_MISMATCH")
                || reasons.contains("NAME_FIELD_OVERLAP")) {
            if (notBlank(doc.getLastName())) {
                fields.add("lastName");
            }
            if (notBlank(doc.getFirstName())) {
                fields.add("firstName");
            }
            if (notBlank(doc.getFullName()) || (!notBlank(doc.getLastName()) && !notBlank(doc.getFirstName()))) {
                fields.add("fullName");
            }
        }

        if (reasons.contains("NATIONALITY_NOT_DETERMINED") || !notBlank(doc.getNationality())) {
            fields.add("nationality");
        }
        if (reasons.contains("GENDER_PARITY_CONFLICT")) {
            fields.add("gender");
        }
        if (reasons.contains("NRIC_CHECK_LETTER_FAILED") || reasons.contains("NRIC_OCR_AMBIGUOUS_DIGIT")) {
            fields.add("documentNumber");
        }
        if (reasons.contains("INVALID_DATE_FORMAT")) {
            if (!notBlank(doc.getDateOfBirth())) {
                fields.add("dateOfBirth");
            }
            if (!notBlank(doc.getExpiryDate())) {
                fields.add("expiryDate");
            }
        }
        if (reasons.contains("LOW_CONFIDENCE_CRITICAL_FIELD") && doc.getConfidence() != null) {
            Object fieldsObj = doc.getConfidence().get("fields");
            if (fieldsObj instanceof Map) {
                Map<String, Object> fMap = (Map<String, Object>) fieldsObj;
                for (Map.Entry<String, Object> entry : fMap.entrySet()) {
                    if (entry.getValue() instanceof Map) {
                        Map<String, Object> meta = (Map<String, Object>) entry.getValue();
                        boolean critical = Boolean.TRUE.equals(meta.get("critical"));
                        boolean meets = Boolean.TRUE.equals(meta.get("meetsThreshold"));
                        if (critical && !meets) {
                            fields.add(entry.getKey());
                        }
                    }
                }
            }
        }
        if (reasons.contains("EXPIRED")) {
            fields.add("expiryDate");
        }
        if (reasons.contains("MRZ_LINE1_MISSING")) {
            fields.add("fullName");
        }

        // MRZ_OCR_CORRECTED_UNCHECKED: list corrected fields (from mrz.ocrCorrections or warning text),
        // falling back to name fields that have a value if the field name is not known.
        if (reasons.contains("MRZ_OCR_CORRECTED_UNCHECKED")) {
            Set<String> corrected = extractCorrectedFields(doc);
            if (!corrected.isEmpty()) {
                fields.addAll(corrected);
            } else {
                addPresentNameFields(doc, fields);
            }
        }

        // Always include every required field that is null.
        if (!notBlank(doc.getDocumentNumber())) {
            fields.add("documentNumber");
        }
        if (!notBlank(doc.getLastName()) && !notBlank(doc.getFullName())) {
            fields.add("fullName");
        }
        return new ArrayList<String>(fields);
    }

    @SuppressWarnings("unchecked")
    private static Set<String> extractCorrectedFields(NormalizedDocument doc) {
        Set<String> out = new LinkedHashSet<String>();
        if (doc.getMrz() != null && doc.getMrz().get("ocrCorrections") instanceof Map) {
            Map<Object, Object> corr = (Map<Object, Object>) doc.getMrz().get("ocrCorrections");
            for (Object key : corr.keySet()) {
                if (key instanceof String && notBlank((String) key)) {
                    out.add((String) key);
                }
            }
        }
        if (out.isEmpty() && doc.getValidation() != null) {
            List<String> warnings = asStringList(doc.getValidation().get("warnings"));
            for (String w : warnings) {
                Matcher m = UNCHECKED_CORRECTION_WARNING_PATTERN.matcher(w);
                if (m.find()) {
                    out.add(m.group(1));
                }
            }
        }
        return out;
    }

    private static void addPresentNameFields(NormalizedDocument doc, java.util.Collection<String> target) {
        if (notBlank(doc.getLastName())) {
            target.add("lastName");
        }
        if (notBlank(doc.getFirstName())) {
            target.add("firstName");
        }
        if (notBlank(doc.getMiddleName())) {
            target.add("middleName");
        }
        if (notBlank(doc.getFullName())) {
            target.add("fullName");
        }
    }

    private static String asString(Object o) {
        return o instanceof String ? (String) o : null;
    }

    private static List<String> asStringList(Object o) {
        List<String> out = new ArrayList<String>();
        if (o instanceof List) {
            for (Object item : (List<?>) o) {
                if (item instanceof String) {
                    out.add((String) item);
                }
            }
        }
        return out;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }
}
