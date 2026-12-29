package com.ubicompsystem.document.parser.profile;

import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.MrzCandidate;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.normalizer.DateNormalizer;
import com.ubicompsystem.document.normalizer.NameNormalizer;
import com.ubicompsystem.document.parser.MrzParseResult;
import com.ubicompsystem.document.parser.ParsedDocumentData;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Profile for Singapore NRIC (National Registration Identity Card).
 *
 * Data minimisation: Race and Country of birth are intentionally NOT extracted.
 * Nationality is NOT printed on Singapore NRICs (issued to citizens and permanent residents),
 * so nationality stays null with reason NATIONALITY_NOT_DETERMINED.
 */
@Component
public class NricProfile implements NationalIdProfile {

    public static final String PROFILE_ID = "SGP_NRIC";

    private static final int[] WEIGHTS = {2, 7, 6, 5, 4, 3, 2};
    private static final char[] CHECK_TABLE_ST = "JZIHGFEDCBA".toCharArray();
    private static final char[] CHECK_TABLE_FG = "XWUTRQPNMLK".toCharArray();

    private static final Pattern NRIC_PATTERN = Pattern.compile("(?<![A-Z0-9])([STFGM])([0-9OIL]{7})([A-Z])(?![A-Z0-9])");
    private static final Pattern NRIC_NO_CHECK_PATTERN = Pattern.compile("(?<![A-Z0-9])([STFGM][0-9OIL]{7})(?![A-Z0-9])");
    private static final Pattern DOB_PATTERN = Pattern.compile("\\b(\\d{2}-\\d{2}-\\d{4})\\b");

    public static class NricValidationResult {
        private final String normalizedNumber;
        private final boolean hasAmbiguousDigits;
        private final Boolean checkLetterValid;
        private final boolean prefixUnvalidated;

        public NricValidationResult(
                String normalizedNumber,
                boolean hasAmbiguousDigits,
                Boolean checkLetterValid,
                boolean prefixUnvalidated) {
            this.normalizedNumber = normalizedNumber;
            this.hasAmbiguousDigits = hasAmbiguousDigits;
            this.checkLetterValid = checkLetterValid;
            this.prefixUnvalidated = prefixUnvalidated;
        }

        public String getNormalizedNumber() {
            return normalizedNumber;
        }

        public boolean isHasAmbiguousDigits() {
            return hasAmbiguousDigits;
        }

        public Boolean getCheckLetterValid() {
            return checkLetterValid;
        }

        public boolean isPrefixUnvalidated() {
            return prefixUnvalidated;
        }
    }

    @Override
    public String getProfileId() {
        return PROFILE_ID;
    }

    @Override
    public DocumentType getDocumentType() {
        return DocumentType.NRIC;
    }

    @Override
    public String getIssuingCountry() {
        return "SGP";
    }

    @Override
    public boolean isSupported() {
        return true;
    }

    @Override
    public ProfileMatchScore score(
            List<OcrTextBlock> textBlocks,
            List<MrzCandidate> mrzCandidates,
            MrzParseResult mrzResult) {
        double score = 0.0;
        List<String> signals = new ArrayList<String>();
        boolean hasSingapore = false;
        boolean hasIdentityCard = false;
        boolean hasNricNumber = false;

        if (textBlocks != null) {
            for (OcrTextBlock block : textBlocks) {
                String upper = block.getText() != null ? block.getText().toUpperCase(Locale.ENGLISH) : "";
                String compact = upper.replaceAll("\\s+", "");
                if (compact.contains("REPUBLICOFSINGAPORE") || upper.contains("SINGAPORE")) {
                    hasSingapore = true;
                }
                if (compact.contains("IDENTITYCARD") || upper.contains("NRIC")) {
                    hasIdentityCard = true;
                }
                if (NRIC_PATTERN.matcher(upper).find()) {
                    hasNricNumber = true;
                }
            }
        }

        if (hasSingapore) {
            score += 0.40;
            signals.add("KEYWORD_SINGAPORE");
        }
        if (hasIdentityCard) {
            score += 0.25;
            signals.add("KEYWORD_IDENTITY_CARD");
        }
        if (hasNricNumber) {
            score += 0.45;
            signals.add("PATTERN_NRIC_NUMBER");
        }

        return new ProfileMatchScore(PROFILE_ID, DocumentType.NRIC, "SGP", score, true, signals);
    }

