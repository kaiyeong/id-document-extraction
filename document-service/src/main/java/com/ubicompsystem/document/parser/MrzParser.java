package com.ubicompsystem.document.parser;

import com.ubicompsystem.document.model.MrzCandidate;
import com.ubicompsystem.document.normalizer.DateNormalizer;
import com.ubicompsystem.document.normalizer.DocumentNumberNormalizer;
import com.ubicompsystem.document.normalizer.NameNormalizer;
import com.ubicompsystem.document.normalizer.NationalityNormalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class MrzParser {

    private static final int[] WEIGHTS = {7, 3, 1};
    private static final Pattern TD3_LINE2_PREFIX_PATTERN = Pattern.compile(
            "^[A-Z0-9<]{9}[0-9OIBSGZL][A-Z0-9<]{3}[0-9OIBSGZL]{6}[0-9OIBSGZL][MFX<][0-9OIBSGZL]{6}[0-9OIBSGZL].*"
    );

    public static boolean matchesTd3Line2Structure(String cleaned) {
        return cleaned != null && cleaned.length() >= 28 && TD3_LINE2_PREFIX_PATTERN.matcher(cleaned).matches();
    }

    public MrzParseResult parse(List<MrzCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }

        // Sort top-to-bottom by Y coordinate if bounding boxes are present
        List<MrzCandidate> ordered = new ArrayList<MrzCandidate>(candidates);
        Collections.sort(ordered, new Comparator<MrzCandidate>() {
            @Override
            public int compare(MrzCandidate a, MrzCandidate b) {
                return Double.compare(topY(a), topY(b));
            }
        });

        List<String> cleanedLines = new ArrayList<String>(ordered.size());
        List<MrzCandidate> validCandidates = new ArrayList<MrzCandidate>(ordered.size());
        for (MrzCandidate c : ordered) {
            if (c.getText() != null) {
                cleanedLines.add(cleanLine(c.getText()));
                validCandidates.add(c);
            }
        }
        if (cleanedLines.isEmpty()) {
            return null;
        }

        // Only try TD1 when there are 3 lines all in TD1 length range (26..34) and NOT a TD3 line 2
        if (cleanedLines.size() == 3 && allBetween(cleanedLines, 26, 34)
                && !anyMatchesTd3Line2(cleanedLines)) {
            double td1Conf = averageConfidence(validCandidates);
            MrzParseResult td1 = tryParseTd1(cleanedLines, td1Conf);
            if (td1 != null) {
                return td1;
            }
        }

        // Select TD3 pair by structure (never blindly taking the first two candidates)
        int bestLine2Idx = selectBestTd3Line2Index(cleanedLines, validCandidates);
        if (bestLine2Idx >= 0) {
            String l2 = cleanedLines.get(bestLine2Idx);
            MrzCandidate l2Cand = validCandidates.get(bestLine2Idx);
            int bestLine1Idx = selectBestTd3Line1Index(bestLine2Idx, cleanedLines, validCandidates);
            if (bestLine1Idx >= 0) {
                String l1 = cleanedLines.get(bestLine1Idx);
                MrzCandidate l1Cand = validCandidates.get(bestLine1Idx);
                double avgConf = 0.5 * (l1Cand.getConfidence() + l2Cand.getConfidence());
                MrzParseResult parsed = tryParseTd3(l1, l2, avgConf);
                if (parsed != null && l1Cand.isRefineMismatch()) {
                    parsed.setLine1RefineMismatch(true);
                    parsed.getWarnings().add("MRZ line 1 second recognition pass disagreed with first pass; kept first reading.");
                }
                return parsed;
            }
            return tryParseTd3Line2Only(l2, l2Cand.getConfidence());
        }

        if (cleanedLines.size() >= 2) {
            String l1 = cleanedLines.get(0);
            String l2 = cleanedLines.get(1);
            double avgConf = 0.5 * (validCandidates.get(0).getConfidence() + validCandidates.get(1).getConfidence());
            if (l1.length() >= 33 && l1.length() <= 38 && l2.length() >= 33 && l2.length() <= 38) {
                MrzParseResult td2 = tryParseTd2(l1, l2, avgConf);
                if (td2 != null) {
                    return td2;
                }
            }
            return tryParseTd3(l1, l2, avgConf);
        }

        return null;
    }

    private int selectBestTd3Line2Index(List<String> cleanedLines, List<MrzCandidate> candidates) {
        int bestIdx = -1;
        int bestScore = Integer.MIN_VALUE;
        double bestConf = -1.0;
        for (int i = 0; i < cleanedLines.size(); i++) {
            String s = cleanedLines.get(i);
            if (!matchesTd3Line2Structure(s)) {
                continue;
            }
            int score = 0;
            // Bonus for matching check digits in positions 9, 19, 27
            if (verifyCheckDigit(s.substring(0, 9), correctNumericChar(s.charAt(9)))) score += 20;
            if (verifyCheckDigit(correctNumeric(s.substring(13, 19)), correctNumericChar(s.charAt(19)))) score += 20;
            if (verifyCheckDigit(correctNumeric(s.substring(21, 27)), correctNumericChar(s.charAt(27)))) score += 20;
            if (s.length() == 44) score += 10;
            else if (s.length() >= 30 && s.length() < 44 && s.contains("<")) score += 5;
            double conf = candidates.get(i).getConfidence();
            if (score > bestScore || (score == bestScore && conf > bestConf)) {
                bestScore = score;
                bestConf = conf;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    private int selectBestTd3Line1Index(int line2Idx, List<String> cleanedLines, List<MrzCandidate> candidates) {
        int bestIdx = -1;
        int bestScore = Integer.MIN_VALUE;
        double l2Y = topY(candidates.get(line2Idx));
        boolean hasBoxes = l2Y > 0.0;
        for (int i = 0; i < cleanedLines.size(); i++) {
            if (i == line2Idx) {
                continue;
            }
            String s = cleanedLines.get(i);
            if (s.length() < 12 || !s.startsWith("P") || matchesTd3Line2Structure(s)) {
                continue;
            }
            int score = 0;
            if (s.contains("<<")) score += 30;
            else if (s.contains("<")) score += 15;
            if (s.length() == 44) score += 10;
            else if (s.length() >= 18) score += 5;
            if (hasBoxes) {
                double cY = topY(candidates.get(i));
                if (cY > 0.0 && cY < l2Y) {
                    score += 20;
                    if (l2Y - cY < 120.0) score += 10;
                }
            } else if (i < line2Idx) {
                score += 15;
            }
            if (score > bestScore) {
                bestScore = score;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    public MrzParseResult tryParseTd3Line2Only(String rawLine2, double conf) {
        MrzParseResult result = new MrzParseResult();
        result.setFormat("TD3");
        result.setAverageLineConfidence(conf);
        result.setLine1Missing(true);
        result.getRawLines().add(rawLine2);
        result.getWarnings().add("MRZ line 1 is missing; parsed TD3 line 2 fields only.");

        boolean normalized = false;
        String line2 = rawLine2;
        if (line2.length() < 44 && line2.length() >= 30 && line2.contains("<")) {
            line2 = padBeforeLastChar(line2, 44);
            normalized = true;
        }
        result.setFillersNormalized(normalized);

        if (line2.length() < 28) {
            result.setValid(false);
            result.setLengthMismatch(true);
            result.getWarnings().add("TD3 MRZ line 2 length mismatch (expected >= 28 chars).");
            return result;
        }

        boolean line2WrongLength = line2.length() != 44;
        if (line2WrongLength) {
            result.setLengthMismatch(true);
            result.getWarnings().add(
                    "TD3 MRZ line 2 length mismatch (got " + rawLine2.length()
                            + ", expected 44); skipped optional data and composite check digits."
            );
        }

        parseTd3Line2Fields(line2, line2WrongLength, result);
        // Line 1 is missing: never mark valid / ACCEPTED
        result.setValid(false);
        return result;
    }

    public MrzParseResult tryParseTd3(String rawLine1, String rawLine2, double avgConf) {
        MrzParseResult result = new MrzParseResult();
        result.setFormat("TD3");
        result.setAverageLineConfidence(avgConf);
        result.getRawLines().add(rawLine1);
        result.getRawLines().add(rawLine2);

        boolean normalized = false;
        boolean line1WrongLength = false;
        String line1 = rawLine1;
        if (line1.length() < 44 && line1.length() >= 18) {
            line1 = padRight(line1, 44);
            normalized = true;
        } else if (line1.length() > 44) {
            line1WrongLength = true;
            line1 = line1.substring(0, 44);
            result.setLengthMismatch(true);
            result.getWarnings().add(
                    "TD3 MRZ line 1 length mismatch (got " + rawLine1.length() + ", expected 44)."
            );
        }
        String line2 = rawLine2;
        if (line2.length() < 44 && line2.length() >= 30 && line2.contains("<")) {
            // Re-insert collapsed '<' fillers right before final composite check digit
            line2 = padBeforeLastChar(line2, 44);
            normalized = true;
        }
        result.setFillersNormalized(normalized);

        if (line2.length() < 28) {
            result.setValid(false);
            result.setLengthMismatch(true);
            result.getWarnings().add("TD3 MRZ line length mismatch (expected 44 chars per line).");
            return result;
        }

        boolean line2WrongLength = line2.length() != 44;
        if (line2WrongLength) {
            result.setLengthMismatch(true);
            result.getWarnings().add(
                    "TD3 MRZ line 2 length mismatch (got " + rawLine2.length()
                            + ", expected 44); skipped optional data and composite check digits."
            );
        }

        if (line1.length() == 44) {
            result.setDocumentCode(line1.substring(0, 2).replace("<", ""));
            String rawIssuing = line1.substring(2, 5);
            String corrIssuing = correctAlpha(rawIssuing);
            if (!rawIssuing.equalsIgnoreCase(corrIssuing)) {
                trackOcrCorrectedUnchecked(result, "issuingCountry", rawIssuing, corrIssuing);
            }
            result.setIssuingCountry(NationalityNormalizer.normalizeToIso3(corrIssuing));
            String rawNameCore = rawLine1.length() > 5 ? rawLine1.substring(5).replaceAll("<+$", "") : "";
            parseMrzName(line1.substring(5, 44), rawNameCore, result);
        } else {
            // Damaged line 1 must never stop line 2 from being parsed.
            line1WrongLength = true;
            result.setLine1Missing(true);
            result.getWarnings().add(
                    "TD3 MRZ line 1 is damaged or truncated (got " + rawLine1.length()
                            + " chars); parsed TD3 line 2 fields only."
            );
        }

        boolean allChecksOk = parseTd3Line2Fields(line2, line2WrongLength, result);
        result.setValid(!line1WrongLength && !line2WrongLength && !result.isNameSeparatorMissing() && allChecksOk);
        return result;
    }

    private boolean parseTd3Line2Fields(String line2, boolean line2WrongLength, MrzParseResult result) {
        String docNumRaw = line2.substring(0, 9);
        char docNumCheck = correctNumericChar(line2.charAt(9));
        String natRawOrig = line2.substring(10, 13);
        String natRaw = correctAlpha(natRawOrig);
        if (!natRawOrig.equalsIgnoreCase(natRaw)) {
            trackOcrCorrectedUnchecked(result, "nationality", natRawOrig, natRaw);
        }
        String dobRaw = correctNumeric(line2.substring(13, 19));
        char dobCheck = correctNumericChar(line2.charAt(19));
        String sexOrig = line2.substring(20, 21);
        String sexCorr = correctAlpha(sexOrig);
        if (!sexOrig.equalsIgnoreCase(sexCorr)) {
            trackOcrCorrectedUnchecked(result, "gender", sexOrig, sexCorr);
        }
        String sexRaw = normalizeSex(sexCorr);
        String expRaw = correctNumeric(line2.substring(21, 27));
        char expCheck = correctNumericChar(line2.charAt(27));

        boolean docOk = verifyCheckDigit(docNumRaw, docNumCheck);
        boolean dobOk = verifyCheckDigit(dobRaw, dobCheck);
        boolean expOk = verifyCheckDigit(expRaw, expCheck);

        result.getCheckDigits().put("documentNumber", docOk);
        result.getCheckDigits().put("dateOfBirth", dobOk);
        result.getCheckDigits().put("expiryDate", expOk);

        result.setDocumentNumber(DocumentNumberNormalizer.normalize(docNumRaw));
        result.setNationality(NationalityNormalizer.normalizeToIso3(natRaw));
        result.setDateOfBirth(DateNormalizer.normalizeMrzBirthDate(dobRaw));
        result.setGender(sexRaw);
        result.setExpiryDate(DateNormalizer.normalizeMrzExpiryDate(expRaw));

        if (!line2WrongLength) {
            String optRaw = line2.substring(28, 42);
            char optCheck = correctNumericChar(line2.charAt(42));
            char compCheck = correctNumericChar(line2.charAt(43));
            boolean optOk = isAllFillers(optRaw) && line2.charAt(42) == '<'
                    ? true
                    : verifyCheckDigit(optRaw, optCheck);
            String compositeInput = line2.substring(0, 10) + line2.substring(13, 20) + line2.substring(21, 43);
            boolean compOk = verifyCheckDigit(compositeInput, compCheck);

            result.getCheckDigits().put("optionalData", optOk);
            result.getCheckDigits().put("composite", compOk);

            String optClean = optRaw.replace("<", "").trim();
            result.setOptionalData(optClean.isEmpty() ? null : optClean);

            recordCheckDigitWarnings(result, docOk, dobOk, expOk, optOk, compOk);
            return docOk && dobOk && expOk && optOk && compOk;
        } else {
            recordCheckDigitWarnings(result, docOk, dobOk, expOk, true, true);
            return false;
        }
    }

    private static boolean allBetween(List<String> lines, int minLen, int maxLen) {
        for (String l : lines) {
            if (l.length() < minLen || l.length() > maxLen) {
                return false;
            }
        }
        return true;
    }

    private static boolean anyMatchesTd3Line2(List<String> lines) {
        for (String l : lines) {
            if (matchesTd3Line2Structure(l)) {
                return true;
            }
        }
        return false;
    }

    private static double averageConfidence(List<MrzCandidate> candidates) {
        double sum = 0.0;
        for (MrzCandidate c : candidates) {
            sum += c.getConfidence();
        }
        return candidates.isEmpty() ? 0.0 : sum / candidates.size();
    }

    public MrzParseResult tryParseTd1(List<String> lines, double avgConf) {
        String l1 = padRight(lines.get(0), 30);
        String l2 = padRight(lines.get(1), 30);
        String l3 = padRight(lines.get(2), 30);
        if (l1.length() != 30 || l2.length() != 30 || l3.length() != 30) {
            return null;
        }

        MrzParseResult result = new MrzParseResult();
        result.setFormat("TD1");
        result.setAverageLineConfidence(avgConf);
        result.getRawLines().add(lines.get(0));
        result.getRawLines().add(lines.get(1));
        result.getRawLines().add(lines.get(2));

        result.setDocumentCode(l1.substring(0, 2).replace("<", ""));
        result.setIssuingCountry(NationalityNormalizer.normalizeToIso3(correctAlpha(l1.substring(2, 5))));
        String docNumRaw = l1.substring(5, 14);
        char docCheck = correctNumericChar(l1.charAt(14));

        String dobRaw = correctNumeric(l2.substring(0, 6));
        char dobCheck = correctNumericChar(l2.charAt(6));
        String sexRaw = normalizeSex(correctAlpha(l2.substring(7, 8)));
        String expRaw = correctNumeric(l2.substring(8, 14));
        char expCheck = correctNumericChar(l2.charAt(14));
        String natRaw = correctAlpha(l2.substring(15, 18));
        char compCheck = correctNumericChar(l2.charAt(29));

        boolean docOk = verifyCheckDigit(docNumRaw, docCheck);
        boolean dobOk = verifyCheckDigit(dobRaw, dobCheck);
        boolean expOk = verifyCheckDigit(expRaw, expCheck);
        String compInput = l1.substring(5, 30) + l2.substring(0, 7) + l2.substring(8, 15) + l2.substring(18, 29);
        boolean compOk = verifyCheckDigit(compInput, compCheck);

        result.getCheckDigits().put("documentNumber", docOk);
        result.getCheckDigits().put("dateOfBirth", dobOk);
        result.getCheckDigits().put("expiryDate", expOk);
        result.getCheckDigits().put("composite", compOk);

        result.setDocumentNumber(DocumentNumberNormalizer.normalize(docNumRaw));
        result.setNationality(NationalityNormalizer.normalizeToIso3(natRaw));
        result.setDateOfBirth(DateNormalizer.normalizeMrzBirthDate(dobRaw));
        result.setGender(sexRaw);
        result.setExpiryDate(DateNormalizer.normalizeMrzExpiryDate(expRaw));
        parseMrzName(l3, l3.replaceAll("<+$", ""), result);

        result.setValid(docOk && dobOk && expOk && compOk);
        recordCheckDigitWarnings(result, docOk, dobOk, expOk, true, compOk);
        return result;
    }

    public MrzParseResult tryParseTd2(String rawLine1, String rawLine2, double avgConf) {
        String l1 = padRight(rawLine1, 36);
        String l2 = padRight(rawLine2, 36);
        if (l1.length() != 36 || l2.length() != 36) {
            return null;
        }

        MrzParseResult result = new MrzParseResult();
        result.setFormat("TD2");
        result.setAverageLineConfidence(avgConf);
        result.getRawLines().add(rawLine1);
        result.getRawLines().add(rawLine2);

        result.setDocumentCode(l1.substring(0, 2).replace("<", ""));
        result.setIssuingCountry(NationalityNormalizer.normalizeToIso3(correctAlpha(l1.substring(2, 5))));
        parseMrzName(l1.substring(5, 36), rawLine1.length() > 5 ? rawLine1.substring(5).replaceAll("<+$", "") : "", result);

        String docNumRaw = l2.substring(0, 9);
        char docCheck = correctNumericChar(l2.charAt(9));
        String natRaw = correctAlpha(l2.substring(10, 13));
        String dobRaw = correctNumeric(l2.substring(13, 19));
        char dobCheck = correctNumericChar(l2.charAt(19));
        String sexRaw = normalizeSex(correctAlpha(l2.substring(20, 21)));
        String expRaw = correctNumeric(l2.substring(21, 27));
        char expCheck = correctNumericChar(l2.charAt(27));
        char compCheck = correctNumericChar(l2.charAt(35));

        boolean docOk = verifyCheckDigit(docNumRaw, docCheck);
        boolean dobOk = verifyCheckDigit(dobRaw, dobCheck);
        boolean expOk = verifyCheckDigit(expRaw, expCheck);
        String compInput = l2.substring(0, 10) + l2.substring(13, 20) + l2.substring(21, 35);
        boolean compOk = verifyCheckDigit(compInput, compCheck);

        result.getCheckDigits().put("documentNumber", docOk);
        result.getCheckDigits().put("dateOfBirth", dobOk);
        result.getCheckDigits().put("expiryDate", expOk);
        result.getCheckDigits().put("composite", compOk);

        result.setDocumentNumber(DocumentNumberNormalizer.normalize(docNumRaw));
        result.setNationality(NationalityNormalizer.normalizeToIso3(natRaw));
        result.setDateOfBirth(DateNormalizer.normalizeMrzBirthDate(dobRaw));
        result.setGender(sexRaw);
        result.setExpiryDate(DateNormalizer.normalizeMrzExpiryDate(expRaw));

        result.setValid(docOk && dobOk && expOk && compOk);
        recordCheckDigitWarnings(result, docOk, dobOk, expOk, true, compOk);
        return result;
    }

    public static int computeCheckDigit(String input) {
        int sum = 0;
        for (int i = 0; i < input.length(); i++) {
            int val = charValue(input.charAt(i));
            sum += val * WEIGHTS[i % 3];
        }
        return sum % 10;
    }

    public static boolean verifyCheckDigit(String input, char expectedChar) {
        if (expectedChar < '0' || expectedChar > '9') {
            return false;
        }
        int expected = expectedChar - '0';
        return computeCheckDigit(input) == expected;
    }

    public static String correctNumeric(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            sb.append(correctNumericChar(raw.charAt(i)));
        }
        return sb.toString();
    }

    public static char correctNumericChar(char c) {
        switch (Character.toUpperCase(c)) {
            case 'O':
            case 'Q':
            case 'D':
                return '0';
            case 'I':
            case 'L':
                return '1';
            case 'Z':
                return '2';
            case 'S':
                return '5';
            case 'G':
                return '6';
            case 'B':
                return '8';
            default:
                return c;
        }
    }

    public static String correctAlpha(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = Character.toUpperCase(raw.charAt(i));
            switch (c) {
                case '0':
                    sb.append('O');
                    break;
                case '1':
                    sb.append('I');
                    break;
                case '2':
                    sb.append('Z');
                    break;
                case '5':
                    sb.append('S');
                    break;
                case '8':
                    sb.append('B');
                    break;
                default:
                    sb.append(c);
            }
        }
        return sb.toString();
    }

    private static void parseMrzName(String rawNameZone, String rawNameCore, MrzParseResult result) {
        if (!rawNameCore.contains("<<")) {
            if (rawNameCore.contains("<")) {
                // Single '<' inside the name core without '<<' (e.g. P<MYSTAN<JOHN<WEI<<<<<<):
                // the double-chevron separator was dropped by OCR. Never guess the split.
                String corrZone = correctAlpha(rawNameCore);
                if (!rawNameCore.equalsIgnoreCase(corrZone)) {
                    trackOcrCorrectedUnchecked(result, "rawNameZone", rawNameCore.replace("<", ""), corrZone.replace("<", ""));
                }
                String normZone = NameNormalizer.normalize(corrZone);
                result.setRawNameZone(normZone != null ? normZone.replaceAll("\\s+", "") : null);
                result.setNameSeparatorMissing(true);
                result.setLastName(null);
                result.setFirstName(null);
                result.setMiddleName(null);
                result.setFullName(null);
                result.getWarnings().add("MRZ name delimiter '<<' missing; surname/given name boundary could not be split.");
                return;
            }
            // No '<' inside core (e.g. genuine single-name P<MYSSUKARNO<<<<... OR merged P<MYSTANJOHNWEI<<<<<<).
            // Reconciliation requires visual-zone confirmation (same surname, no given name) before ACCEPTED.
            String corrSurname = correctAlpha(rawNameCore);
            if (!rawNameCore.equalsIgnoreCase(corrSurname)) {
                trackOcrCorrectedUnchecked(result, "lastName", rawNameCore, corrSurname);
            }
            String surname = NameNormalizer.normalize(corrSurname);
            result.setLastName(surname);
            result.setFirstName(null);
            result.setMiddleName(null);
            result.setFullName(surname);
            return;
        }

        String[] parts = rawNameZone.split("<<", 2);
        String corrSurname = correctAlpha(parts[0]);
        if (!parts[0].equalsIgnoreCase(corrSurname)) {
            trackOcrCorrectedUnchecked(result, "lastName", parts[0].replace("<", ""), corrSurname.replace("<", ""));
        }
        String surname = NameNormalizer.normalize(corrSurname);
        result.setLastName(surname);

        if (parts.length > 1) {
            String givenRaw = parts[1].replaceAll("<+$", "");
            String[] givenTokens = givenRaw.split("<+");
            List<String> cleanTokens = new ArrayList<String>();
            for (int idx = 0; idx < givenTokens.length; idx++) {
                String rawTok = givenTokens[idx];
                String corrTok = correctAlpha(rawTok);
                if (!rawTok.equalsIgnoreCase(corrTok)) {
                    trackOcrCorrectedUnchecked(result, idx == 0 ? "firstName" : "middleName", rawTok, corrTok);
                }
                String norm = NameNormalizer.normalize(corrTok);
                if (norm != null) {
                    cleanTokens.add(norm);
                }
            }
            if (!cleanTokens.isEmpty()) {
                result.setFirstName(cleanTokens.get(0));
                if (cleanTokens.size() > 1) {
                    StringBuilder mid = new StringBuilder();
                    for (int i = 1; i < cleanTokens.size(); i++) {
                        if (mid.length() > 0) {
                            mid.append(' ');
                        }
                        mid.append(cleanTokens.get(i));
                    }
                    result.setMiddleName(mid.toString());
                }
            }
        }

        result.setFullName(NameNormalizer.combineFullName(
                result.getFirstName(), result.getMiddleName(), result.getLastName()));
    }

    private static void trackOcrCorrectedUnchecked(
            MrzParseResult result, String fieldName, String originalValue, String correctedValue) {
        if (result.getOcrCorrectedUncheckedFields().add(fieldName)) {
            result.getOcrCorrections().put(fieldName, originalValue + "->" + correctedValue);
        }
    }

    private static void recordCheckDigitWarnings(
            MrzParseResult result,
            boolean docOk,
            boolean dobOk,
            boolean expOk,
            boolean optOk,
            boolean compOk) {
        if (!docOk) {
            result.getWarnings().add("MRZ document number check digit failed.");
        }
        if (!dobOk) {
            result.getWarnings().add("MRZ date of birth check digit failed.");
        }
        if (!expOk) {
            result.getWarnings().add("MRZ expiry date check digit failed.");
        }
        if (!optOk) {
            result.getWarnings().add("MRZ optional data check digit failed.");
        }
        if (!compOk) {
            result.getWarnings().add("MRZ composite check digit failed.");
        }
    }

    private static int charValue(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'A' && c <= 'Z') {
            return c - 'A' + 10;
        }
        if (c == '<') {
            return 0;
        }
        return 0;
    }

    private static String normalizeSex(String s) {
        if ("M".equals(s) || "F".equals(s)) {
            return s;
        }
        if ("<".equals(s) || "X".equals(s)) {
            return "X";
        }
        return null;
    }

    private static String cleanLine(String raw) {
        return raw.replaceAll("\\s+", "").toUpperCase();
    }

    private static boolean allAtLeast(List<String> lines, int minLen) {
        for (String l : lines) {
            if (l.length() < minLen) {
                return false;
            }
        }
        return true;
    }

    private static String padRight(String s, int targetLen) {
        if (s.length() >= targetLen) {
            return s;
        }
        StringBuilder sb = new StringBuilder(targetLen);
        sb.append(s);
        while (sb.length() < targetLen) {
            sb.append('<');
        }
        return sb.toString();
    }

    private static String padBeforeLastChar(String s, int targetLen) {
        if (s.length() >= targetLen || s.isEmpty()) {
            return s;
        }
        String prefix = s.substring(0, s.length() - 1);
        char last = s.charAt(s.length() - 1);
        StringBuilder sb = new StringBuilder(targetLen);
        sb.append(prefix);
        while (sb.length() < targetLen - 1) {
            sb.append('<');
        }
        sb.append(last);
        return sb.toString();
    }

    private static boolean isAllFillers(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) != '<') {
                return false;
            }
        }
        return true;
    }

    private static double topY(MrzCandidate c) {
        if (c.getBoundingBox() != null && !c.getBoundingBox().isEmpty() && !c.getBoundingBox().get(0).isEmpty()) {
            return c.getBoundingBox().get(0).get(1);
        }
        return 0.0;
    }
}
