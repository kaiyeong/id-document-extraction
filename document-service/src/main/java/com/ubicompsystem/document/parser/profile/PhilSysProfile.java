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
 * Profile for Philippine Identification Card (PhilSys / Pambansang Pagkakakilanlan).
 *
 * Number format validation only (16 digits with dashes, no public check digit assumed).
 * Standalone "PHL" mark in bottom-right above the PhilSys emblem is NOT a labelled nationality field,
 * so nationality remains null with reason NATIONALITY_NOT_DETERMINED unless explicitly labelled.
 */
@Component
public class PhilSysProfile implements NationalIdProfile {

    public static final String PROFILE_ID = "PHL_PHILSYS";

    private static final Pattern PHILSYS_DASH_PATTERN = Pattern.compile("\\b(\\d{4}-\\d{4}-\\d{4}-\\d{4})\\b");
    private static final Pattern PHILSYS_COMPACT_PATTERN = Pattern.compile("\\b(\\d{4})(\\d{4})(\\d{4})(\\d{4})\\b");

    @Override
    public String getProfileId() {
        return PROFILE_ID;
    }

    @Override
    public DocumentType getDocumentType() {
        return DocumentType.PHILSYS;
    }

    @Override
    public String getIssuingCountry() {
        return "PHL";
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
        boolean hasPhilippines = false;
        boolean hasPhilSysHeader = false;
        boolean hasPhilSysNumber = false;

        if (textBlocks != null) {
            for (OcrTextBlock block : textBlocks) {
                String upper = safeUpper(block.getText());
                String compact = upper.replaceAll("[^A-Z]", "");
                if (compact.contains("REPUBLIKANGPILIPINAS")
                        || compact.contains("REPUBLICOFTHEPHILIPPINES")
                        || compact.contains("PHILIPPINES")) {
                    hasPhilippines = true;
                }
                if (compact.contains("PAMBANSANGPAGKAKAKILANLAN")
                        || compact.contains("PHILIPPINEIDENTIFICATIONCARD")) {
                    hasPhilSysHeader = true;
                }
                if (PHILSYS_DASH_PATTERN.matcher(upper).find()) {
                    hasPhilSysNumber = true;
                }
            }
        }

        if (hasPhilippines) {
            score += 0.30;
            signals.add("KEYWORD_PHILIPPINES");
        }
        if (hasPhilSysHeader) {
            score += 0.40;
            signals.add("KEYWORD_PHILSYS_HEADER");
        }
        if (hasPhilSysNumber) {
            score += 0.40;
            signals.add("PATTERN_PHILSYS_NUMBER");
        }

        return new ProfileMatchScore(PROFILE_ID, DocumentType.PHILSYS, "PHL", score, true, signals);
    }

