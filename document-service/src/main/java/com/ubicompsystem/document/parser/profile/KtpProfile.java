package com.ubicompsystem.document.parser.profile;

import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.MrzCandidate;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.parser.MrzParseResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Documented stub profile for Indonesian KTP (classification-only; parsing not implemented in Phase 3).
 */
@Component
public class KtpProfile implements DocumentProfile {

    public static final String PROFILE_ID = "IDN_KTP";
    private static final Pattern NIK_PATTERN = Pattern.compile("\\b\\d{16}\\b");

    @Override
    public String getProfileId() {
        return PROFILE_ID;
    }

    @Override
    public DocumentType getDocumentType() {
        return DocumentType.KTP;
    }

    @Override
    public String getIssuingCountry() {
        return "IDN";
    }

    @Override
    public boolean isSupported() {
        return false;
    }

    @Override
    public ProfileMatchScore score(
            List<OcrTextBlock> textBlocks,
            List<MrzCandidate> mrzCandidates,
            MrzParseResult mrzResult) {
        double score = 0.0;
        List<String> signals = new ArrayList<String>();
        boolean hasKtpKeyword = false;
        boolean hasNikLabel = false;
        boolean hasNik16 = false;

        if (textBlocks != null) {
            for (OcrTextBlock block : textBlocks) {
                String upper = block.getText() != null ? block.getText().toUpperCase(Locale.ENGLISH) : "";
                if (upper.contains("KARTU TANDA PENDUDUK") || upper.contains("PROVINSI") || upper.contains("KEWARGANEGARAAN")) {
                    hasKtpKeyword = true;
                }
                if (upper.contains("NIK")) {
                    hasNikLabel = true;
                }
                if (NIK_PATTERN.matcher(upper.replace(" ", "")).find()) {
                    hasNik16 = true;
                }
            }
        }

        if (hasKtpKeyword) {
            score += 0.45;
            signals.add("KEYWORD_KTP");
        }
        if (hasNikLabel) {
            score += 0.25;
            signals.add("KEYWORD_NIK");
        }
        if (hasNik16) {
            score += 0.35;
            signals.add("PATTERN_NIK_16_DIGITS");
        }

        return new ProfileMatchScore(PROFILE_ID, DocumentType.KTP, "IDN", score, false, signals);
    }
}
