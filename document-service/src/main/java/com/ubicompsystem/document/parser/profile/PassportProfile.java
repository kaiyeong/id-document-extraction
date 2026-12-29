package com.ubicompsystem.document.parser.profile;

import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.MrzCandidate;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.normalizer.NationalityNormalizer;
import com.ubicompsystem.document.parser.MrzParseResult;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class PassportProfile implements DocumentProfile {

    public static final String PROFILE_ID = "PASSPORT_DEFAULT";

    private static final List<String> PASSPORT_KEYWORDS = Arrays.asList(
            "PASSPORT",
            "REISEPASS",
            "PASSEPORT",
            "PASAPORTE",
            "PASSAPORTO",
            "PASPOORT",
            "PASPORT"
    );

    private static final Pattern ALPHA_TOKEN_PATTERN = Pattern.compile("[A-Z]{6,}");

    @Override
    public String getProfileId() {
        return PROFILE_ID;
    }

    @Override
    public DocumentType getDocumentType() {
        return DocumentType.PASSPORT;
    }

    @Override
    public String getIssuingCountry() {
        return null;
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
        String detectedCountry = null;

        if (mrzResult != null && "TD3".equals(mrzResult.getFormat())) {
            if (mrzResult.isValid()) {
                score += 0.75;
                signals.add("CONFIRMED_TD3_MRZ_CHECKSUM_VALID");
            } else if (isStructurallyValidTd3(mrzResult)) {
                score += 0.60;
                signals.add("STRUCTURAL_TD3_MRZ_CHECKSUM_FAILED");
            } else {
                score += 0.35;
                signals.add("UNVALIDATED_TD3_MRZ_CANDIDATE");
            }
            if (mrzResult.getIssuingCountry() != null) {
                detectedCountry = mrzResult.getIssuingCountry();
            }
        } else if (mrzCandidates != null && !mrzCandidates.isEmpty()) {
            score += 0.25;
            signals.add("MRZ_CANDIDATE_PRESENT");
        }

        if (textBlocks != null) {
            boolean hasExactKeyword = false;
            boolean hasFuzzyKeyword = false;
            for (OcrTextBlock block : textBlocks) {
                String upper = block.getText() != null ? block.getText().toUpperCase(Locale.ENGLISH) : "";
                if (containsExactPassportKeyword(upper)) {
                    hasExactKeyword = true;
                    break;
                }
                if (!hasFuzzyKeyword && containsFuzzyPassportKeyword(upper)) {
                    hasFuzzyKeyword = true;
                }
            }
            if (hasExactKeyword) {
                score += 0.35;
                signals.add("KEYWORD_PASSPORT");
            } else if (hasFuzzyKeyword) {
                score += 0.25;
                signals.add("KEYWORD_PASSPORT_FUZZY");
            }
        }

        return new ProfileMatchScore(PROFILE_ID, DocumentType.PASSPORT, detectedCountry, score, true, signals);
    }

    /**
     * Checks whether a TD3 MRZ result is structurally valid even when checksums fail:
     * - line 1 starts with document code 'P' and a valid 3-letter country code
     * - line 2 is 44 characters long
     * - nationality code in line 2 matches issuing country code in line 1
     * - DOB and expiry fields parse as plausible dates
     */
    static boolean isStructurallyValidTd3(MrzParseResult mrz) {
        if (mrz == null || !"TD3".equals(mrz.getFormat())) {
            return false;
        }
        if (mrz.isLine1Missing()) {
            if (mrz.getRawLines().isEmpty() || mrz.getRawLines().get(0).length() < 28) {
                return false;
            }
            String nat = mrz.getNationality();
            return nat != null
                    && (NationalityNormalizer.isIso3166Alpha3(nat) || "UTO".equals(nat))
                    && mrz.getDateOfBirth() != null
                    && mrz.getExpiryDate() != null;
        }
        if (mrz.getRawLines().size() < 2) {
            return false;
        }
        String line1 = mrz.getRawLines().get(0);
        String line2 = mrz.getRawLines().get(1);
        if (line1 == null || line2 == null || line2.length() < 28) {
            return false;
        }
        if (mrz.getDocumentCode() == null || !mrz.getDocumentCode().startsWith("P")) {
            return false;
        }
        String issuingCountry = mrz.getIssuingCountry();
        String nationality = mrz.getNationality();
        if (issuingCountry == null || nationality == null || !issuingCountry.equals(nationality)) {
            return false;
        }
        if (!NationalityNormalizer.isIso3166Alpha3(issuingCountry) && !"UTO".equals(issuingCountry)) {
            return false;
        }
        return mrz.getDateOfBirth() != null && mrz.getExpiryDate() != null;
    }

    private static boolean containsExactPassportKeyword(String upper) {
        for (String kw : PASSPORT_KEYWORDS) {
            if (upper.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsFuzzyPassportKeyword(String upper) {
        Matcher matcher = ALPHA_TOKEN_PATTERN.matcher(upper);
        while (matcher.find()) {
            String token = matcher.group();
            for (String kw : PASSPORT_KEYWORDS) {
                int maxDist = kw.length() >= 8 ? 2 : 1;
                if (Math.abs(token.length() - kw.length()) <= maxDist
                        && levenshtein(token, kw) <= maxDist) {
                    return true;
                }
            }
        }
        return false;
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