    @Override
    public ParsedDocumentData parse(List<OcrTextBlock> textBlocks) {
        ParsedDocumentData data = new ParsedDocumentData();
        data.setDocumentType(DocumentType.PHILSYS.name());
        data.setIssuingCountry("PHL");

        if (textBlocks == null || textBlocks.isEmpty()) {
            data.getValidationErrors().add("No OCR text blocks available for PhilSys ID parsing.");
            data.getReasons().add("MISSING_REQUIRED_FIELD");
            return data;
        }

        // 1. 16-digit PhilSys number (keep printed dash format; format check only, no checksum)
        boolean foundNumber = false;
        for (OcrTextBlock block : textBlocks) {
            String text = block.getText() != null ? block.getText().trim() : "";
            Matcher m = PHILSYS_DASH_PATTERN.matcher(text);
            if (m.find()) {
                data.setDocumentNumber(m.group(1));
                data.getFieldConfidences().put("documentNumber", block.getConfidence());
                data.getFieldSources().put("documentNumber", "PHILSYS_OCR_LINE");
                foundNumber = true;
                break;
            }
            Matcher mc = PHILSYS_COMPACT_PATTERN.matcher(text.replaceAll("\\s+", ""));
            if (mc.find()) {
                data.setDocumentNumber(mc.group(1) + "-" + mc.group(2) + "-" + mc.group(3) + "-" + mc.group(4));
                data.getFieldConfidences().put("documentNumber", block.getConfidence());
                data.getFieldSources().put("documentNumber", "PHILSYS_OCR_LINE");
                foundNumber = true;
                break;
            }
        }
        if (!foundNumber) {
            data.getValidationErrors().add("PhilSys 16-digit number not found.");
            data.getReasons().add("MISSING_REQUIRED_FIELD");
        }

        // 2. Name fields (Last / Given / Middle)
        OcrTextBlock lastBlock = findValueAfterLabel(textBlocks, "APELYIDO/LAST", "LASTNAME");
        if (lastBlock != null) {
            String norm = NameNormalizer.normalize(lastBlock.getText());
            if (norm != null) {
                data.setLastName(norm);
                data.getFieldConfidences().put("lastName", lastBlock.getConfidence());
                data.getFieldSources().put("lastName", "PHILSYS_OCR_LINE");
            }
        }

        OcrTextBlock firstBlock = findValueAfterLabel(textBlocks, "MGAPANGALAN", "GIVENNAMES");
        if (firstBlock != null) {
            String norm = NameNormalizer.normalize(firstBlock.getText());
            if (norm != null) {
                data.setFirstName(norm);
                data.getFieldConfidences().put("firstName", firstBlock.getConfidence());
                data.getFieldSources().put("firstName", "PHILSYS_OCR_LINE");
            }
        }

        OcrTextBlock middleBlock = findValueAfterLabel(textBlocks, "GITNANGAPELYIDO", "MIDDLENAME");
        if (middleBlock != null) {
            String norm = NameNormalizer.normalize(middleBlock.getText());
            if (norm != null) {
                data.setMiddleName(norm);
                data.getFieldConfidences().put("middleName", middleBlock.getConfidence());
                data.getFieldSources().put("middleName", "PHILSYS_OCR_LINE");
            }
        }

        String fullName = NameNormalizer.combineFullName(
                data.getFirstName(), data.getMiddleName(), data.getLastName());
        if (fullName != null) {
            data.setFullName(fullName);
            double sum = 0.0;
            int cnt = 0;
            if (data.getFieldConfidences().containsKey("firstName")) {
                sum += data.getFieldConfidences().get("firstName");
                cnt++;
            }
            if (data.getFieldConfidences().containsKey("lastName")) {
                sum += data.getFieldConfidences().get("lastName");
                cnt++;
            }
            if (cnt > 0) {
                data.getFieldConfidences().put("fullName", sum / cnt);
                data.getFieldSources().put("fullName", "PHILSYS_OCR_LINE");
            }
        }

        // 3. Date of Birth (handles merged month names like JANUARY01,1990)
        OcrTextBlock dobBlock = findValueAfterLabel(textBlocks, "PETSANGKAPANGANAKAN", "DATEOFBIRTH");
        if (dobBlock != null) {
            String isoDob = DateNormalizer.normalizeVisualDate(dobBlock.getText());
            if (isoDob != null) {
                data.setDateOfBirth(isoDob);
                data.getFieldConfidences().put("dateOfBirth", dobBlock.getConfidence());
                data.getFieldSources().put("dateOfBirth", "PHILSYS_OCR_LINE");
            }
        }

        // 4. Address (non-critical, light normalization: space after '.' and ',')
        int addrLabelIdx = findLabelIndex(textBlocks, "TIRAHAN", "ADDRESS");
        if (addrLabelIdx >= 0) {
            OcrTextBlock addrLabel = textBlocks.get(addrLabelIdx);
            double addrBottom = bottomY(addrLabel);
            StringBuilder addrSb = new StringBuilder();
            double confSum = 0.0;
            int lines = 0;
            for (int i = addrLabelIdx + 1; i < textBlocks.size(); i++) {
                OcrTextBlock b = textBlocks.get(i);
                String raw = b.getText() != null ? b.getText().trim() : "";
                String upper = raw.toUpperCase(Locale.ENGLISH);
                if (upper.equals("PHL") || raw.isEmpty()) {
                    continue;
                }
                if (hasBox(addrLabel) && hasBox(b) && topY(b) < addrBottom - 6) {
                    continue;
                }
                if (addrSb.length() > 0) {
                    addrSb.append(' ');
                }
                addrSb.append(raw);
                confSum += b.getConfidence();
                lines++;
            }
            if (lines > 0) {
                data.setAddress(normalizeAddressLight(addrSb.toString()));
                data.getFieldConfidences().put("address", confSum / lines);
                data.getFieldSources().put("address", "PHILSYS_OCR_LINE");
            }
        }

        // 5. Nationality only if explicitly labelled (standalone "PHL" emblem mark is NOT nationality)
        OcrTextBlock natBlock = findValueAfterLabel(textBlocks, "NATIONALITY", "CITIZENSHIP", "PAGKAMAMAMAYAN");
        if (natBlock != null && natBlock.getText() != null && !natBlock.getText().trim().isEmpty()) {
            data.setNationality(natBlock.getText().trim().toUpperCase(Locale.ENGLISH));
            data.getFieldConfidences().put("nationality", natBlock.getConfidence());
            data.getFieldSources().put("nationality", "PHILSYS_OCR_LINE");
        } else {
            data.setNationality(null);
            data.getReasons().add("NATIONALITY_NOT_DETERMINED");
            data.getWarnings().add("PhilSys ID does not print a labelled nationality field; manual verification required.");
            data.setManualVerificationRequired(true);
        }

        return data;
    }

