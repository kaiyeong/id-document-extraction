package com.ubicompsystem.document.service;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.normalizer.DocumentNumberNormalizer;
import com.ubicompsystem.document.normalizer.NameNormalizer;
import com.ubicompsystem.document.normalizer.NationalityNormalizer;
import com.ubicompsystem.document.parser.MrzParseResult;
import com.ubicompsystem.document.parser.ParsedDocumentData;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class ProviderReconciliationService {

    private static final Set<String> CHECKSUM_COVERED_FIELDS = new HashSet<String>(
            Arrays.asList("documentNumber", "dateOfBirth", "expiryDate", "optionalData")
    );

    private final ServiceConfig config;

    @Autowired
    public ProviderReconciliationService(ServiceConfig config) {
        this.config = config;
    }

    public static class ReconciliationOutcome {
        private final ParsedDocumentData mergedData;
        private final List<Map<String, Object>> discrepancies = new ArrayList<Map<String, Object>>();

        public ReconciliationOutcome(ParsedDocumentData mergedData) {
            this.mergedData = mergedData;
        }

        public ParsedDocumentData getMergedData() {
            return mergedData;
        }

        public List<Map<String, Object>> getDiscrepancies() {
            return discrepancies;
        }
    }

    public ReconciliationOutcome reconcile(ParsedDocumentData visual, MrzParseResult mrz) {
        return reconcile(visual, mrz, null);
    }

    public ReconciliationOutcome reconcile(
            ParsedDocumentData visual,
            MrzParseResult mrz,
            List<OcrTextBlock> nonMrzBlocks) {
        ParsedDocumentData out = new ParsedDocumentData();
        out.setDocumentType(visual != null ? visual.getDocumentType() : "PASSPORT");
        if (visual != null) {
            out.setIssueDate(visual.getIssueDate());
            if (visual.getFieldConfidences().containsKey("issueDate")) {
                out.getFieldConfidences().put("issueDate", visual.getFieldConfidences().get("issueDate"));
                out.getFieldSources().put("issueDate", visual.getFieldSources().get("issueDate"));
            }
            out.setAddress(visual.getAddress());
            if (visual.getFieldConfidences().containsKey("address")) {
                out.getFieldConfidences().put("address", visual.getFieldConfidences().get("address"));
                out.getFieldSources().put("address", visual.getFieldSources().get("address"));
            }
            out.getWarnings().addAll(visual.getWarnings());
            out.getReasons().addAll(visual.getReasons());
        }

        ReconciliationOutcome outcome = new ReconciliationOutcome(out);
        if (mrz == null) {
            if (visual != null) {
                copyVisualFields(visual, out);
            }
            return outcome;
        }

        out.getWarnings().addAll(mrz.getWarnings());
        if (!mrz.isValid()) {
            out.setManualVerificationRequired(true);
        }

        double mrzConf = mrz.getAverageLineConfidence();
        boolean preferValidMrz = config.isPreferValidMrz() && mrz.isValid();

        out.setDocumentNumber(reconcileField(
                "documentNumber",
                visual != null ? visual.getDocumentNumber() : null,
                visual != null ? visual.getFieldConfidences().get("documentNumber") : null,
                mrz.getDocumentNumber(), mrzConf, mrz.isValid(), preferValidMrz, true, true, out, outcome));

        // Reconcile combined given names (firstName + middleName) against visual given names
        // so two given names in MRZ ("ANNA" + "MARIA") match visual "ANNA MARIA" cleanly.
        if (mrz.isNameSeparatorMissing()) {
            String visFull = visual != null ? visual.getFullName() : null;
            String visLast = visual != null ? visual.getLastName() : null;
            String visFirst = visual != null ? visual.getFirstName() : null;
            String visMiddle = visual != null ? visual.getMiddleName() : null;
            String rawZone = mrz.getRawNameZone();
            String mrzFull = mrz.getFullName();

            if (visFull != null && !visFull.trim().isEmpty() && (visLast == null && visFirst == null)) {
                // Single printed name field (e.g. Nama/Name): compare letters only
                double vfConf = visual.getFieldConfidences().get("fullName") != null
                        ? visual.getFieldConfidences().get("fullName") : 0.70;
                String printedLetters = lettersOnly(visFull);
                String mrzLetters = lettersOnly(rawZone != null ? rawZone : mrzFull);
                out.setLastName(null);
                out.setFirstName(null);
                out.setMiddleName(null);
                out.setFullName(visFull.trim());
                if (!printedLetters.isEmpty() && printedLetters.equals(mrzLetters)) {
                    out.getFieldConfidences().put("fullName", Math.max(vfConf, mrzConf));
                    out.getFieldSources().put("fullName",
                            mrz.isValid() ? "MRZ_AND_VISUAL_AGREEMENT" : "MRZ_UNVALIDATED_AND_VISUAL_AGREEMENT");
                } else {
                    boolean similar = isSimilarName(printedLetters, mrzLetters);
                    String chosen = similar ? visFull.trim() : mrzFull;
                    String chosenSrc = similar ? "VISUAL" : "MRZ";
                    out.setFullName(chosen);
                    double conflictConf = Math.min(vfConf, mrzConf) * 0.70;
                    out.getFieldConfidences().put("fullName", conflictConf);
                    out.getFieldSources().put("fullName", "RECONCILED_CONFLICT_" + chosenSrc);
                    outcome.getDiscrepancies().add(buildDiscrepancy(
                            "fullName", "MRZ", mrzFull, "VISUAL", visFull.trim(),
                            chosenSrc, chosen));
                    out.getWarnings().add("Discrepancy between MRZ and visual zone for field 'fullName'.");
                    out.getReasons().add("FIELD_DISCREPANCY");
                    out.setManualVerificationRequired(true);
                }
            } else if (visLast != null && visFirst != null) {
                // Surname and given names printed separately: keep today's behaviour
                out.getReasons().add("MRZ_NAME_SEPARATOR_MISSING");
                out.setManualVerificationRequired(true);
                if (rawZone != null) {
                    String combined = (visLast + visFirst + (visMiddle != null ? visMiddle : "")).replaceAll("\\s+", "").toUpperCase();
                    if (combined.equals(rawZone.toUpperCase())) {
                        double vlConf = visual.getFieldConfidences().get("lastName") != null
                                ? visual.getFieldConfidences().get("lastName") : 0.70;
                        double vfConf = visual.getFieldConfidences().get("firstName") != null
                                ? visual.getFieldConfidences().get("firstName") : 0.70;
                        out.setLastName(visLast);
                        out.getFieldConfidences().put("lastName", vlConf);
                        out.getFieldSources().put("lastName", "VISUAL_OCR_LINE_MATCHED_MRZ_NAME");
                        out.setFirstName(visFirst);
                        out.getFieldConfidences().put("firstName", vfConf);
                        out.getFieldSources().put("firstName", "VISUAL_OCR_LINE_MATCHED_MRZ_NAME");
                        if (visMiddle != null) {
                            out.setMiddleName(visMiddle);
                            out.getFieldConfidences().put("middleName", vfConf);
                            out.getFieldSources().put("middleName", "VISUAL_OCR_LINE_MATCHED_MRZ_NAME");
                        }
                        out.setFullName(NameNormalizer.combineFullName(visFirst, visMiddle, visLast));
                        out.getFieldConfidences().put("fullName", Math.min(vlConf, vfConf));
                        out.getFieldSources().put("fullName", "VISUAL_OCR_LINE_MATCHED_MRZ_NAME");
                    }
                }
            } else {
                // No printed name read: return MRZ name as fullName with '<' as spaces and NAME_NOT_CONFIRMED
                out.setLastName(null);
                out.setFirstName(null);
                out.setMiddleName(null);
                if (mrzFull != null && !mrzFull.trim().isEmpty()) {
                    out.setFullName(mrzFull);
                    out.getFieldConfidences().put("fullName", mrz.isValid() ? mrzConf : mrzConf * 0.75);
                    out.getFieldSources().put("fullName", mrz.isValid() ? "MRZ_PARSED_UNCHECKED" : "MRZ_UNVALIDATED");
                }
                out.getReasons().add("NAME_NOT_CONFIRMED");
                out.getWarnings().add("Printed name was not read to confirm MRZ name; manual verification required.");
                out.setManualVerificationRequired(true);
            }
        } else {
            // 1. Confirm by whole name: if one complete OCR block outside the MRZ has the exact
            //    same letters as MRZ surname + given names (in either order, ignoring punctuation),
            //    the name is confirmed. Use the MRZ split and ignore other visual name candidates.
            boolean wholeNameConfirmed = !mrz.isLine1Missing()
                    && mrz.getLastName() != null
                    && hasExactNonMrzWholeNameBlock(nonMrzBlocks, mrz.getLastName(), mrz.getFirstName(), mrz.getMiddleName());
            if (wholeNameConfirmed) {
                out.setLastName(mrz.getLastName());
                out.setFirstName(mrz.getFirstName());
                out.setMiddleName(mrz.getMiddleName());
                out.setFullName(NameNormalizer.combineFullName(mrz.getFirstName(), mrz.getMiddleName(), mrz.getLastName()));
                String src = mrz.isValid() ? "MRZ_AND_VISUAL_AGREEMENT" : "MRZ_UNVALIDATED_AND_VISUAL_AGREEMENT";
                out.getFieldConfidences().put("lastName", mrzConf);
                out.getFieldSources().put("lastName", src);
                if (mrz.getFirstName() != null) {
                    out.getFieldConfidences().put("firstName", mrzConf);
                    out.getFieldSources().put("firstName", src);
                }
                if (mrz.getMiddleName() != null) {
                    out.getFieldConfidences().put("middleName", mrzConf);
                    out.getFieldSources().put("middleName", src);
                }
                out.getFieldConfidences().put("fullName", mrzConf);
                out.getFieldSources().put("fullName", src);
            } else {
            // Handle MRZ with no '<' inside core (e.g. genuine single-name P<MYSSUKARNO<<<<...
            // OR collapsed '<<' like PPAUTSPECIMENMARIA) BEFORE field-by-field discrepancy checks
            // so matching printed names never create a false FIELD_DISCREPANCY or stale selectedValue.
            boolean handledNoGivenName = false;
            if (!mrz.isLine1Missing() && mrz.getFirstName() == null && mrz.getLastName() != null) {
                String visLast = visual != null ? visual.getLastName() : null;
                String visFirst = visual != null ? visual.getFirstName() : null;
                String visMiddle = visual != null ? visual.getMiddleName() : null;
                String mrzLast = mrz.getLastName().trim();
                boolean confirmedSingleName = visLast != null
                        && visLast.trim().equalsIgnoreCase(mrzLast)
                        && (visFirst == null || visFirst.trim().isEmpty());
                if (!confirmedSingleName && visLast != null && visFirst != null) {
                    String combined = lettersOnly(visLast + visFirst + (visMiddle != null ? visMiddle : ""));
                    if (combined.equals(lettersOnly(mrzLast))) {
                        double vlConf = visual.getFieldConfidences().get("lastName") != null
                                ? visual.getFieldConfidences().get("lastName") : 0.70;
                        double vfConf = visual.getFieldConfidences().get("firstName") != null
                                ? visual.getFieldConfidences().get("firstName") : 0.70;
                        out.getReasons().add("MRZ_NAME_SEPARATOR_MISSING");
                        out.setManualVerificationRequired(true);
                        out.setLastName(visLast);
                        out.getFieldConfidences().put("lastName", vlConf);
                        out.getFieldSources().put("lastName", "VISUAL_OCR_LINE_MATCHED_MRZ_NAME");
                        out.setFirstName(visFirst);
                        out.getFieldConfidences().put("firstName", vfConf);
                        out.getFieldSources().put("firstName", "VISUAL_OCR_LINE_MATCHED_MRZ_NAME");
                        if (visMiddle != null) {
                            out.setMiddleName(visMiddle);
                            out.getFieldConfidences().put("middleName", vfConf);
                            out.getFieldSources().put("middleName", "VISUAL_OCR_LINE_MATCHED_MRZ_NAME");
                        }
                        out.setFullName(NameNormalizer.combineFullName(visFirst, visMiddle, visLast));
                        out.getFieldConfidences().put("fullName", Math.min(vlConf, vfConf));
                        out.getFieldSources().put("fullName", "VISUAL_OCR_LINE_MATCHED_MRZ_NAME");
                        handledNoGivenName = true;
                    }
                }
            }

            if (!handledNoGivenName) {
            reconcileGivenNames(visual, mrz, mrzConf, preferValidMrz, out, outcome);

            out.setLastName(reconcileField(
                    "lastName",
                    visual != null ? visual.getLastName() : null,
                    visual != null ? visual.getFieldConfidences().get("lastName") : null,
                    mrz.getLastName(), mrzConf, mrz.isValid(), preferValidMrz, false, true, out, outcome));

            boolean nameComponentConflict = !outcome.getDiscrepancies().isEmpty();
            String reconciledFull = reconcileField(
                    "fullName",
                    visual != null ? visual.getFullName() : null,
                    visual != null ? visual.getFieldConfidences().get("fullName") : null,
                    mrz.getFullName(), mrzConf, mrz.isValid(), preferValidMrz, false, !nameComponentConflict, out, outcome);
            if (nameComponentConflict && (out.getFirstName() != null || out.getLastName() != null)) {
                reconciledFull = NameNormalizer.combineFullName(out.getFirstName(), out.getMiddleName(), out.getLastName());
            }
            out.setFullName(reconciledFull);

            // Policy: a passport may be ACCEPTED only if the visual-zone surname was read
            // and matches the MRZ surname (after normalization), OR one complete OCR text block
            // outside the MRZ equals the MRZ surname exactly (no fuzzy matching).
            if (!mrz.isLine1Missing() && mrz.getLastName() != null) {
                String visLast = visual != null ? visual.getLastName() : null;
                boolean hasVisualSurname = visLast != null && !visLast.trim().isEmpty();
                if (!hasVisualSurname && !hasExactNonMrzSurnameBlock(nonMrzBlocks, mrz.getLastName())) {
                    out.getReasons().add("NAME_NOT_CONFIRMED");
                    out.getWarnings().add("Visual-zone surname was not read to confirm MRZ surname; manual verification required.");
                    out.setManualVerificationRequired(true);
                }
            }

            // If MRZ line 1 refinement disagreed with pass 1, require visual confirmation of the name.
            if (mrz.isLine1RefineMismatch()) {
                String visLast = visual != null ? visual.getLastName() : null;
                String visGiven = visual != null
                        ? NameNormalizer.combineFullName(visual.getFirstName(), visual.getMiddleName(), null)
                        : null;
                String mrzLast = mrz.getLastName();
                String mrzGiven = NameNormalizer.combineFullName(mrz.getFirstName(), mrz.getMiddleName(), null);
                boolean surnameOk = visLast != null && mrzLast != null
                        && safeEquals(NameNormalizer.normalize(visLast), NameNormalizer.normalize(mrzLast));
                boolean givenOk = (mrzGiven == null)
                        || (visGiven != null && safeEquals(NameNormalizer.normalize(visGiven), NameNormalizer.normalize(mrzGiven)));
                if (!(surnameOk && givenOk)) {
                    out.getReasons().add("MRZ_REFINE_MISMATCH");
                    out.getWarnings().add("MRZ line 1 second recognition pass disagreed with first pass and visual zone did not confirm the name.");
                    out.setManualVerificationRequired(true);
                }
            }

            // If MRZ gave no given name and visual did not confirm a single name or matching split,
            // keep lastName/fullName null and remove any stale name discrepancies.
            if (!mrz.isLine1Missing() && mrz.getFirstName() == null && mrz.getLastName() != null) {
                String visLast = visual != null ? visual.getLastName() : null;
                String visFirst = visual != null ? visual.getFirstName() : null;
                String mrzLast = mrz.getLastName().trim();
                boolean confirmedSingleName = visLast != null
                        && visLast.trim().equalsIgnoreCase(mrzLast)
                        && (visFirst == null || visFirst.trim().isEmpty());
                if (!confirmedSingleName) {
                    out.getReasons().add("MRZ_NAME_SEPARATOR_MISSING");
                    out.setManualVerificationRequired(true);
                    out.setLastName(null);
                    out.setFullName(null);
                    outcome.getDiscrepancies().removeIf(d -> {
                        Object f = d.get("field");
                        return "lastName".equals(f) || "fullName".equals(f);
                    });
                }
            }
            }
            }
        }

        // Guarantee lastName, firstName, middleName, and fullName always agree.
        // Do not resurrect fullName when lastName was intentionally left null (e.g. missing << separator).
        if (out.getLastName() != null) {
            out.setFullName(NameNormalizer.combineFullName(
                    out.getFirstName(), out.getMiddleName(), out.getLastName()));
        }

        // Cross-source containment guard: if lastName and firstName come from different sources
        // and one contains the other, never return ACCEPTED.
        String fnSrc = out.getFieldSources().get("firstName");
        String lnSrc = out.getFieldSources().get("lastName");
        String fnVal = out.getFirstName();
        String lnVal = out.getLastName();
        if (fnSrc != null && lnSrc != null && !fnSrc.equals(lnSrc) && fnVal != null && lnVal != null) {
            String fComp = fnVal.replaceAll("\\s+", "").toUpperCase();
            String lComp = lnVal.replaceAll("\\s+", "").toUpperCase();
            if (!fComp.isEmpty() && !lComp.isEmpty() && (fComp.contains(lComp) || lComp.contains(fComp))) {
                out.getReasons().add("NAME_FIELD_OVERLAP");
                out.getWarnings().add("lastName and firstName come from different sources and overlap; manual verification required.");
                out.setManualVerificationRequired(true);
            }
        }

        out.setNationality(reconcileField(
                "nationality",
                visual != null ? visual.getNationality() : null,
                visual != null ? visual.getFieldConfidences().get("nationality") : null,
                mrz.getNationality(), mrzConf, mrz.isValid(), preferValidMrz, false, true, out, outcome));

        out.setIssuingCountry(reconcileField(
                "issuingCountry",
                visual != null ? visual.getIssuingCountry() : null,
                visual != null ? visual.getFieldConfidences().get("issuingCountry") : null,
                mrz.getIssuingCountry(), mrzConf, mrz.isValid(), preferValidMrz, false, true, out, outcome));

        out.setDateOfBirth(reconcileField(
                "dateOfBirth",
                visual != null ? visual.getDateOfBirth() : null,
                visual != null ? visual.getFieldConfidences().get("dateOfBirth") : null,
                mrz.getDateOfBirth(), mrzConf, mrz.isValid(), preferValidMrz, false, true, out, outcome));

        out.setGender(reconcileField(
                "gender",
                visual != null ? visual.getGender() : null,
                visual != null ? visual.getFieldConfidences().get("gender") : null,
                mrz.getGender(), mrzConf, mrz.isValid(), preferValidMrz, false, true, out, outcome));

        out.setExpiryDate(reconcileField(
                "expiryDate",
                visual != null ? visual.getExpiryDate() : null,
                visual != null ? visual.getFieldConfidences().get("expiryDate") : null,
                mrz.getExpiryDate(), mrzConf, mrz.isValid(), preferValidMrz, false, true, out, outcome));

        // Apply confidence penalty when MRZ OCR character correction modified an unchecked field.
        // If correction yields a valid ISO 3166 alpha-3 country code or is corroborated by visual agreement,
        // apply only a small penalty and do NOT force manual review.
        if (!mrz.getOcrCorrectedUncheckedFields().isEmpty()) {
            double isoPenalty = config.getMrzIsoCorrectionPenalty();
            double uncheckedPenalty = config.getMrzUncheckedCorrectionPenalty();
            for (String correctedField : mrz.getOcrCorrectedUncheckedFields()) {
                Double cur = out.getFieldConfidences().get(correctedField);
                String src = out.getFieldSources().get(correctedField);
                String val = getFieldValue(out, correctedField);
                boolean isCountryField = "nationality".equals(correctedField) || "issuingCountry".equals(correctedField);
                boolean isValidIsoCountry = isCountryField && NationalityNormalizer.isIso3166Alpha3(val);
                boolean isVisuallyAgreed = src != null && src.startsWith("MRZ_AND_VISUAL_AGREEMENT");

                if (isValidIsoCountry || isVisuallyAgreed) {
                    if (cur != null) {
                        out.getFieldConfidences().put(correctedField, cur * isoPenalty);
                    }
                    out.getWarnings().add(
                            "MRZ OCR character correction applied to field '" + correctedField
                                    + "' (verified by " + (isValidIsoCountry ? "ISO 3166 alpha-3" : "visual zone agreement") + ")."
                    );
                } else {
                    if (cur != null) {
                        out.getFieldConfidences().put(correctedField, cur * uncheckedPenalty);
                    }
                    out.getWarnings().add(
                            "MRZ OCR character correction applied to unchecked field '" + correctedField
                                    + "'; manual verification recommended."
                    );
                    out.getReasons().add("MRZ_OCR_CORRECTED_UNCHECKED");
                    out.setManualVerificationRequired(true);
                }
            }
        }

        return outcome;
    }

    private void reconcileGivenNames(
            ParsedDocumentData visual,
            MrzParseResult mrz,
            double mrzConf,
            boolean preferValidMrz,
            ParsedDocumentData out,
            ReconciliationOutcome outcome) {

        String visFirst = visual != null ? visual.getFirstName() : null;
        String visMiddle = visual != null ? visual.getMiddleName() : null;
        String visCombined = NameNormalizer.combineFullName(visFirst, visMiddle, null);
        Double visConf = visual != null ? visual.getFieldConfidences().get("firstName") : null;

        String mrzFirst = mrz.getFirstName();
        String mrzMiddle = mrz.getMiddleName();
        String mrzCombined = NameNormalizer.combineFullName(mrzFirst, mrzMiddle, null);

        boolean hasVisual = visCombined != null && !visCombined.trim().isEmpty();
        boolean hasMrz = mrzCombined != null && !mrzCombined.trim().isEmpty();

        if (!hasVisual && !hasMrz) {
            return;
        }
        if (hasMrz && !hasVisual) {
            double conf = mrz.isValid() ? mrzConf : mrzConf * 0.75;
            String src = mrz.isValid() ? "MRZ_PARSED_UNCHECKED" : "MRZ_UNVALIDATED";
            out.setFirstName(mrzFirst);
            out.getFieldConfidences().put("firstName", conf);
            out.getFieldSources().put("firstName", src);
            if (mrzMiddle != null) {
                out.setMiddleName(mrzMiddle);
                out.getFieldConfidences().put("middleName", conf);
                out.getFieldSources().put("middleName", src);
            }
            return;
        }
        if (hasVisual && !hasMrz) {
            double vc = visConf != null ? visConf : 0.70;
            out.setFirstName(visFirst);
            out.getFieldConfidences().put("firstName", vc);
            out.getFieldSources().put("firstName", "VISUAL_OCR_LINE");
            if (visMiddle != null) {
                out.setMiddleName(visMiddle);
                out.getFieldConfidences().put("middleName", vc);
                out.getFieldSources().put("middleName", "VISUAL_OCR_LINE");
            }
            return;
        }

        String normVis = NameNormalizer.normalize(visCombined);
        String normMrz = NameNormalizer.normalize(mrzCombined);
        double vc = visConf != null ? visConf : 0.70;

        if (safeEquals(normVis, normMrz)) {
            double agreedConf = Math.max(vc, mrzConf);
            String agreedSrc = mrz.isValid() ? "MRZ_AND_VISUAL_AGREEMENT" : "MRZ_UNVALIDATED_AND_VISUAL_AGREEMENT";
            out.setFirstName(mrzFirst);
            out.getFieldConfidences().put("firstName", agreedConf);
            out.getFieldSources().put("firstName", agreedSrc);
            if (mrzMiddle != null) {
                out.setMiddleName(mrzMiddle);
                out.getFieldConfidences().put("middleName", agreedConf);
                out.getFieldSources().put("middleName", agreedSrc);
            }
            return;
        }

        // On a name discrepancy with a printed visual name, return the printed name only when similar
        // (edit distance <= 25% of longer name, letters only). Otherwise keep the MRZ name with REVIEW_REQUIRED.
        boolean similarGiven = isSimilarName(lettersOnly(visCombined), lettersOnly(mrzCombined));
        String selectedSource = similarGiven ? "VISUAL" : "MRZ";
        String selectedValue = similarGiven ? visCombined : mrzCombined;

        outcome.getDiscrepancies().add(buildDiscrepancy(
                "firstName", "MRZ", mrzCombined, "VISUAL", visCombined,
                selectedSource, selectedValue));

        double conflictConf = Math.min(vc, mrzConf) * 0.70;
        out.setFirstName(similarGiven ? visFirst : mrzFirst);
        out.getFieldConfidences().put("firstName", conflictConf);
        out.getFieldSources().put("firstName", "RECONCILED_CONFLICT_" + selectedSource);
        if (similarGiven && visMiddle != null) {
            out.setMiddleName(visMiddle);
            out.getFieldConfidences().put("middleName", conflictConf);
            out.getFieldSources().put("middleName", "RECONCILED_CONFLICT_" + selectedSource);
        } else if (!similarGiven && mrzMiddle != null) {
            out.setMiddleName(mrzMiddle);
            out.getFieldConfidences().put("middleName", conflictConf);
            out.getFieldSources().put("middleName", "RECONCILED_CONFLICT_" + selectedSource);
        }
        out.getWarnings().add("Discrepancy between MRZ and visual zone for field 'firstName'.");
        out.getReasons().add("FIELD_DISCREPANCY");
        out.setManualVerificationRequired(true);
    }

    private String reconcileField(
            String fieldName,
            String visualVal,
            Double visualConf,
            String mrzVal,
            double mrzConf,
            boolean mrzValid,
            boolean preferValidMrz,
            boolean docNumberComparison,
            boolean recordDiscrepancy,
            ParsedDocumentData out,
            ReconciliationOutcome outcome) {

        boolean hasVisual = visualVal != null && !visualVal.trim().isEmpty();
        boolean hasMrz = mrzVal != null && !mrzVal.trim().isEmpty();

        if (!hasVisual && !hasMrz) {
            return null;
        }
        if (hasMrz && !hasVisual) {
            out.getFieldConfidences().put(fieldName, mrzValid ? mrzConf : mrzConf * 0.75);
            String mrzOnlySource;
            if (!mrzValid) {
                mrzOnlySource = "MRZ_UNVALIDATED";
            } else if (CHECKSUM_COVERED_FIELDS.contains(fieldName)) {
                mrzOnlySource = "MRZ_CHECKSUM_VERIFIED";
            } else {
                mrzOnlySource = "MRZ_PARSED_UNCHECKED";
            }
            out.getFieldSources().put(fieldName, mrzOnlySource);
            return mrzVal;
        }
        if (hasVisual && !hasMrz) {
            double vc = visualConf != null ? visualConf : 0.70;
            out.getFieldConfidences().put(fieldName, vc);
            out.getFieldSources().put(fieldName, "VISUAL_OCR_LINE");
            return visualVal;
        }

        boolean matches = docNumberComparison
                ? safeEquals(
                        DocumentNumberNormalizer.normalizeForComparison(visualVal),
                        DocumentNumberNormalizer.normalizeForComparison(mrzVal))
                : safeEquals(visualVal.trim().toUpperCase(), mrzVal.trim().toUpperCase());

        double vc = visualConf != null ? visualConf : 0.70;
        if (matches) {
            out.getFieldConfidences().put(fieldName, Math.max(vc, mrzConf));
            out.getFieldSources().put(fieldName, mrzValid ? "MRZ_AND_VISUAL_AGREEMENT" : "MRZ_UNVALIDATED_AND_VISUAL_AGREEMENT");
            return mrzValid ? mrzVal : visualVal;
        }

        if (docNumberComparison && safeEquals(
                DocumentNumberNormalizer.normalizeOcrEquivalent(visualVal),
                DocumentNumberNormalizer.normalizeOcrEquivalent(mrzVal))) {
            out.getFieldConfidences().put(fieldName, mrzValid ? Math.max(vc, mrzConf) : Math.max(vc, mrzConf) * 0.75);
            out.getFieldSources().put(fieldName,
                    mrzValid ? "MRZ_AND_VISUAL_EQUIVALENT_O0" : "MRZ_UNVALIDATED_AND_VISUAL_EQUIVALENT_O0");
            out.getWarnings().add(
                    "Document number visual value matched MRZ value after treating 'O' and '0' as equivalent."
            );
            return mrzVal;
        }

        // Discrepancy: keep both, lower confidence, warn, flag manual verification.
        // - For name fields when a printed visual name was read: return the printed value (Phase 3c).
        // - For gender: always keep the MRZ value on conflict.
        String selectedSource;
        String selectedValue;
        boolean isNameField = "lastName".equals(fieldName) || "firstName".equals(fieldName)
                || "middleName".equals(fieldName) || "fullName".equals(fieldName);
        if (isNameField) {
            boolean similar = isSimilarName(lettersOnly(visualVal), lettersOnly(mrzVal));
            selectedSource = similar ? "VISUAL" : "MRZ";
            selectedValue = similar ? visualVal : mrzVal;
        } else if ("gender".equals(fieldName) || preferValidMrz || mrzConf >= vc) {
            selectedSource = "MRZ";
            selectedValue = mrzVal;
        } else {
            selectedSource = "VISUAL";
            selectedValue = visualVal;
        }

        if (recordDiscrepancy) {
            outcome.getDiscrepancies().add(buildDiscrepancy(
                    fieldName, "MRZ", mrzVal, "VISUAL", visualVal,
                    selectedSource, selectedValue));
            out.getWarnings().add("Discrepancy between MRZ and visual zone for field '" + fieldName + "'.");
            out.getReasons().add("FIELD_DISCREPANCY");
        }

        out.getFieldConfidences().put(fieldName, Math.min(vc, mrzConf) * 0.70);
        out.getFieldSources().put(fieldName, "RECONCILED_CONFLICT_" + selectedSource);
        out.setManualVerificationRequired(true);
        return selectedValue;
    }

    private static void copyVisualFields(ParsedDocumentData src, ParsedDocumentData dest) {
        dest.setDocumentNumber(src.getDocumentNumber());
        dest.setFirstName(src.getFirstName());
        dest.setMiddleName(src.getMiddleName());
        dest.setLastName(src.getLastName());
        dest.setFullName(src.getFullName());
        dest.setNationality(src.getNationality());
        dest.setIssuingCountry(src.getIssuingCountry());
        dest.setDateOfBirth(src.getDateOfBirth());
        dest.setGender(src.getGender());
        dest.setExpiryDate(src.getExpiryDate());
        dest.getFieldConfidences().putAll(src.getFieldConfidences());
        dest.getFieldSources().putAll(src.getFieldSources());
        dest.getValidationErrors().addAll(src.getValidationErrors());
        if (src.isManualVerificationRequired()) {
            dest.setManualVerificationRequired(true);
        }
    }

    private static Map<String, Object> buildDiscrepancy(
            String field,
            String sourceA,
            String valueA,
            String sourceB,
            String valueB,
            String selectedSource,
            String selectedValue) {
        Map<String, Object> disc = new LinkedHashMap<String, Object>();
        disc.put("field", field);
        List<Map<String, Object>> sources = new ArrayList<Map<String, Object>>(2);
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("name", sourceA);
        a.put("value", valueA);
        sources.add(a);
        Map<String, Object> b = new LinkedHashMap<String, Object>();
        b.put("name", sourceB);
        b.put("value", valueB);
        sources.add(b);
        disc.put("sources", sources);
        disc.put("selectedSource", selectedSource);
        disc.put("selectedValue", selectedValue);
        return disc;
    }

    private static String getFieldValue(ParsedDocumentData data, String field) {
        if ("nationality".equals(field)) return data.getNationality();
        if ("issuingCountry".equals(field)) return data.getIssuingCountry();
        if ("firstName".equals(field)) return data.getFirstName();
        if ("middleName".equals(field)) return data.getMiddleName();
        if ("lastName".equals(field)) return data.getLastName();
        if ("gender".equals(field)) return data.getGender();
        return null;
    }

    private static boolean isSimilarName(String aLetters, String bLetters) {
        if (aLetters == null || bLetters == null || aLetters.isEmpty() || bLetters.isEmpty()) {
            return false;
        }
        int maxLen = Math.max(aLetters.length(), bLetters.length());
        return levenshtein(aLetters, bLetters) <= 0.25 * maxLen;
    }

    private static int levenshtein(String a, String b) {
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

    private static boolean hasExactNonMrzWholeNameBlock(
            List<OcrTextBlock> nonMrzBlocks, String mrzLast, String mrzFirst, String mrzMiddle) {
        if (nonMrzBlocks == null || nonMrzBlocks.isEmpty() || mrzLast == null) {
            return false;
        }
        String givenCombined = NameNormalizer.combineFullName(mrzFirst, mrzMiddle, null);
        if (givenCombined == null || givenCombined.trim().isEmpty()) {
            return false;
        }
        String lastL = lettersOnly(mrzLast);
        String givenL = lettersOnly(givenCombined);
        String order1 = lastL + givenL;
        String order2 = givenL + lastL;
        for (OcrTextBlock b : nonMrzBlocks) {
            if (b.getText() == null) {
                continue;
            }
            String cand = lettersOnly(b.getText());
            if (!cand.isEmpty() && (cand.equals(order1) || cand.equals(order2))) {
                return true;
            }
        }
        return false;
    }

    private static String lettersOnly(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replaceAll("[\\s,</'\\-.]+", "").toUpperCase();
    }

    private static boolean hasExactNonMrzSurnameBlock(List<OcrTextBlock> nonMrzBlocks, String mrzSurname) {
        if (nonMrzBlocks == null || nonMrzBlocks.isEmpty() || mrzSurname == null) {
            return false;
        }
        String target = NameNormalizer.normalize(mrzSurname);
        if (target == null || target.isEmpty()) {
            return false;
        }
        // Never confirm using country codes or known country/label words
        if (NationalityNormalizer.isIso3166Alpha3(target)) {
            return false;
        }
        for (OcrTextBlock b : nonMrzBlocks) {
            if (b.getText() == null) {
                continue;
            }
            String cand = NameNormalizer.normalize(b.getText());
            if (cand == null || cand.isEmpty()) {
                continue;
            }
            if (cand.equals("PASSPORT") || cand.equals("REISEPASS") || cand.equals("MALAYSIA")
                    || cand.equals("AUSTRIA") || cand.equals("SINGAPORE") || cand.equals("PHILIPPINES")
                    || cand.equals("SURNAME") || cand.equals("SUMAME") || cand.equals("NAME") || cand.equals("NAMA")) {
                continue;
            }
            if (NationalityNormalizer.isIso3166Alpha3(cand)) {
                continue;
            }
            if (cand.equals(target)) {
                return true;
            }
        }
        return false;
    }

    private static boolean safeEquals(String a, String b) {
        return a != null && a.equals(b);
    }
}
