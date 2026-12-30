package com.ubicompsystem.document.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.model.DocumentExtractionRequest;
import com.ubicompsystem.document.model.ErrorCode;
import com.ubicompsystem.document.model.MrzCandidate;
import com.ubicompsystem.document.model.NormalizedDocument;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.model.ProviderExtractionResult;
import com.ubicompsystem.document.parser.MrzParser;
import com.ubicompsystem.document.parser.NationalIdParser;
import com.ubicompsystem.document.parser.PassportParser;
import com.ubicompsystem.document.parser.profile.DocumentClassifier;
import com.ubicompsystem.document.parser.profile.DocumentProfile;
import com.ubicompsystem.document.parser.profile.KtpProfile;
import com.ubicompsystem.document.parser.profile.MyKadProfile;
import com.ubicompsystem.document.parser.profile.NricProfile;
import com.ubicompsystem.document.parser.profile.PassportProfile;
import com.ubicompsystem.document.parser.profile.PhilSysProfile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class GuestActionResolverTest {

    private DocumentInterpretationService interpretationService;

    @Before
    public void setUp() {
        ServiceConfig config = new ServiceConfig();
        ReflectionTestUtils.setField(config, "classificationMinScore", 0.45);
        ReflectionTestUtils.setField(config, "classificationReviewThreshold", 0.70);
        ReflectionTestUtils.setField(config, "confidenceMinimum", 0.80);
        ReflectionTestUtils.setField(config, "criticalConfidenceMinimum", 0.75);
        ReflectionTestUtils.setField(config, "nonCriticalConfidenceMinimum", 0.50);
        ReflectionTestUtils.setField(config, "preferValidMrz", true);
        ReflectionTestUtils.setField(config, "expiredAction", "REVIEW");
        ReflectionTestUtils.setField(config, "myKadGenderConflictPrefer", "IC_PARITY");
        ReflectionTestUtils.setField(config, "mrzIsoCorrectionPenalty", 0.95);
        ReflectionTestUtils.setField(config, "mrzUncheckedCorrectionPenalty", 0.85);

        List<DocumentProfile> profiles = Arrays.<DocumentProfile>asList(
                new PassportProfile(),
                new MyKadProfile(config),
                new NricProfile(),
                new PhilSysProfile(),
                new KtpProfile()
        );
        interpretationService = new DocumentInterpretationService(
                new MrzParser(),
                new DocumentClassifier(config, profiles),
                new PassportParser(),
                new NationalIdParser(),
                new ProviderReconciliationService(config),
                new ConfidenceEvaluationService(config),
                new DocumentValidationService(config)
        );
    }

    @Test
    public void errorCodesMapToExpectedGuestActionsAndAuthErrorsGetNull() {
        assertEquals("TRY_LATER", GuestActionResolver.resolveForError(ErrorCode.PROVIDER_UNAVAILABLE));
        assertEquals("TRY_LATER", GuestActionResolver.resolveForError(ErrorCode.PROVIDER_TIMEOUT));
        assertEquals("TRY_LATER", GuestActionResolver.resolveForError(ErrorCode.INTERNAL_ERROR));
        assertEquals("TRY_LATER", GuestActionResolver.resolveForError(ErrorCode.OCR_FAILED));
        assertEquals("USE_OTHER_DOCUMENT", GuestActionResolver.resolveForError(ErrorCode.UNSUPPORTED_DOCUMENT));
        assertEquals("RETAKE", GuestActionResolver.resolveForError(ErrorCode.DOCUMENT_NOT_RECOGNIZED));
        assertEquals("RETAKE", GuestActionResolver.resolveForError(ErrorCode.IMAGE_QUALITY_TOO_LOW));
        assertEquals("RETAKE", GuestActionResolver.resolveForError(ErrorCode.INVALID_IMAGE));
        assertEquals("RETAKE", GuestActionResolver.resolveForError(ErrorCode.IMAGE_TOO_LARGE));
        assertNull(GuestActionResolver.resolveForError(ErrorCode.UNAUTHORIZED));
        assertNull(GuestActionResolver.resolveForError(ErrorCode.INVALID_REQUEST));
        assertNull(GuestActionResolver.resolveForError(ErrorCode.PROVIDER_NOT_CONFIGURED));
    }

    @Test
    public void rulePrecedenceExpiredBeatsLowConfidenceAndAcceptedIsConfirm() {
        NormalizedDocument expiredAndLowConf = buildDoc(
                "REVIEW_REQUIRED",
                Arrays.asList("LOW_CONFIDENCE_CRITICAL_FIELD", "EXPIRED"),
                Collections.<Map<String, Object>>emptyList(),
                "MARIA SPECIMEN", "SPECIMEN", "MARIA", "AUT");
        assertEquals("USE_OTHER_DOCUMENT", GuestActionResolver.resolve(expiredAndLowConf).getGuestAction());

        NormalizedDocument rejected = buildDoc(
                "REJECTED",
                Collections.singletonList("MISSING_REQUIRED_FIELD"),
                Collections.<Map<String, Object>>emptyList(),
                null, null, null, null);
        assertEquals("RETAKE", GuestActionResolver.resolve(rejected).getGuestAction());

        NormalizedDocument accepted = buildDoc(
                "ACCEPTED",
                Collections.<String>emptyList(),
                Collections.<Map<String, Object>>emptyList(),
                "MARIA SPECIMEN", "SPECIMEN", "MARIA", "AUT");
        assertEquals("CONFIRM", GuestActionResolver.resolve(accepted).getGuestAction());
    }

    @Test
    public void retakeReasonsMapToRetake() {
        String[] retakeReasons = new String[]{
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
        };
        for (String r : retakeReasons) {
            NormalizedDocument doc = buildDoc(
                    "REVIEW_REQUIRED",
                    Collections.singletonList(r),
                    Collections.<Map<String, Object>>emptyList(),
                    "MARIA SPECIMEN", "SPECIMEN", "MARIA", "AUT");
            assertEquals("Reason " + r, "RETAKE", GuestActionResolver.resolve(doc).getGuestAction());
        }
    }

    @Test
    public void myKadNricPhilSysAndUnknownReasonGiveCheckAndCorrect() {
        NormalizedDocument myKad = buildDoc(
                "REVIEW_REQUIRED",
                Collections.singletonList("NAME_NOT_CONFIRMED"),
                Collections.<Map<String, Object>>emptyList(),
                "TAN WEI MING", null, null, "MYS");
        myKad.setDocumentType("MYKAD");
        GuestActionResolver.Result mkRes = GuestActionResolver.resolve(myKad);
        assertEquals("CHECK_AND_CORRECT", mkRes.getGuestAction());
        assertTrue("Expected fullName in " + mkRes.getFieldsToCheck(), mkRes.getFieldsToCheck().contains("fullName"));

        NormalizedDocument nric = buildDoc(
                "REVIEW_REQUIRED",
                Collections.singletonList("NATIONALITY_NOT_DETERMINED"),
                Collections.<Map<String, Object>>emptyList(),
                "TAN WEI MING", null, null, null);
        nric.setDocumentType("NRIC");
        GuestActionResolver.Result nricRes = GuestActionResolver.resolve(nric);
        assertEquals("CHECK_AND_CORRECT", nricRes.getGuestAction());
        assertTrue(nricRes.getFieldsToCheck().contains("nationality"));

        NormalizedDocument philsys = buildDoc(
                "REVIEW_REQUIRED",
                Collections.singletonList("NATIONALITY_NOT_DETERMINED"),
                Collections.<Map<String, Object>>emptyList(),
                "JUAN DELA CRUZ", "DELA CRUZ", "JUAN", null);
        philsys.setDocumentType("PHILSYS");
        assertEquals("CHECK_AND_CORRECT", GuestActionResolver.resolve(philsys).getGuestAction());

        NormalizedDocument unknown = buildDoc(
                "REVIEW_REQUIRED",
                Collections.singletonList("SOME_FUTURE_REASON_CODE"),
                Collections.<Map<String, Object>>emptyList(),
                "MARIA SPECIMEN", "SPECIMEN", "MARIA", "AUT");
        assertEquals("CHECK_AND_CORRECT", GuestActionResolver.resolve(unknown).getGuestAction());
    }

    @Test
    public void fieldDiscrepancyNameOnlyGivesCheckAndCorrectWhileNamePlusDateGivesRetake() {
        // Name only discrepancy -> CHECK_AND_CORRECT + printed name returned + fieldsToCheck has name field
        ProviderExtractionResult nameOnlyRaw = new ProviderExtractionResult();
        nameOnlyRaw.setProviderName("PADDLE_OCR");
        nameOnlyRaw.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 50, 20, 220, 45),
                boxedBlock("Surname", 0.95, 250, 80, 380, 100),
                boxedBlock("SPECTMEN", 0.96, 250, 105, 420, 130),
                boxedBlock("Given names", 0.95, 250, 150, 380, 170),
                boxedBlock("MARIA", 0.96, 250, 175, 380, 198)
        ));
        nameOnlyRaw.setMrzCandidates(Arrays.asList(
                boxedMrz("P<AUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<<", 0.96, 50, 500),
                boxedMrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<8", 0.97, 50, 540)
        ));
        NormalizedDocument nameDoc = interpretationService.interpret(new DocumentExtractionRequest(), nameOnlyRaw);
        assertEquals("REVIEW_REQUIRED", nameDoc.getValidation().get("status"));
        assertEquals("SPECTMEN", nameDoc.getLastName());
        GuestActionResolver.Result nameRes = GuestActionResolver.resolve(nameDoc);
        assertEquals("CHECK_AND_CORRECT", nameRes.getGuestAction());
        assertTrue("Expected lastName in " + nameRes.getFieldsToCheck(), nameRes.getFieldsToCheck().contains("lastName"));

        // Both a name AND a date differ -> RETAKE
        ProviderExtractionResult bothRaw = new ProviderExtractionResult();
        bothRaw.setProviderName("PADDLE_OCR");
        bothRaw.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 50, 20, 220, 45),
                boxedBlock("Surname", 0.95, 250, 80, 380, 100),
                boxedBlock("SPECTMEN", 0.96, 250, 105, 420, 130),
                boxedBlock("Given names", 0.95, 250, 150, 380, 170),
                boxedBlock("MARIA", 0.96, 250, 175, 380, 198),
                boxedBlock("Date of birth", 0.95, 250, 215, 400, 235),
                boxedBlock("01.01.1999", 0.96, 250, 240, 400, 263)
        ));
        bothRaw.setMrzCandidates(Arrays.asList(
                boxedMrz("P<AUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<<", 0.96, 50, 500),
                boxedMrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<8", 0.97, 50, 540)
        ));
        NormalizedDocument bothDoc = interpretationService.interpret(new DocumentExtractionRequest(), bothRaw);
        assertEquals("REVIEW_REQUIRED", bothDoc.getValidation().get("status"));
        assertEquals("RETAKE", GuestActionResolver.resolve(bothDoc).getGuestAction());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void lostDoubleChevronWithMatchingPrintedNamesHasNoFalseDiscrepancyAndMatchesDocument() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 50, 20, 220, 45),
                boxedBlock("Surname", 0.95, 250, 80, 380, 100),
                boxedBlock("SPECIMEN", 0.96, 250, 105, 420, 130),
                boxedBlock("Given names", 0.95, 250, 150, 380, 170),
                boxedBlock("MARIA", 0.96, 250, 175, 380, 198)
        ));
        raw.setMrzCandidates(Arrays.asList(
                boxedMrz("PPAUTSPECIMENMARIA", 0.96, 50, 500),
                boxedMrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<8", 0.97, 50, 540)
        ));

        NormalizedDocument doc = interpretationService.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("SPECIMEN", doc.getLastName());
        assertEquals("MARIA", doc.getFirstName());
        assertEquals("MARIA SPECIMEN", doc.getFullName());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue("Expected MRZ_NAME_SEPARATOR_MISSING in " + reasons, reasons.contains("MRZ_NAME_SEPARATOR_MISSING"));
        assertFalse("Must NOT report FIELD_DISCREPANCY when printed names join to match MRZ: " + reasons,
                reasons.contains("FIELD_DISCREPANCY"));
        List<Map<String, Object>> discs = (List<Map<String, Object>>) doc.getValidation().get("discrepancies");
        assertTrue("discrepancies must be empty (no stale SPECIMENMARIA), got " + discs, discs.isEmpty());
        assertEquals("CHECK_AND_CORRECT", GuestActionResolver.resolve(doc).getGuestAction());
    }

    @Test
    public void checkAndCorrectNeverHasEmptyFieldsToCheckAndIncludesCorrectedAndNullRequiredFields() {
        // 1. MRZ_OCR_CORRECTED_UNCHECKED with known corrected field in warning (non-debug mode)
        NormalizedDocument correctedFromWarn = buildDoc(
                "REVIEW_REQUIRED",
                Collections.singletonList("MRZ_OCR_CORRECTED_UNCHECKED"),
                Collections.<Map<String, Object>>emptyList(),
                "ANNA MARIA ERIKSSON", "ERIKSSON", "ANNA", "UTO");
        correctedFromWarn.setDocumentNumber("L898902C3");
        correctedFromWarn.getValidation().put("warnings", Collections.singletonList(
                "MRZ OCR character correction applied to unchecked field 'issuingCountry'; manual verification recommended."));
        GuestActionResolver.Result corrRes = GuestActionResolver.resolve(correctedFromWarn);
        assertEquals("CHECK_AND_CORRECT", corrRes.getGuestAction());
        assertTrue("Expected issuingCountry in " + corrRes.getFieldsToCheck(),
                corrRes.getFieldsToCheck().contains("issuingCountry"));

        // 2. MRZ_OCR_CORRECTED_UNCHECKED with unknown corrected field -> fallback to non-null name fields
        NormalizedDocument unknownCorr = buildDoc(
                "REVIEW_REQUIRED",
                Collections.singletonList("MRZ_OCR_CORRECTED_UNCHECKED"),
                Collections.<Map<String, Object>>emptyList(),
                "MARIA SPECIMEN", "SPECIMEN", "MARIA", "AUT");
        unknownCorr.setDocumentNumber("AP1234567");
        GuestActionResolver.Result unkCorrRes = GuestActionResolver.resolve(unknownCorr);
        assertEquals("CHECK_AND_CORRECT", unkCorrRes.getGuestAction());
        assertFalse("fieldsToCheck must never be empty for CHECK_AND_CORRECT",
                unkCorrRes.getFieldsToCheck().isEmpty());
        assertTrue(unkCorrRes.getFieldsToCheck().contains("lastName"));
        assertTrue(unkCorrRes.getFieldsToCheck().contains("fullName"));

        // 3. Unknown future reason code with all fields present -> still non-empty fieldsToCheck
        NormalizedDocument futureReason = buildDoc(
                "REVIEW_REQUIRED",
                Collections.singletonList("SOME_FUTURE_REASON"),
                Collections.<Map<String, Object>>emptyList(),
                "MARIA SPECIMEN", "SPECIMEN", "MARIA", "AUT");
        futureReason.setDocumentNumber("AP1234567");
        GuestActionResolver.Result futureRes = GuestActionResolver.resolve(futureReason);
        assertEquals("CHECK_AND_CORRECT", futureRes.getGuestAction());
        assertFalse("fieldsToCheck must never be empty for CHECK_AND_CORRECT",
                futureRes.getFieldsToCheck().isEmpty());

        // 4. Required null fields always included (passport with no lastName and no fullName -> fullName)
        NormalizedDocument missingNames = buildDoc(
                "REVIEW_REQUIRED",
                Collections.singletonList("MISSING_REQUIRED_FIELD"),
                Collections.<Map<String, Object>>emptyList(),
                null, null, null, "AUT");
        missingNames.setDocumentNumber(null);
        GuestActionResolver.Result missRes = GuestActionResolver.resolve(missingNames);
        assertTrue("Expected documentNumber in " + missRes.getFieldsToCheck(),
                missRes.getFieldsToCheck().contains("documentNumber"));
        assertTrue("Expected fullName in " + missRes.getFieldsToCheck(),
                missRes.getFieldsToCheck().contains("fullName"));
    }

    private static NormalizedDocument buildDoc(
            String status,
            List<String> reasons,
            List<Map<String, Object>> discrepancies,
            String fullName, String lastName, String firstName, String nationality) {
        NormalizedDocument doc = new NormalizedDocument();
        doc.setDocumentType("PASSPORT");
        doc.setFullName(fullName);
        doc.setLastName(lastName);
        doc.setFirstName(firstName);
        doc.setNationality(nationality);
        Map<String, Object> val = new LinkedHashMap<String, Object>();
        val.put("status", status);
        val.put("valid", "ACCEPTED".equals(status));
        val.put("reasons", new ArrayList<String>(reasons));
        val.put("discrepancies", new ArrayList<Map<String, Object>>(discrepancies));
        doc.setValidation(val);
        return doc;
    }

    private static MrzCandidate boxedMrz(String text, double conf, double x1, double y1) {
        return new MrzCandidate(text, conf, Arrays.asList(
                Arrays.asList(x1, y1),
                Arrays.asList(x1 + 800.0, y1),
                Arrays.asList(x1 + 800.0, y1 + 24.0),
                Arrays.asList(x1, y1 + 24.0)
        ));
    }

    private static OcrTextBlock boxedBlock(String text, double conf, double x1, double y1, double x2, double y2) {
        return new OcrTextBlock(text, conf, Arrays.asList(
                Arrays.asList(x1, y1),
                Arrays.asList(x2, y1),
                Arrays.asList(x2, y2),
                Arrays.asList(x1, y2)
        ));
    }
}