    /**
     * Light address normalization only: inserts a single space after '.' and ',' when missing.
     * Never invents word breaks or fills gaps.
     */
    public static String normalizeAddressLight(String raw) {
        if (raw == null) {
            return null;
        }
        String spaced = raw.trim()
                .replaceAll("\\.([^\\s])", ". $1")
                .replaceAll(",([^\\s])", ", $1")
                .replaceAll("\\s+", " ")
                .trim();
        return spaced.isEmpty() ? null : spaced;
    }

    /**
     * Validates PhilSys 16-digit number format only (no public check digit assumed).
     */
    public static boolean isValidPhilSysFormat(String raw) {
        if (raw == null) {
            return false;
        }
        String trimmed = raw.trim();
        return PHILSYS_DASH_PATTERN.matcher(trimmed).matches()
                || PHILSYS_COMPACT_PATTERN.matcher(trimmed).matches();
    }

    private static int findLabelIndex(List<OcrTextBlock> blocks, String... compactTargets) {
        for (int i = 0; i < blocks.size(); i++) {
            String compact = safeUpper(blocks.get(i).getText()).replaceAll("[^A-Z/]", "");
            String alphaOnly = compact.replace("/", "");
            for (String target : compactTargets) {
                String targetAlpha = target.replace("/", "");
                if (compact.contains(target) || alphaOnly.contains(targetAlpha)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static OcrTextBlock findValueAfterLabel(List<OcrTextBlock> blocks, String... compactTargets) {
        int idx = findLabelIndex(blocks, compactTargets);
        if (idx < 0 || idx + 1 >= blocks.size()) {
            return null;
        }
        return blocks.get(idx + 1);
    }

    private static String safeUpper(String s) {
        return s != null ? s.toUpperCase(Locale.ENGLISH) : "";
    }

    private static boolean hasBox(OcrTextBlock b) {
        return b.getBoundingBox() != null && b.getBoundingBox().size() >= 4;
    }

    private static double topY(OcrTextBlock b) {
        return hasBox(b) ? b.getBoundingBox().get(0).get(1) : 0.0;
    }

    private static double bottomY(OcrTextBlock b) {
        return hasBox(b) ? b.getBoundingBox().get(2).get(1) : 0.0;
    }
}