    @Override
    public ParsedDocumentData parse(List<OcrTextBlock> textBlocks) {
        ParsedDocumentData data = new ParsedDocumentData();
        data.setDocumentType(DocumentType.NRIC.name());
        data.setIssuingCountry("SGP");
        data.setNationality(null);
        data.getReasons().add("NATIONALITY_NOT_DETERMINED");
        data.getWarnings().add("Singapore NRIC does not print nationality; manual verification required.");
        data.setManualVerificationRequired(true);

        if (textBlocks == null || textBlocks.isEmpty()) {
            data.getValidationErrors().add("No OCR text blocks available for Singapore NRIC parsing.");
            data.getReasons().add("MISSING_REQUIRED_FIELD");
            return data;
        }

        int nricIndex = -1;
        double nricConf = 0.0;
        String rawNricFound = null;

        for (int i = 0; i < textBlocks.size(); i++) {
            String upper = safeUpper(textBlocks.get(i).getText());
            Matcher m = NRIC_PATTERN.matcher(upper);
            if (m.find()) {
                rawNricFound = m.group(0);
                nricIndex = i;
                nricConf = textBlocks.get(i).getConfidence();
                break;
            }
        }

        if (rawNricFound == null) {
            for (int i = 0; i < textBlocks.size(); i++) {
                String upper = safeUpper(textBlocks.get(i).getText());
                Matcher m = NRIC_NO_CHECK_PATTERN.matcher(upper);
                if (m.find()) {
                    rawNricFound = m.group(1);
                    nricIndex = i;
                    nricConf = textBlocks.get(i).getConfidence();
                    break;
                }
            }
        }

        if (rawNricFound != null) {
            NricValidationResult val = validateNric(rawNricFound);
            data.setDocumentNumber(val.getNormalizedNumber());
            if (val.isHasAmbiguousDigits()) {
                data.getWarnings().add("Singapore NRIC contains ambiguous OCR character(s) in digit positions.");
                data.getReasons().add("NRIC_OCR_AMBIGUOUS_DIGIT");
                data.setManualVerificationRequired(true);
            }
            if (val.isPrefixUnvalidated()) {
                data.getWarnings().add("Singapore NRIC 'M' prefix check letter is not validated.");
                data.getFieldConfidences().put("documentNumber", nricConf);
                data.getFieldSources().put("documentNumber", "NRIC_OCR_LINE_UNVALIDATED_PREFIX");
            } else if (Boolean.TRUE.equals(val.getCheckLetterValid())) {
                data.getFieldConfidences().put("documentNumber", nricConf);
                data.getFieldSources().put("documentNumber", "NRIC_CHECK_LETTER_VERIFIED");
            } else {
                data.getWarnings().add("Singapore NRIC check letter validation failed or letter unreadable.");
                data.getReasons().add("NRIC_CHECK_LETTER_FAILED");
                data.setManualVerificationRequired(true);
                data.getFieldConfidences().put("documentNumber", Math.min(0.55, nricConf * 0.60));
                data.getFieldSources().put("documentNumber", "NRIC_CHECK_LETTER_FAILED");
            }
        } else {
            data.getValidationErrors().add("Singapore NRIC number not found.");
            data.getReasons().add("MISSING_REQUIRED_FIELD");
        }

        // Full name: first alphabetic-only non-boilerplate line after NRIC line and before Race/DOB
        int raceOrDobIndex = findLabelIndex(textBlocks, "RACE", "DATEOFBIRTH");
        for (int i = Math.max(0, nricIndex + 1); i < textBlocks.size(); i++) {
            if (raceOrDobIndex >= 0 && i >= raceOrDobIndex) {
                break;
            }
            String raw = textBlocks.get(i).getText() != null ? textBlocks.get(i).getText().trim() : "";
            String upper = raw.toUpperCase(Locale.ENGLISH);
            if (isBoilerplateOrIgnored(upper)) {
                continue;
            }
            // Ignore Chinese-script OCR artifacts containing digits (e.g. "3K")
            if (upper.matches("[A-Z\\s'.-]{3,}")) {
                String normName = NameNormalizer.normalize(raw);
                if (normName != null) {
                    data.setFullName(normName);
                    data.getFieldConfidences().put("fullName", textBlocks.get(i).getConfidence());
                    data.getFieldSources().put("fullName", "NRIC_OCR_LINE");
                    break;
                }
            }
        }

        // Date of birth (DD-MM-YYYY)
        for (int i = 0; i < textBlocks.size(); i++) {
            String raw = textBlocks.get(i).getText() != null ? textBlocks.get(i).getText().trim() : "";
            Matcher m = DOB_PATTERN.matcher(raw);
            if (m.find()) {
                String isoDob = DateNormalizer.normalizeVisualDate(m.group(1));
                if (isoDob != null) {
                    data.setDateOfBirth(isoDob);
                    data.getFieldConfidences().put("dateOfBirth", textBlocks.get(i).getConfidence());
                    data.getFieldSources().put("dateOfBirth", "NRIC_OCR_LINE");
                    break;
                }
            }
        }

        // Gender: look for standalone M/F near Sex label
        int sexLabelIdx = findLabelIndex(textBlocks, "SEX");
        OcrTextBlock sexBlock = null;
        if (sexLabelIdx >= 0) {
            sexBlock = findValueBelow(textBlocks, sexLabelIdx);
        }
        if (sexBlock != null) {
            String g = safeUpper(sexBlock.getText()).trim();
            if ("M".equals(g) || "F".equals(g)) {
                data.setGender(g);
                data.getFieldConfidences().put("gender", sexBlock.getConfidence());
                data.getFieldSources().put("gender", "NRIC_OCR_LINE");
            }
        }
        if (data.getGender() == null) {
            for (OcrTextBlock block : textBlocks) {
                String g = safeUpper(block.getText()).trim();
                if ("M".equals(g) || "F".equals(g)) {
                    data.setGender(g);
                    data.getFieldConfidences().put("gender", block.getConfidence());
                    data.getFieldSources().put("gender", "NRIC_OCR_LINE");
                    break;
                }
            }
        }

        return data;
    }

