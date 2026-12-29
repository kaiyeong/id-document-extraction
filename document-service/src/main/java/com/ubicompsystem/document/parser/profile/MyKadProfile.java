package com.ubicompsystem.document.parser.profile;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.MrzCandidate;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.normalizer.DateNormalizer;
import com.ubicompsystem.document.normalizer.NameNormalizer;
import com.ubicompsystem.document.parser.MrzParseResult;
import com.ubicompsystem.document.parser.ParsedDocumentData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class MyKadProfile implements NationalIdProfile {

    public static final String PROFILE_ID = "MYS_MYKAD";
    private static final Pattern MYKAD_HYPHEN_PATTERN = Pattern.compile("\\b(\\d{6})-(\\d{2})-(\\d{4})\\b");
    private static final Pattern MYKAD_COMPACT_PATTERN = Pattern.compile("\\b(\\d{6})(\\d{2})(\\d{4})\\b");

    private final ServiceConfig config;

    public MyKadProfile() {
        this(new ServiceConfig());
    }

    @Autowired
    public MyKadProfile(ServiceConfig config) {
        this.config = config != null ? config : new ServiceConfig();
    }

    @Override
    public String getProfileId() {
        return PROFILE_ID;
    }

    @Override
    public DocumentType getDocumentType() {
        return DocumentType.MYKAD;
    }

    @Override
    public String getIssuingCountry() {
        return "MYS";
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
        boolean hasMyKadKeyword = false;
        boolean hasMalaysia = false;
        boolean hasIcPattern = false;

        if (textBlocks != null) {
            for (OcrTextBlock block : textBlocks) {
                String upper = block.getText() != null ? block.getText().toUpperCase(Locale.ENGLISH) : "";
                if (upper.contains("MYKAD") || upper.contains("KAD PENGENALAN")) {
                    hasMyKadKeyword = true;
                }
                if (upper.contains("MALAYSIA") || upper.contains("WARGANEGARA")) {
                    hasMalaysia = true;
                }
                if (MYKAD_HYPHEN_PATTERN.matcher(upper).find()) {
                    hasIcPattern = true;
                }
            }
        }

        if (hasMyKadKeyword) {
            score += 0.45;
            signals.add("KEYWORD_MYKAD");
        }
        if (hasMalaysia) {
            score += 0.20;
            signals.add("KEYWORD_MALAYSIA");
        }
        if (hasIcPattern) {
            score += 0.40;
            signals.add("PATTERN_MYKAD_IC");
        }

        return new ProfileMatchScore(PROFILE_ID, DocumentType.MYKAD, "MYS", score, true, signals);
    }

    @Override
    public ParsedDocumentData parse(List<OcrTextBlock> textBlocks) {
        ParsedDocumentData data = new ParsedDocumentData();
        data.setDocumentType(DocumentType.MYKAD.name());
        data.setIssuingCountry("MYS");

        if (textBlocks == null || textBlocks.isEmpty()) {
            data.getValidationErrors().add("No OCR text blocks available for MyKad parsing.");
            data.getReasons().add("MISSING_REQUIRED_FIELD");
            return data;
        }

        int icIndex = -1;
        String icDigits = null;
        double icConfidence = 0.0;
        boolean icDateValid = false;
        String icDerivedGender = null;

        for (int i = 0; i < textBlocks.size(); i++) {
            OcrTextBlock block = textBlocks.get(i);
            String text = block.getText() != null ? block.getText().trim() : "";
            Matcher m = MYKAD_HYPHEN_PATTERN.matcher(text);
            if (!m.find()) {
                m = MYKAD_COMPACT_PATTERN.matcher(text.replaceAll("\\s+", ""));
                if (!m.find()) {
                    continue;
                }
            }
            String yymmdd = m.group(1);
            String pb = m.group(2);
            String tail = m.group(3);
            icDigits = yymmdd + pb + tail;
            data.setDocumentNumber(yymmdd + "-" + pb + "-" + tail);
            icConfidence = block.getConfidence();
            icIndex = i;

            int lastDigit = Character.digit(tail.charAt(3), 10);
            icDerivedGender = (lastDigit % 2 == 1) ? "M" : "F";

            // Derive and validate DOB from YYMMDD (never repair an invalid date by guessing)
            String derivedDob = DateNormalizer.normalizeMrzBirthDate(yymmdd);
            if (derivedDob != null) {
                icDateValid = true;
                data.setDateOfBirth(derivedDob);
                data.getFieldConfidences().put("documentNumber", icConfidence);
                data.getFieldSources().put("documentNumber", "MYKAD_OCR_LINE");
                data.getFieldConfidences().put("dateOfBirth", icConfidence);
                data.getFieldSources().put("dateOfBirth", "DERIVED_FROM_MYKAD_IC");
                data.setGender(icDerivedGender);
                data.getFieldConfidences().put("gender", icConfidence);
                data.getFieldSources().put("gender", "DERIVED_FROM_MYKAD_IC");
            } else {
                icDateValid = false;
                data.getValidationErrors().add("MyKad IC YYMMDD prefix does not form a valid date.");
                data.getReasons().add("IC_DATE_INVALID");
                data.setManualVerificationRequired(true);
                double penalized = Math.min(0.50, icConfidence * 0.50);
                data.getFieldConfidences().put("documentNumber", penalized);
                data.getFieldSources().put("documentNumber", "MYKAD_OCR_LINE_INVALID_DATE");
                // Do not present gender derived from an invalid IC as high confidence
                data.setGender(icDerivedGender);
                data.getFieldConfidences().put("gender", penalized);
                data.getFieldSources().put("gender", "DERIVED_FROM_INVALID_MYKAD_IC");
            }

            // Check place-of-birth code plausibility
            int pbCode = Integer.parseInt(pb);
            if (!isPlausiblePbCode(pbCode)) {
                data.getWarnings().add("MyKad place-of-birth code '" + pb + "' is outside standard Malaysian ranges.");
                data.getReasons().add("MYKAD_PB_CODE_IMPLAUSIBLE");
                data.setManualVerificationRequired(true);
            }
            break;
        }

        // Extract nationality/citizenship and gender cross-check from all lines
        for (int i = 0; i < textBlocks.size(); i++) {
            OcrTextBlock block = textBlocks.get(i);
            String raw = block.getText() != null ? block.getText().trim() : "";
            String upper = raw.toUpperCase(Locale.ENGLISH);

            if (upper.contains("WARGANEGARA") && !upper.contains("BUKAN WARGANEGARA")) {
                data.setNationality("MYS");
                data.getFieldConfidences().put("nationality", block.getConfidence());
                data.getFieldSources().put("nationality", "MYKAD_CITIZENSHIP_LABEL");
            } else if (upper.contains("BUKAN WARGANEGARA")) {
                data.setNationality(null);
                data.getWarnings().add("MyKad displays non-citizen label ('BUKAN WARGANEGARA'); nationality could not be determined.");
                data.getReasons().add("NATIONALITY_NOT_DETERMINED");
                data.setManualVerificationRequired(true);
            }

            // Cross-check explicit gender label if present (LELAKI / PEREMPUAN)
            String labelGender = null;
            if ("LELAKI".equals(upper) || upper.endsWith(" LELAKI")) {
                labelGender = "M";
            } else if ("PEREMPUAN".equals(upper) || upper.endsWith(" PEREMPUAN")) {
                labelGender = "F";
            }

            if (labelGender != null) {
                double labelConf = block.getConfidence();
                if (icDerivedGender != null && !icDateValid) {
                    // When IC date is invalid, prefer printed gender label over invalid IC parity
                    data.setGender(labelGender);
                    data.getFieldConfidences().put("gender", Math.min(0.60, labelConf));
                    data.getFieldSources().put("gender", "MYKAD_OCR_LINE");
                } else if (icDerivedGender != null && !labelGender.equals(icDerivedGender)) {
                    boolean preferPrinted = "PRINTED_LABEL".equalsIgnoreCase(config.getMyKadGenderConflictPrefer());
                    String selectedSource = preferPrinted ? "PRINTED_LABEL" : "IC_PARITY";
                    String selectedValue = preferPrinted ? labelGender : icDerivedGender;

                    Map<String, Object> disc = new LinkedHashMap<String, Object>();
                    disc.put("field", "gender");
                    List<Map<String, Object>> sources = new ArrayList<Map<String, Object>>();
                    Map<String, Object> icSource = new LinkedHashMap<String, Object>();
                    icSource.put("name", "IC_PARITY");
                    icSource.put("value", icDerivedGender);
                    sources.add(icSource);
                    Map<String, Object> labelSource = new LinkedHashMap<String, Object>();
                    labelSource.put("name", "PRINTED_LABEL");
                    labelSource.put("value", labelGender);
                    sources.add(labelSource);
                    disc.put("sources", sources);
                    disc.put("selectedSource", selectedSource);
                    disc.put("selectedValue", selectedValue);
                    data.getDiscrepancies().add(disc);

                    double conflictConf = Math.min(0.60, Math.min(icConfidence, labelConf) * 0.70);
                    data.setGender(selectedValue);
                    data.getFieldConfidences().put("gender", conflictConf);
                    data.getFieldSources().put("gender", "RECONCILED_CONFLICT_" + selectedSource);
                    data.getWarnings().add("MyKad gender label (" + labelGender + ") conflicts with IC last-digit parity (" + icDerivedGender + ").");
                    data.getReasons().add("GENDER_PARITY_CONFLICT");
                    data.setManualVerificationRequired(true);
                } else if (data.getGender() == null) {
                    data.setGender(labelGender);
                    data.getFieldConfidences().put("gender", labelConf);
                    data.getFieldSources().put("gender", "MYKAD_OCR_LINE");
                }
            }
        }

        // Collect all name lines between the IC number and the address in reading order,
        // then collect address lines. Flag ambiguity if the boundary is unclear.
        if (icIndex >= 0) {
            OcrTextBlock icBlock = textBlocks.get(icIndex);
            boolean icHasBox = hasValidBox(icBlock);
            double icCenterY = icHasBox ? avgY(icBlock) : 0.0;
            double icMinX = icHasBox ? minX(icBlock) : 0.0;
            double icHeight = icHasBox ? boxHeight(icBlock) : 0.0;
            double leftAlignTol = Math.max(25.0, icHeight * 2.5);

            List<OcrTextBlock> orderedAfterIc = collectOrderedBlocksAfterIc(textBlocks, icIndex);
            List<OcrTextBlock> nameBlocks = new ArrayList<OcrTextBlock>();
            List<OcrTextBlock> addressBlocks = new ArrayList<OcrTextBlock>();
            boolean inAddress = false;
            boolean sawClearAddress = false;
            boolean ambiguousBoundary = false;

            for (OcrTextBlock block : orderedAfterIc) {
                String raw = block.getText() != null ? block.getText().trim() : "";
                if (raw.isEmpty()) {
                    continue;
                }
                // Position filter in upright frame:
                // ignore text above the IC number or in the photo column on the right.
                if (icHasBox && hasValidBox(block)) {
                    if (avgY(block) <= icCenterY) {
                        continue;
                    }
                    if (Math.abs(minX(block) - icMinX) > leftAlignTol) {
                        continue;
                    }
                }
                String upper = raw.toUpperCase(Locale.ENGLISH);
                if (isMyKadBoilerplate(upper) || isMyKadTrailerLabel(upper)) {
                    continue;
                }

                if (!inAddress) {
                    if (isClearMyKadAddressLine(upper)) {
                        inAddress = true;
                        sawClearAddress = true;
                        addressBlocks.add(block);
                    } else if (isClearMyKadNameLine(upper)) {
                        nameBlocks.add(block);
                    } else {
                        // Neither clearly a name line nor clearly an address line
                        ambiguousBoundary = true;
                        addressBlocks.add(block);
                        inAddress = true;
                    }
                } else {
                    addressBlocks.add(block);
                }
            }

            // MyKad may be ACCEPTED only when the end of the name is certain:
            // - one name line followed directly by a recognised address line, OR
            // - several name lines clearly linked by BIN, BINTI, A/L or A/P,
            //   followed directly by a recognised address line.
            // Everything else is REVIEW_REQUIRED with MYKAD_NAME_ADDRESS_AMBIGUOUS.
            boolean hasNameConnector = containsMyKadNameConnector(nameBlocks);
            if (!sawClearAddress) {
                ambiguousBoundary = true;
            } else if (nameBlocks.size() >= 2 && !hasNameConnector) {
                ambiguousBoundary = true;
            }

            if (!nameBlocks.isEmpty()) {
                StringBuilder nameBuilder = new StringBuilder();
                double minNameConf = 1.0;
                for (OcrTextBlock nb : nameBlocks) {
                    String norm = NameNormalizer.normalize(nb.getText());
                    if (norm != null && !norm.isEmpty()) {
                        if (nameBuilder.length() > 0) {
                            nameBuilder.append(' ');
                        }
                        nameBuilder.append(norm);
                        minNameConf = Math.min(minNameConf, nb.getConfidence());
                    }
                }
                if (nameBuilder.length() > 0) {
                    data.setFullName(nameBuilder.toString());
                    data.getFieldConfidences().put("fullName", minNameConf);
                    data.getFieldSources().put("fullName", "MYKAD_OCR_LINE");
                }
            }

            if (!addressBlocks.isEmpty()) {
                StringBuilder addressBuilder = new StringBuilder();
                double addressConfSum = 0.0;
                for (OcrTextBlock ab : addressBlocks) {
                    String raw = ab.getText().trim().toUpperCase(Locale.ENGLISH);
                    if (addressBuilder.length() > 0) {
                        addressBuilder.append(", ");
                    }
                    addressBuilder.append(raw);
                    addressConfSum += ab.getConfidence();
                }
                data.setAddress(addressBuilder.toString());
                data.getFieldConfidences().put("address", addressConfSum / addressBlocks.size());
                data.getFieldSources().put("address", "MYKAD_OCR_LINE");
            }

            // Approved policy: MyKad name is printed once and cannot be cross-checked,
            // so a MyKad is never ACCEPTED. Always return REVIEW_REQUIRED with NAME_NOT_CONFIRMED.
            data.getReasons().add("NAME_NOT_CONFIRMED");
            data.getWarnings().add("MyKad name is printed once and cannot be cross-checked; manual verification required.");
            data.setManualVerificationRequired(true);

            if (ambiguousBoundary) {
                data.getReasons().add("MYKAD_NAME_ADDRESS_AMBIGUOUS");
                data.getWarnings().add("Unclear boundary between MyKad name and address lines; manual verification required.");
                data.setManualVerificationRequired(true);
            }
        }

        if (icDigits == null) {
            data.getValidationErrors().add("MyKad IC number not found.");
            data.getReasons().add("MISSING_REQUIRED_FIELD");
        }
        return data;
    }

    private static List<OcrTextBlock> collectOrderedBlocksAfterIc(List<OcrTextBlock> all, int icIndex) {
        List<OcrTextBlock> after = new ArrayList<OcrTextBlock>();
        for (int i = icIndex + 1; i < all.size(); i++) {
            after.add(all.get(i));
        }
        boolean allHaveBoxes = !after.isEmpty();
        for (OcrTextBlock tb : after) {
            if (tb.getBoundingBox() == null || tb.getBoundingBox().size() < 2) {
                allHaveBoxes = false;
                break;
            }
        }
        if (allHaveBoxes) {
            java.util.Collections.sort(after, new java.util.Comparator<OcrTextBlock>() {
                @Override
                public int compare(OcrTextBlock a, OcrTextBlock b) {
                    double ya = avgY(a);
                    double yb = avgY(b);
                    if (Math.abs(ya - yb) > 8.0) {
                        return Double.compare(ya, yb);
                    }
                    return Double.compare(minX(a), minX(b));
                }
            });
        }
        return after;
    }

    private static boolean hasValidBox(OcrTextBlock tb) {
        return tb != null && tb.getBoundingBox() != null && tb.getBoundingBox().size() >= 2;
    }

    private static double boxHeight(OcrTextBlock tb) {
        double minY = Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (List<Double> pt : tb.getBoundingBox()) {
            double y = pt.get(1);
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
        }
        return Math.max(1.0, maxY - minY);
    }

    private static double avgY(OcrTextBlock tb) {
        double sum = 0.0;
        for (List<Double> pt : tb.getBoundingBox()) {
            sum += pt.get(1);
        }
        return sum / tb.getBoundingBox().size();
    }

    private static double minX(OcrTextBlock tb) {
        double min = Double.MAX_VALUE;
        for (List<Double> pt : tb.getBoundingBox()) {
            if (pt.get(0) < min) {
                min = pt.get(0);
            }
        }
        return min;
    }

    private static boolean isMyKadTrailerLabel(String upper) {
        return "LELAKI".equals(upper)
                || "PEREMPUAN".equals(upper)
                || "ISLAM".equals(upper)
                || "BUDDHA".equals(upper)
                || "KRISTIAN".equals(upper)
                || "HINDU".equals(upper);
    }

    private static final Pattern MYKAD_ADDRESS_WORD_PATTERN = Pattern.compile(
            "\\b(NO\\.?|LOT|BLK\\.?|BLOK|UNIT|JLN\\.?|JALAN|LRG\\.?|LORONG|"
                    + "TMN\\.?|TAMAN|KG\\.?|KAMPUNG|APT\\.?|APARTMENT|CONDO|CONDOMINIUM|"
                    + "FLAT|LEVEL|LVL|TINGKAT|TKT\\.?|PETI\\s+SURAT|PERSIARAN|LEBUH|"
                    + "SECTION|SEKSYEN|BANDAR|BDR\\.?|GDW|P/S)\\b"
    );
    private static final String[] MYKAD_ADDRESS_COMPACT_KEYWORDS = new String[]{
            "KAMPUNG", "TAMAN", "LORONG", "JALAN", "APARTMENT", "CONDOMINIUM",
            "TINGKAT", "PETISURAT", "PERSIARAN", "LEBUH", "SEKSYEN", "SECTION", "BANDAR",
            "SELANGOR", "KUALALUMPUR", "JOHOR", "PENANG", "PULAUPINANG", "PERAK",
            "KEDAH", "KELANTAN", "TERENGGANU", "PAHANG", "NEGERISEMBILAN", "MELAKA",
            "SABAH", "SARAWAK", "PUTRAJAYA", "LABUAN", "PERLIS",
            "PENAMPANG", "KOTAKINABALU", "SANDAKAN", "TAWAU", "KUCHING", "MIRI",
            "IPOH", "PETALING", "SUBANG", "SHAHALAM", "KAJANG", "KLANG", "CHERAS"
    };
    private static final Pattern MYKAD_NAME_CONNECTOR_PATTERN = Pattern.compile("\\b(BIN|BINTI|A/L|A/P)\\b");
    private static final Pattern MYKAD_POSTCODE_PATTERN = Pattern.compile("\\b\\d{5}\\b");
    private static final Pattern MYKAD_NAME_ALLOWED_PATTERN = Pattern.compile("^[A-Z\\s'@\\-\\./]+$");

    private static boolean containsMyKadNameConnector(List<OcrTextBlock> nameBlocks) {
        StringBuilder joined = new StringBuilder();
        for (OcrTextBlock nb : nameBlocks) {
            if (nb.getText() != null) {
                if (joined.length() > 0) joined.append(' ');
                joined.append(nb.getText().trim().toUpperCase(Locale.ENGLISH));
            }
        }
        return MYKAD_NAME_CONNECTOR_PATTERN.matcher(joined.toString()).find();
    }

    private static boolean isClearMyKadAddressLine(String upper) {
        if (upper.matches("^\\d+.*")) {
            return true;
        }
        if (MYKAD_POSTCODE_PATTERN.matcher(upper).find()) {
            return true;
        }
        if (MYKAD_ADDRESS_WORD_PATTERN.matcher(upper).find()) {
            return true;
        }
        // Check compact (space-stripped) form so lost spaces like GDWKAMPUNGCONTOH still match
        String compact = upper.replaceAll("\\s+", "");
        for (String kw : MYKAD_ADDRESS_COMPACT_KEYWORDS) {
            if (compact.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isClearMyKadNameLine(String upper) {
        if (!MYKAD_NAME_ALLOWED_PATTERN.matcher(upper).matches()) {
            return false;
        }
        // Only allow '/' inside standard Malaysian name connectors A/L or A/P
        String withoutConnectors = upper.replace("A/L", "").replace("A/P", "");
        return !withoutConnectors.contains("/");
    }

    public static boolean isPlausiblePbCode(int pb) {
        return (pb >= 1 && pb <= 16) || (pb >= 21 && pb <= 59) || (pb >= 60 && pb <= 99);
    }

    private static boolean isMyKadBoilerplate(String upper) {
        return upper.contains("KAD PENGENALAN")
                || upper.contains("MALAYSIA")
                || upper.contains("MYKAD")
                || upper.contains("IDENTITY CARD")
                || upper.contains("WARGANEGARA");
    }
}
