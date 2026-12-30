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

        for (int i = 0; i < blocks.size(); i++) {
            OcrTextBlock block = blocks.get(i);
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

            // Handle "LABEL" followed by value spatially below it (or next block if no bounding box)
            OcrTextBlock valueBlock = findValueBlockForLabel(blocks, i);
            String nextVal = (valueBlock != null && valueBlock.getText() != null)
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
                } else if (matchesAny(upper, "DATE OF BIRTH", "DATE-OF BIRTH", "GEBURTSDATUM")) {
                    String isoDate = DateNormalizer.normalizeVisualDate(nextVal);
                    if (isoDate != null) {
                        setFieldIfAbsent(data, "dateOfBirth", isoDate, nextConf);
                    }
                } else if (matchesAny(upper, "DATE OF EXPIRY", "DATE OF EXPIR", "DARE OT EXPIR", "GULTIG BIS", "GOLTIG BIS")) {
                    String isoDate = DateNormalizer.normalizeVisualDate(nextVal);
                    if (isoDate != null) {
                        setFieldIfAbsent(data, "expiryDate", isoDate, nextConf);
                    }
                } else if (matchesAny(upper, "DATE OF ISSUE", "DATE OFISSUE", "AUSSTELLUNGSDATUM", "TARIKH DIKELUARKAN")) {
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