    /**
     * Validates Singapore NRIC/FIN check letter using the official weights {2,7,6,5,4,3,2}.
     * Prefixes T and G add an offset of 4.
     * Tables: S/T -> JZIHGFEDCBA, F/G -> XWUTRQPNMLK.
     * Prefix M is flagged as unvalidated (authoritative table not embedded).
     */
    public static NricValidationResult validateNric(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return new NricValidationResult(null, false, Boolean.FALSE, false);
        }
        String upper = raw.trim().toUpperCase(Locale.ENGLISH);
        if (upper.length() < 8) {
            return new NricValidationResult(upper, false, Boolean.FALSE, false);
        }
        char prefix = upper.charAt(0);
        String digitsRaw = upper.substring(1, 8);
        boolean hasAmbiguous = false;
        StringBuilder digits = new StringBuilder(7);
        for (int i = 0; i < 7; i++) {
            char c = digitsRaw.charAt(i);
            if (c == 'O') {
                hasAmbiguous = true;
                digits.append('0');
            } else if (c == 'I' || c == 'L') {
                hasAmbiguous = true;
                digits.append('1');
            } else if (c >= '0' && c <= '9') {
                digits.append(c);
            } else {
                return new NricValidationResult(upper, hasAmbiguous, Boolean.FALSE, false);
            }
        }

