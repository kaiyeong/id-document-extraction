package com.ubicompsystem.document.parser;

import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.normalizer.DateNormalizer;
import com.ubicompsystem.document.normalizer.DocumentNumberNormalizer;
import com.ubicompsystem.document.normalizer.NameNormalizer;
import com.ubicompsystem.document.normalizer.NationalityNormalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class PassportParser {

    private static final Pattern PASSPORT_NUM_PATTERN = Pattern.compile("^[A-Z0-9]{6,12}$");

    public ParsedDocumentData parseVisualZone(List<OcrTextBlock> blocks) {
        ParsedDocumentData data = new ParsedDocumentData();
        data.setDocumentType(DocumentType.PASSPORT.name());

        if (blocks == null || blocks.isEmpty()) {
            return data;
        }

        java.util.Set<OcrTextBlock> excludedAlias = findExcludedAliasBlocks(blocks);

        for (int i = 0; i < blocks.size(); i++) {
            OcrTextBlock block = blocks.get(i);
            if (excludedAlias.contains(block)) {
                continue;
            }
            String raw = block.getText() != null ? block.getText().trim() : "";
            if (raw.isEmpty()) {
                continue;
            }
            String upper = raw.toUpperCase(Locale.ENGLISH);

            // Handle "LABEL: VALUE" on same line
            int colonIdx = raw.indexOf(':');
            if (colonIdx > 0 && colonIdx < raw.length() - 1) {
                String label = upper.substring(0, colonIdx).trim();
                String val = raw.substring(colonIdx + 1).trim();
                applyLabeledField(data, label, val, block.getConfidence());
                continue;
            }

            // Combined label: e.g. "./Name(Sumame.Given names)" -> "LIN,MEI-HUA" (split only at the comma)
            if (isCombinedSurnameGivenLabel(upper)) {
                OcrTextBlock combinedBlock = findCombinedNameValueBlock(blocks, i, excludedAlias);
                if (combinedBlock != null && combinedBlock.getText() != null) {
                    String val = combinedBlock.getText().trim();
                    int commaIdx = val.indexOf(',');
                    if (commaIdx > 0 && commaIdx < val.length() - 1) {
                        String sPart = val.substring(0, commaIdx).trim();
                        String gPart = val.substring(commaIdx + 1).trim();
                        double cc = combinedBlock.getConfidence();
                        if (!isLabelLike(sPart) && !isInvalidVisualName(sPart, combinedBlock, block)) {
                            setFieldIfAbsent(data, "lastName", NameNormalizer.normalize(sPart), cc);
                        }
                        if (!isLabelLike(gPart) && !isInvalidVisualName(gPart, combinedBlock, block)) {
                            setFieldIfAbsent(data, "firstName", NameNormalizer.normalize(gPart.replace('-', ' ')), cc);
                        }
                    }
                }
                continue;
            }

            // Handle "LABEL" followed by value spatially below it (or next block if no bounding box)
            OcrTextBlock valueBlock = findValueBlockForLabel(blocks, i);
            String nextVal = (valueBlock != null && !excludedAlias.contains(valueBlock) && valueBlock.getText() != null)
                    ? valueBlock.getText().trim()
                    : null;
            double nextConf = (valueBlock != null) ? valueBlock.getConfidence() : block.getConfidence();

            if (nextVal != null && !nextVal.isEmpty()) {
                if (matchesAny(upper, "SURNAME", "FAMILIENNAME", "NOM")
                        || matchesAny(upper.replace("RN", "M"), "SUMAME")) {
                    if (isLabelLike(nextVal)) {
                        data.getWarnings().add("Rejected label-like visual value for 'lastName'.");
                        data.getReasons().add("VISUAL_NAME_REJECTED_LABEL");
                    } else if (isInvalidVisualName(nextVal, valueBlock, block)) {
                        data.getWarnings().add("Rejected non-name visual value for 'lastName'.");
                        data.getReasons().add("VISUAL_NAME_REJECTED_INVALID");
                    } else {
                        setFieldIfAbsent(data, "lastName", NameNormalizer.normalize(nextVal), nextConf);
                    }
                } else if (matchesAny(upper, "GIVEN NAME", "VORNAM", "VOMAM", "PRENOM")) {
                    if (isLabelLike(nextVal)) {
                        data.getWarnings().add("Rejected label-like visual value for 'firstName'.");
                        data.getReasons().add("VISUAL_NAME_REJECTED_LABEL");
                    } else if (isInvalidVisualName(nextVal, valueBlock, block)) {
                        data.getWarnings().add("Rejected non-name visual value for 'firstName'.");
                        data.getReasons().add("VISUAL_NAME_REJECTED_INVALID");
                    } else {
                        setFieldIfAbsent(data, "firstName", NameNormalizer.normalize(nextVal), nextConf);
                    }
                } else if (isFullNameLabel(upper)) {
                    if (isLabelLike(nextVal)) {
                        data.getWarnings().add("Rejected label-like visual value for 'fullName'.");
                        data.getReasons().add("VISUAL_NAME_REJECTED_LABEL");
                    } else if (isInvalidVisualName(nextVal, valueBlock, block)) {
                        data.getWarnings().add("Rejected non-name visual value for 'fullName'.");
                        data.getReasons().add("VISUAL_NAME_REJECTED_INVALID");
                    } else {
                        setFieldIfAbsent(data, "fullName", normalizePrintedFullName(nextVal), nextConf);
                    }
                } else if (matchesAny(upper, "PASSPORT NO", "PASSPORTN", "PASS-N", "DOCUMENT NO")) {
                    String cand = DocumentNumberNormalizer.normalize(nextVal);
                    if (cand != null && PASSPORT_NUM_PATTERN.matcher(cand).matches()) {
                        setFieldIfAbsent(data, "documentNumber", cand, nextConf);
                    }
                } else if (matchesAny(upper, "NATIONALITY", "STAATSANGEH", "STAATSANOEH")) {
                    String iso = NationalityNormalizer.normalizeToIso3(nextVal);
                    if (iso != null) {
                        setFieldIfAbsent(data, "nationality", iso, nextConf);
                    }
                } else if (matchesAny(upper, "DATE OF BIRTH", "DATE-OF BIRTH", "GEBURTSDATUM")
                        || matchesFuzzyDateLabel(upper, "DATE OF BIRTH")) {
                    String isoDate = DateNormalizer.normalizeVisualDate(nextVal);
                    if (isoDate != null) {
                        setFieldIfAbsent(data, "dateOfBirth", isoDate, nextConf);
                    }
                } else if (matchesAny(upper, "DATE OF EXPIRY", "DATE OF EXPIR", "DARE OT EXPIR", "GULTIG BIS", "GOLTIG BIS")
                        || matchesFuzzyDateLabel(upper, "DATE OF EXPIRY")) {
                    String isoDate = DateNormalizer.normalizeVisualDate(nextVal);
                    if (isoDate != null) {
                        setFieldIfAbsent(data, "expiryDate", isoDate, nextConf);
                    }
                } else if (matchesAny(upper, "DATE OF ISSUE", "DATE OFISSUE", "AUSSTELLUNGSDATUM", "TARIKH DIKELUARKAN")
                        || matchesFuzzyDateLabel(upper, "DATE OF ISSUE")) {
                    String isoDate = DateNormalizer.normalizeVisualDate(nextVal);
                    if (isoDate != null) {
                        setFieldIfAbsent(data, "issueDate", isoDate, nextConf);
                    }
                } else if (matchesAny(upper, "SEX", "GESCHLECHT")) {
                    String g = normalizeGender(nextVal);
                    if (g != null) {
                        setFieldIfAbsent(data, "gender", g, nextConf);
                    }
                }
            }

            // Standalone 3-letter country code near top ("Kode/Code" -> "AUT")
            if ("KODE/CODE".equals(upper) && nextVal != null) {
                String iso = NationalityNormalizer.normalizeToIso3(nextVal);
                if (iso != null) {
                    setFieldIfAbsent(data, "issuingCountry", iso, nextConf);
                }
            }
        }

        if (data.getFullName() == null && data.getFirstName() != null && data.getLastName() != null) {
            data.setFullName(NameNormalizer.combineFullName(
                    data.getFirstName(), data.getMiddleName(), data.getLastName()));
            if (data.getFullName() != null) {
                Double firstConf = data.getFieldConfidences().get("firstName");
                Double lastConf = data.getFieldConfidences().get("lastName");
                if (firstConf != null && lastConf != null) {
                    data.getFieldConfidences().put("fullName", Math.min(firstConf, lastConf));
                } else if (firstConf != null) {
                    data.getFieldConfidences().put("fullName", firstConf);
                } else if (lastConf != null) {
                    data.getFieldConfidences().put("fullName", lastConf);
                }
                data.getFieldSources().put("fullName", "VISUAL_OCR_LINE");
            }
        }
        return data;
    }

    private static void applyLabeledField(ParsedDocumentData data, String label, String value, double confidence) {
        if (label.contains("SURNAME") || label.contains("LAST NAME") || label.replace("RN", "M").contains("SUMAME")) {
            setFieldIfAbsent(data, "lastName", NameNormalizer.normalize(value), confidence);
        } else if (label.contains("GIVEN NAME") || label.contains("FIRST NAME")) {
            setFieldIfAbsent(data, "firstName", NameNormalizer.normalize(value), confidence);
        } else if (isFullNameLabel(label)) {
            setFieldIfAbsent(data, "fullName", normalizePrintedFullName(value), confidence);
        } else if (label.contains("NATIONALITY")) {
            String iso = NationalityNormalizer.normalizeToIso3(value);
            if (iso != null) {
                setFieldIfAbsent(data, "nationality", iso, confidence);
            }
        } else if (label.contains("PASSPORT") || label.contains("DOCUMENT NO")) {
            setFieldIfAbsent(data, "documentNumber", DocumentNumberNormalizer.normalize(value), confidence);
        } else if (label.contains("BIRTH")) {
            String isoDate = DateNormalizer.normalizeVisualDate(value);
            if (isoDate != null) {
                setFieldIfAbsent(data, "dateOfBirth", isoDate, confidence);
            }
        } else if (label.contains("EXPIR")) {
            String isoDate = DateNormalizer.normalizeVisualDate(value);
            if (isoDate != null) {
                setFieldIfAbsent(data, "expiryDate", isoDate, confidence);
            }
        } else if (label.contains("ISSUE")) {
            String isoDate = DateNormalizer.normalizeVisualDate(value);
            if (isoDate != null) {
                setFieldIfAbsent(data, "issueDate", isoDate, confidence);
            }
        } else if (label.contains("SEX") || label.contains("GENDER")) {
            String g = normalizeGender(value);
            if (g != null) {
                setFieldIfAbsent(data, "gender", g, confidence);
            }
        }
    }

    private static void setFieldIfAbsent(ParsedDocumentData data, String field, String value, double confidence) {
        if (value == null || value.isEmpty()) {
            return;
        }
        if ("lastName".equals(field) && data.getLastName() == null) {
            data.setLastName(value);
        } else if ("firstName".equals(field) && data.getFirstName() == null) {
            String[] parts = NameNormalizer.splitGivenNames(value);
            if (parts[0] == null) {
                return;
            }
            data.setFirstName(parts[0]);
            if (parts[1] != null && data.getMiddleName() == null) {
                data.setMiddleName(parts[1]);
                data.getFieldConfidences().put("middleName", confidence);
                data.getFieldSources().put("middleName", "VISUAL_OCR_LINE");
            }
        } else if ("fullName".equals(field) && data.getFullName() == null) {
            data.setFullName(value);
        } else if ("documentNumber".equals(field) && data.getDocumentNumber() == null) {
            data.setDocumentNumber(value);
        } else if ("nationality".equals(field) && data.getNationality() == null) {
            data.setNationality(value);
        } else if ("issuingCountry".equals(field) && data.getIssuingCountry() == null) {
            data.setIssuingCountry(value);
        } else if ("dateOfBirth".equals(field) && data.getDateOfBirth() == null) {
            data.setDateOfBirth(value);
        } else if ("expiryDate".equals(field) && data.getExpiryDate() == null) {
            data.setExpiryDate(value);
        } else if ("issueDate".equals(field) && data.getIssueDate() == null) {
            data.setIssueDate(value);
        } else if ("gender".equals(field) && data.getGender() == null) {
            data.setGender(value);
        } else {
            return;
        }
        data.getFieldConfidences().put(field, confidence);
        data.getFieldSources().put(field, "VISUAL_OCR_LINE");
    }

    private static OcrTextBlock findValueBlockForLabel(List<OcrTextBlock> blocks, int labelIdx) {
        OcrTextBlock label = blocks.get(labelIdx);
        double[] lBox = toRect(label.getBoundingBox());
        if (lBox == null) {
            return (labelIdx + 1 < blocks.size()) ? blocks.get(labelIdx + 1) : null;
        }

        double lx1 = lBox[0], ly1 = lBox[1], lx2 = lBox[2], ly2 = lBox[3];
        double maxGap = Math.max(40.0, (ly2 - ly1) * 2.5);

        OcrTextBlock best = null;
        double bestScore = Double.MAX_VALUE;

        for (int j = 0; j < blocks.size(); j++) {
            if (j == labelIdx) {
                continue;
            }
            OcrTextBlock cand = blocks.get(j);
            double[] cBox = toRect(cand.getBoundingBox());
            if (cBox == null) {
                continue;
            }
            double cx1 = cBox[0], cy1 = cBox[1], cx2 = cBox[2];
            if (cy1 < ly1 + 2.0) {
                continue;
            }
            double vGap = cy1 - ly2;
            if (vGap > maxGap) {
                continue;
            }
            double xDiff = Math.abs(cx1 - lx1);
            double xOverlap = Math.min(lx2, cx2) - Math.max(lx1, cx1);
            if (xDiff > 50.0 && xOverlap <= 10.0) {
                continue;
            }

            double score = Math.max(0.0, vGap) + (xDiff * 0.1);
            if (score < bestScore) {
                bestScore = score;
                best = cand;
            }
        }
        return best;
    }

    private static double[] toRect(List<List<Double>> box) {
        if (box == null || box.size() < 2) {
            return null;
        }
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (List<Double> pt : box) {
            if (pt == null || pt.size() < 2) {
                return null;
            }
            double x = pt.get(0);
            double y = pt.get(1);
            if (x < minX) minX = x;
            if (y < minY) minY = y;
            if (x > maxX) maxX = x;
            if (y > maxY) maxY = y;
        }
        return new double[]{minX, minY, maxX, maxY};
    }

    private static boolean matchesAny(String upper, String... keywords) {
        for (String kw : keywords) {
            if (upper.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isInvalidVisualName(String text, OcrTextBlock valueBlock, OcrTextBlock labelBlock) {
        if (text == null || text.trim().isEmpty()) {
            return true;
        }
        String norm = NameNormalizer.normalize(text);
        if (norm == null) {
            return true;
        }
        // Reject ISO 3166 alpha-3 country codes (e.g. KOR, AUT, MYS) read from Country Code / Nationality fields
        if (NationalityNormalizer.isIso3166Alpha3(norm)) {
            return true;
        }
        // Reject candidates whose short side (glyph thickness) is vastly larger than the label (e.g. watermark 'IAO')
        if (valueBlock != null && labelBlock != null) {
            double[] vRect = toRect(valueBlock.getBoundingBox());
            double[] lRect = toRect(labelBlock.getBoundingBox());
            if (vRect != null && lRect != null) {
                double vShort = Math.min(vRect[2] - vRect[0], vRect[3] - vRect[1]);
                double lShort = Math.min(lRect[2] - lRect[0], lRect[3] - lRect[1]);
                if (lShort > 2.0 && vShort > 2.5 * lShort) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isLabelLike(String text) {
        if (text == null || text.trim().isEmpty()) {
            return true;
        }
        String u = text.toUpperCase(Locale.ENGLISH);
        String withoutConnectors = u.replace("A/L", "").replace("A/P", "");
        if (withoutConnectors.contains("/") || u.matches(".*\\d.*")) {
            return true;
        }
        return matchesAny(u,
                "SURNAME", "FAMILIENNAME", "GIVEN", "VORNAME", "VOMAME", "PRENOM",
                "DATE", "BIRTH", "GEBURT", "EXPIR", "ISSUE", "AUSSTELL",
                "NATIONALITY", "STAATSANGE", "CITIZENSHIP", "NATIO",
                "AUTHORITY", "BEHORDE", "PASSPORT", "SEX", "GENDER", "SIGNATURE", "PLACE");
    }

    public static java.util.Set<OcrTextBlock> findExcludedAliasBlocks(List<OcrTextBlock> blocks) {
        java.util.Set<OcrTextBlock> excluded = new java.util.HashSet<OcrTextBlock>();
        if (blocks == null || blocks.isEmpty()) {
            return excluded;
        }
        for (int i = 0; i < blocks.size(); i++) {
            OcrTextBlock b = blocks.get(i);
            String u = b.getText() != null ? b.getText().trim().toUpperCase(Locale.ENGLISH) : "";
            String compact = u.replaceAll("[^A-Z]", "");
            if (compact.contains("ALSOKNOWNAS") || compact.contains("ASOKNOWNAS")) {
                excluded.add(b);
                OcrTextBlock val = findValueBlockForLabel(blocks, i);
                if (val != null) {
                    excluded.add(val);
                }
            }
        }
        return excluded;
    }

    private static boolean isCombinedSurnameGivenLabel(String upper) {
        String rnToM = upper.replace("RN", "M");
        boolean hasSurname = upper.contains("SURNAME") || rnToM.contains("SUMAME");
        boolean hasGiven = upper.contains("GIVEN") || upper.contains("PRENOM") || upper.contains("VORNAM") || upper.contains("VOMAM");
        return hasSurname && hasGiven;
    }

    private static OcrTextBlock findCombinedNameValueBlock(
            List<OcrTextBlock> blocks, int labelIdx, java.util.Set<OcrTextBlock> excludedAlias) {
        for (int j = labelIdx + 1; j < Math.min(blocks.size(), labelIdx + 4); j++) {
            OcrTextBlock cand = blocks.get(j);
            if (excludedAlias.contains(cand) || cand.getText() == null) {
                continue;
            }
            String t = cand.getText().trim();
            if (t.isEmpty() || isLabelLike(t)) {
                continue;
            }
            if (t.contains(",")) {
                return cand;
            }
            // Skip single stray misread characters (e.g. Chinese chars misread as "M")
            String letters = t.replaceAll("[^A-Za-z]", "");
            if (letters.length() >= 2) {
                return cand;
            }
        }
        return findValueBlockForLabel(blocks, labelIdx);
    }

    private static boolean matchesFuzzyDateLabel(String upper, String target) {
        String cleaned = upper.replaceAll("^[^A-Z]+", "").replaceAll("[^A-Z\\s]", " ").replaceAll("\\s+", " ").trim();
        if (cleaned.isEmpty()) {
            return false;
        }
        String cand = cleaned.replace(" ", "");
        String tgt = target.replace(" ", "");
        if (Math.abs(cand.length() - tgt.length()) > 2) {
            // Also check prefix (e.g. "DATC OF CXPI" vs "DATE OF EXPIRY")
            if (cand.length() >= tgt.length() - 2 && cand.length() <= tgt.length()) {
                return levenshteinDist(cand, tgt.substring(0, Math.min(tgt.length(), cand.length()))) <= 2;
            }
            return false;
        }
        return levenshteinDist(cand, tgt) <= 2;
    }

    private static int levenshteinDist(String a, String b) {
        int m = a.length(), n = b.length();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) prev[j] = j;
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

    private static boolean isFullNameLabel(String upper) {
        if (upper == null) {
            return false;
        }
        String norm = upper.trim().replaceAll("\\s+", " ");
        String rnToM = norm.replace("RN", "M");
        // Never confuse with Surname / Given names / First / Last / Middle name
        if (norm.contains("SURNAME") || rnToM.contains("SUMAME")
                || norm.contains("FAMILIENNAME")
                || norm.contains("GIVEN") || norm.contains("FIRST")
                || norm.contains("LAST") || norm.contains("MIDDLE")
                || norm.contains("VORNAM") || norm.contains("VOMAM")
                || norm.contains("PRENOM")) {
            return false;
        }
        return norm.equals("NAMA/NAME")
                || norm.equals("NAMA / NAME")
                || norm.equals("NAMA")
                || norm.equals("NAME")
                || norm.equals("FULL NAME")
                || norm.contains("NAMA/NAME")
                || norm.contains("FULL NAME");
    }

    private static String normalizePrintedFullName(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ENGLISH);
        return cleaned.isEmpty() ? null : cleaned;
    }

    private static String normalizeGender(String raw) {
        if (raw == null) {
            return null;
        }
        String u = raw.trim().toUpperCase(Locale.ENGLISH);
        if ("M".equals(u) || "MALE".equals(u) || "L-M".equals(u) || "L/M".equals(u)) {
            return "M";
        }
        if ("F".equals(u) || "FEMALE".equals(u) || "P-F".equals(u) || "P/F".equals(u)) {
            return "F";
        }
        return null;
    }
}