        if (upper.length() < 9) {
            return new NricValidationResult(prefix + digits.toString(), hasAmbiguous, Boolean.FALSE, false);
        }
        char checkChar = upper.charAt(8);
        String normalized = prefix + digits.toString() + checkChar;

        if (prefix == 'M') {
            return new NricValidationResult(normalized, hasAmbiguous, null, true);
        }

        int sum = 0;
        for (int i = 0; i < 7; i++) {
            sum += (digits.charAt(i) - '0') * WEIGHTS[i];
        }
        if (prefix == 'T' || prefix == 'G') {
            sum += 4;
        }
        int rem = sum % 11;
        char expected;
        if (prefix == 'S' || prefix == 'T') {
            expected = CHECK_TABLE_ST[rem];
        } else if (prefix == 'F' || prefix == 'G') {
            expected = CHECK_TABLE_FG[rem];
        } else {
            return new NricValidationResult(normalized, hasAmbiguous, Boolean.FALSE, false);
        }

        return new NricValidationResult(normalized, hasAmbiguous, Boolean.valueOf(checkChar == expected), false);
    }

    private static int findLabelIndex(List<OcrTextBlock> blocks, String... compactTargets) {
        for (int i = 0; i < blocks.size(); i++) {
            String compact = safeUpper(blocks.get(i).getText()).replaceAll("[^A-Z]", "");
            for (String target : compactTargets) {
                if (compact.equals(target) || compact.contains(target)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static OcrTextBlock findValueBelow(List<OcrTextBlock> blocks, int labelIdx) {
        OcrTextBlock label = blocks.get(labelIdx);
        double lx = leftX(label);
        double ly = bottomY(label);
        boolean hasBox = hasBox(label);
        if (!hasBox) {
            return (labelIdx + 1 < blocks.size()) ? blocks.get(labelIdx + 1) : null;
        }
        OcrTextBlock best = null;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < blocks.size(); i++) {
            if (i == labelIdx) {
                continue;
            }
            OcrTextBlock cand = blocks.get(i);
            if (!hasBox(cand)) {
                continue;
            }
            double cy = topY(cand);
            double cx = leftX(cand);
            if (cy >= ly - 6 && Math.abs(cx - lx) <= 60) {
                double dist = (cy - ly) + Math.abs(cx - lx) * 0.5;
                if (dist < bestDist) {
                    bestDist = dist;
                    best = cand;
                }
            }
        }
        return best;
    }

    private static boolean isBoilerplateOrIgnored(String upper) {
        String compact = upper.replaceAll("\\s+", "");
        return compact.contains("SINGAPORE")
                || compact.contains("IDENTITYCARD")
                || compact.contains("NRIC")
                || compact.contains("RACE")
                || compact.contains("CHINESE")
                || compact.contains("MALAY")
                || compact.contains("INDIAN")
                || compact.contains("DATEOFBIRTH")
                || compact.contains("COUNTRYOFBIRTH")
                || compact.equals("NAME")
                || compact.equals("PHOTO")
                || compact.equals("SEX");
    }

    private static String safeUpper(String s) {
        return s != null ? s.toUpperCase(Locale.ENGLISH) : "";
    }

    private static boolean hasBox(OcrTextBlock b) {
        return b.getBoundingBox() != null && b.getBoundingBox().size() >= 4;
    }

    private static double leftX(OcrTextBlock b) {
        return hasBox(b) ? b.getBoundingBox().get(0).get(0) : 0.0;
    }

    private static double topY(OcrTextBlock b) {
        return hasBox(b) ? b.getBoundingBox().get(0).get(1) : 0.0;
    }

    private static double bottomY(OcrTextBlock b) {
        return hasBox(b) ? b.getBoundingBox().get(2).get(1) : 0.0;
    }
}
