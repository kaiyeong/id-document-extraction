package com.ubicompsystem.document.parser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.model.DocumentExtractionRequest;
import com.ubicompsystem.document.model.MrzCandidate;
import com.ubicompsystem.document.model.NormalizedDocument;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.model.ProviderExtractionResult;
import com.ubicompsystem.document.parser.profile.DocumentClassifier;
import com.ubicompsystem.document.parser.profile.DocumentProfile;
import com.ubicompsystem.document.parser.profile.KtpProfile;
import com.ubicompsystem.document.parser.profile.MyKadProfile;
import com.ubicompsystem.document.parser.profile.NricProfile;
import com.ubicompsystem.document.parser.profile.PassportProfile;
import com.ubicompsystem.document.parser.profile.PhilSysProfile;
import com.ubicompsystem.document.service.ConfidenceEvaluationService;
import com.ubicompsystem.document.service.DocumentInterpretationService;
import com.ubicompsystem.document.service.DocumentValidationService;
import com.ubicompsystem.document.service.ProviderReconciliationService;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class MrzLayoutSelectionTest {

    private MrzParser mrzParser;
    private DocumentInterpretationService service;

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

        mrzParser = new MrzParser();
        List<DocumentProfile> profiles = Arrays.<DocumentProfile>asList(
                new PassportProfile(),
                new MyKadProfile(config),
                new NricProfile(),
                new PhilSysProfile(),
                new KtpProfile()
        );
        service = new DocumentInterpretationService(
                mrzParser,
                new DocumentClassifier(config, profiles),
                new PassportParser(),
                new NationalIdParser(),
                new ProviderReconciliationService(config),
                new ConfidenceEvaluationService(config),
                new DocumentValidationService(config)
        );
    }

    @Test
    public void selectsValidPairOutOfThreeCandidatesWithDistractor() {
        List<MrzCandidate> candidates = Arrays.asList(
                boxedMrz("MINISTRYOFFOREIGNAFFAIRS", 0.99, 100, 100),
                boxedMrz("PMKORHONG<<GILSOON<<<<", 0.95, 100, 200),
                boxedMrz("M123A45670K0R8702010F3008150V20000000000000000", 0.95, 100, 240)
        );
        MrzParseResult res = mrzParser.parse(candidates);
        assertNotNull(res);
        assertEquals("M123A4567", res.getDocumentNumber());
        assertEquals("KOR", res.getNationality());
        assertEquals("HONG", res.getLastName());
        assertEquals("GILSOON", res.getFirstName());
    }

    @Test
    public void parsesBothLinesWhenLine1AndLine2Are46CharsWithK0R() {
        List<MrzCandidate> candidates = Arrays.asList(
                boxedMrz("PMKORHONG<<GILSOON<<<<<<<<<<<<<<<<<<<<<<<<<<<<", 0.95, 100, 200),
                boxedMrz("M123A45670K0R8702010F3008150V20000000000000000", 0.95, 100, 240)
        );
        MrzParseResult res = mrzParser.parse(candidates);
        assertNotNull(res);
        assertTrue(res.isLengthMismatch());
        assertEquals("M123A4567", res.getDocumentNumber());
        assertEquals("KOR", res.getNationality());
        assertEquals("1987-02-01", res.getDateOfBirth());
        assertEquals("F", res.getGender());
        assertEquals("2030-08-15", res.getExpiryDate());
        assertEquals("HONG", res.getLastName());
        assertEquals("GILSOON", res.getFirstName());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void parsesLine2OnlyWhenLine1IsMissingAndForcesReview() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.95, 100, 50, 250, 70),
                boxedBlock("Surname", 0.95, 100, 100, 200, 120),
                boxedBlock("SPECIMEN", 0.99, 100, 125, 250, 145)
        ));
        raw.setMrzCandidates(Collections.singletonList(
                boxedMrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<8", 0.95, 100, 500)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertNotNull(doc.getMrz());
        assertEquals("AP1234567", doc.getDocumentNumber());
        assertEquals("AUT", doc.getNationality());
        assertEquals("2000-12-31", doc.getDateOfBirth());
        assertEquals("F", doc.getGender());
        assertEquals("2033-11-30", doc.getExpiryDate());
        assertEquals("SPECIMEN", doc.getLastName());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        assertFalse((Boolean) doc.getValidation().get("valid"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue("Expected MRZ_LINE1_MISSING in " + reasons, reasons.contains("MRZ_LINE1_MISSING"));
    }

    @Test
    public void rejectsPrintedLabelAsVisualSurname() {
        PassportParser parser = new PassportParser();
        List<OcrTextBlock> blocks = Arrays.asList(
                boxedBlock("1.Familienname/Surname", 0.92, 350, 100, 500, 118),
                boxedBlock("6.StaatsangehongkeiuNatio", 0.90, 350, 122, 520, 140)
        );
        ParsedDocumentData data = parser.parseVisualZone(blocks);
        assertNull("Label text must NOT be returned as lastName", data.getLastName());
        assertTrue("Expected warning/reason for rejected label", !data.getWarnings().isEmpty() || !data.getReasons().isEmpty());
    }

    @Test
    public void parsesLine1Of22And23Chars() {
        for (String l1 : new String[]{"PMKORHONG<<GILSOON<<<<", "PMKORHONG<<GILSOON<<<<<"}) {
            List<MrzCandidate> candidates = Arrays.asList(
                    boxedMrz(l1, 0.95, 100, 200),
                    boxedMrz("M123A45670K0R8702010F3008150V20000000000000000", 0.95, 100, 240)
            );
            MrzParseResult res = mrzParser.parse(candidates);
            assertNotNull(res);
            assertEquals("HONG", res.getLastName());
            assertEquals("GILSOON", res.getFirstName());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void line1MissingDoubleChevronWithMatchingVisualUsesVisualAndNeverAccepts() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.95, 100, 50, 250, 70),
                boxedBlock("Surname", 0.95, 100, 100, 200, 120),
                boxedBlock("SPECIMEN", 0.99, 100, 125, 250, 145),
                boxedBlock("Given names", 0.95, 100, 160, 220, 180),
                boxedBlock("MARIA", 0.99, 100, 185, 200, 205)
        ));
        raw.setMrzCandidates(Arrays.asList(
                boxedMrz("PPAUTSPECIMENMARIA", 0.97, 100, 500),
                boxedMrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<<8", 0.97, 100, 540)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("SPECIMEN", doc.getLastName());
        assertEquals("MARIA", doc.getFirstName());
        assertEquals("MARIA SPECIMEN", doc.getFullName());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        assertFalse((Boolean) doc.getValidation().get("valid"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue("Expected MRZ_NAME_SEPARATOR_MISSING in " + reasons, reasons.contains("MRZ_NAME_SEPARATOR_MISSING"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void line1MissingDoubleChevronWithoutMatchingVisualLeavesLastNameAndFullNameNull() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.95, 100, 50, 250, 70),
                boxedBlock("Given names", 0.95, 100, 160, 220, 180),
                boxedBlock("MARIA", 0.99, 100, 185, 200, 205)
        ));
        raw.setMrzCandidates(Arrays.asList(
                boxedMrz("PPAUTSPECIMENMARIA", 0.97, 100, 500),
                boxedMrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<<8", 0.97, 100, 540)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertNull("lastName must be null when << is missing and visual surname absent", doc.getLastName());
        assertNull("fullName must be null when << is missing and visual surname absent", doc.getFullName());
        assertFalse("ACCEPTED".equals(doc.getValidation().get("status")));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue("Expected MRZ_NAME_SEPARATOR_MISSING in " + reasons, reasons.contains("MRZ_NAME_SEPARATOR_MISSING"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void genuineSingleNameHolderWithDoubleChevronAndFillersIsNotFlagged() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 100, 50, 250, 70),
                boxedBlock("Surname", 0.99, 100, 100, 200, 120),
                boxedBlock("SUKARNO", 0.99, 100, 125, 250, 145)
        ));
        raw.setMrzCandidates(Arrays.asList(
                boxedMrz("P<MYSSUKARNO<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<", 0.98, 100, 500),
                boxedMrz("K012345678MYS9003152M3309140<<<<<<<<<<<<<<04", 0.98, 100, 540)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("SUKARNO", doc.getLastName());
        assertNull(doc.getFirstName());
        assertNull(doc.getMiddleName());
        assertEquals("SUKARNO", doc.getFullName());
        assertEquals("ACCEPTED", doc.getValidation().get("status"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertFalse(reasons.contains("MRZ_NAME_SEPARATOR_MISSING"));
        assertFalse(reasons.contains("MRZ_SINGLE_NAME_UNCONFIRMED"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void trailingFillersWithoutInteriorDoubleChevronNeverAcceptedAsSingleName() {
        for (String badLine1 : new String[]{
                "P<MYSTANJOHNWEI<<<<<<",
                "P<MYSTAN<JOHN<WEI<<<<<<"
        }) {
            ProviderExtractionResult raw = new ProviderExtractionResult();
            raw.setProviderName("PADDLE_OCR");
            raw.setTextBlocks(Collections.singletonList(boxedBlock("PASSPORT", 0.99, 100, 50, 250, 70)));
            raw.setMrzCandidates(Arrays.asList(
                    boxedMrz(badLine1, 0.98, 100, 500),
                    boxedMrz("K012345678MYS9003152M3309140<<<<<<<<<<<<<<04", 0.98, 100, 540)
            ));

            NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
            assertFalse("Must never be ACCEPTED for " + badLine1,
                    "ACCEPTED".equals(doc.getValidation().get("status")));
            List<String> reasons = (List<String>) doc.getValidation().get("reasons");
            assertTrue("Expected NAME_NOT_CONFIRMED, MRZ_SINGLE_NAME_UNCONFIRMED or MRZ_NAME_SEPARATOR_MISSING for " + badLine1 + ", got " + reasons,
                    reasons.contains("NAME_NOT_CONFIRMED")
                            || reasons.contains("MRZ_SINGLE_NAME_UNCONFIRMED")
                            || reasons.contains("MRZ_NAME_SEPARATOR_MISSING"));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void mrzNoGivenNameWithVisualGivenNameRequiresReview() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 100, 50, 250, 70),
                boxedBlock("Surname", 0.99, 100, 100, 200, 120),
                boxedBlock("SUKARNO", 0.99, 100, 125, 250, 145),
                boxedBlock("Given names", 0.99, 100, 160, 220, 180),
                boxedBlock("AHMAD", 0.99, 100, 185, 200, 205)
        ));
        raw.setMrzCandidates(Arrays.asList(
                boxedMrz("P<MYSSUKARNO<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<", 0.98, 100, 500),
                boxedMrz("K012345678MYS9003152M3309140<<<<<<<<<<<<<<04", 0.98, 100, 540)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        assertFalse((Boolean) doc.getValidation().get("valid"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void passportWithoutVisualSurnameRequiresReviewWithNameNotConfirmed() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Collections.singletonList(boxedBlock("PASSPORT", 0.99, 100, 50, 250, 70)));
        raw.setMrzCandidates(Arrays.asList(
                boxedMrz("P<AUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<<", 0.98, 100, 500),
                boxedMrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<8", 0.98, 100, 540)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("SPECIMEN", doc.getLastName());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        assertFalse((Boolean) doc.getValidation().get("valid"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue("Expected NAME_NOT_CONFIRMED in " + reasons, reasons.contains("NAME_NOT_CONFIRMED"));
    }

    @Test
    public void passportWithMatchingVisualSurnameIsAccepted() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 100, 50, 250, 70),
                boxedBlock("Surname", 0.99, 100, 100, 200, 120),
                boxedBlock("SPECIMEN", 0.99, 100, 125, 250, 145)
        ));
        raw.setMrzCandidates(Arrays.asList(
                boxedMrz("P<AUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<<", 0.98, 100, 500),
                boxedMrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<8", 0.98, 100, 540)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("SPECIMEN", doc.getLastName());
        assertEquals("ACCEPTED", doc.getValidation().get("status"));
        assertTrue((Boolean) doc.getValidation().get("valid"));
    }

    @Test
    public void visualZoneGivenNamesSplitsFirstAndMiddleLikeMrz() {
        PassportParser parser = new PassportParser();
        List<OcrTextBlock> blocks = Arrays.asList(
                boxedBlock("Surname", 0.99, 100, 100, 200, 120),
                boxedBlock("TAN", 0.99, 100, 125, 200, 145),
                boxedBlock("Given names", 0.99, 100, 160, 240, 180),
                boxedBlock("JOHN WEI", 0.99, 100, 185, 240, 205)
        );
        ParsedDocumentData data = parser.parseVisualZone(blocks);
        assertEquals("TAN", data.getLastName());
        assertEquals("JOHN", data.getFirstName());
        assertEquals("WEI", data.getMiddleName());
        assertEquals("JOHN WEI TAN", data.getFullName());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void line1RefineMismatchRequiresVisualConfirmationForAccepted() {
        MrzCandidate l1 = boxedMrz("P<AUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<<", 0.96, 100, 500);
        l1.setRefinedText("P<AUTSPECTMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<<");
        l1.setRefinedConfidence(0.89);
        l1.setRefineMismatch(Boolean.TRUE);
        MrzCandidate l2 = boxedMrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<8", 0.97, 100, 540);

        // Without visual given name confirming -> REVIEW_REQUIRED with MRZ_REFINE_MISMATCH
        ProviderExtractionResult unconfirmed = new ProviderExtractionResult();
        unconfirmed.setProviderName("PADDLE_OCR");
        unconfirmed.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 100, 50, 250, 70),
                boxedBlock("Surname", 0.99, 100, 100, 200, 120),
                boxedBlock("SPECIMEN", 0.99, 100, 125, 250, 145)
        ));
        unconfirmed.setMrzCandidates(Arrays.asList(l1, l2));
        NormalizedDocument unconfDoc = service.interpret(new DocumentExtractionRequest(), unconfirmed);
        assertEquals("REVIEW_REQUIRED", unconfDoc.getValidation().get("status"));
        assertTrue(((List<String>) unconfDoc.getValidation().get("reasons")).contains("MRZ_REFINE_MISMATCH"));

        // With both visual surname and given name matching -> ACCEPTED
        ProviderExtractionResult confirmed = new ProviderExtractionResult();
        confirmed.setProviderName("PADDLE_OCR");
        confirmed.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 100, 50, 250, 70),
                boxedBlock("Surname", 0.99, 100, 100, 200, 120),
                boxedBlock("SPECIMEN", 0.99, 100, 125, 250, 145),
                boxedBlock("Given names", 0.99, 100, 160, 220, 180),
                boxedBlock("MARIA", 0.99, 100, 185, 200, 205)
        ));
        confirmed.setMrzCandidates(Arrays.asList(l1, l2));
        NormalizedDocument confDoc = service.interpret(new DocumentExtractionRequest(), confirmed);
        assertEquals("ACCEPTED", confDoc.getValidation().get("status"));
        assertTrue((Boolean) confDoc.getValidation().get("valid"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void krSidewaysVisualZoneRejectsCountryCodeKorAndGarbageIaoAsNames() {
        PassportParser parser = new PassportParser();
        List<OcrTextBlock> blocks = Arrays.asList(
                boxedBlock("/Surname", 0.9721, 871, 576, 899, 684),
                boxedBlock("HONG", 0.9987, 839, 577, 874, 678),
                boxedBlock("olS/Given names", 0.8609, 805, 577, 827, 730),
                boxedBlock("GILSOON", 0.9983, 767, 575, 803, 727),
                boxedBlock("/Country code", 0.9573, 935, 695, 972, 900),
                boxedBlock("KOR", 0.9983, 906, 694, 943, 776),
                boxedBlock("IAO", 0.6944, 692, 777, 835, 1190)
        );
        ParsedDocumentData data = parser.parseVisualZone(blocks);
        assertFalse("Country code KOR must not be returned as lastName", "KOR".equals(data.getLastName()));
        assertFalse("Watermark/garbage IAO must not be returned as firstName", "IAO".equals(data.getFirstName()));
        assertNull("lastName should be null when only KOR matched", data.getLastName());
        assertNull("firstName should be null when only IAO matched", data.getFirstName());
        assertFalse("Expected rejection reason in " + data.getReasons(), data.getReasons().isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void damagedLine1NeverStopsLine2FromParsingAndReportsExpired() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Collections.singletonList(boxedBlock("PASSPORT", 0.99, 100, 50, 250, 70)));
        raw.setMrzCandidates(Arrays.asList(
                boxedMrz("PUTOERIKSSONANNAMARIA", 0.95, 100, 500),
                boxedMrz("L898902C36UTO7408122F1204159ZE184226B<<<<<10", 0.95, 100, 540)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("L898902C3", doc.getDocumentNumber());
        assertEquals("UTO", doc.getNationality());
        assertEquals("1974-08-12", doc.getDateOfBirth());
        assertEquals("F", doc.getGender());
        assertEquals("2012-04-15", doc.getExpiryDate());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue("Expected EXPIRED in " + reasons, reasons.contains("EXPIRED"));

        // Even a severely truncated line 1 (< 18 chars) must NOT stop line 2 from being parsed
        ProviderExtractionResult shortL1 = new ProviderExtractionResult();
        shortL1.setProviderName("PADDLE_OCR");
        shortL1.setTextBlocks(Collections.singletonList(boxedBlock("PASSPORT", 0.99, 100, 50, 250, 70)));
        shortL1.setMrzCandidates(Arrays.asList(
                boxedMrz("PUTO", 0.80, 100, 500),
                boxedMrz("L898902C36UTO7408122F1204159ZE184226B<<<<<10", 0.95, 100, 540)
        ));

        NormalizedDocument doc2 = service.interpret(new DocumentExtractionRequest(), shortL1);
        assertEquals("L898902C3", doc2.getDocumentNumber());
        assertEquals("UTO", doc2.getNationality());
        assertEquals("1974-08-12", doc2.getDateOfBirth());
        assertEquals("F", doc2.getGender());
        assertEquals("2012-04-15", doc2.getExpiryDate());
        assertEquals("REVIEW_REQUIRED", doc2.getValidation().get("status"));
        List<String> reasons2 = (List<String>) doc2.getValidation().get("reasons");
        assertTrue("Expected EXPIRED in " + reasons2, reasons2.contains("EXPIRED"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void myKadMultiLineNamesOneTwoAndThreeLinesIncludingConnectors() {
        ServiceConfig cfg = new ServiceConfig();
        ReflectionTestUtils.setField(cfg, "myKadGenderConflictPrefer", "IC_PARITY");
        MyKadProfile profile = new MyKadProfile(cfg);
        DocumentValidationService valSvc = new DocumentValidationService(cfg);
        com.ubicompsystem.document.parser.profile.ClassificationResult cls =
                new com.ubicompsystem.document.parser.profile.ClassificationResult();
        cls.setMatchedProfile(profile);
        cls.setDocumentType(com.ubicompsystem.document.model.DocumentType.MYKAD);
        cls.setConfidence(1.0);

        // 1-line name
        ParsedDocumentData one = profile.parse(Arrays.asList(
                new OcrTextBlock("MYKAD", 0.99, null),
                new OcrTextBlock("900101-14-5679", 0.99, null),
                new OcrTextBlock("TAN WEI MING", 0.98, null),
                new OcrTextBlock("NO. 12 JALAN BUNGA", 0.95, null),
                new OcrTextBlock("50450 KUALA LUMPUR", 0.95, null),
                new OcrTextBlock("WARGANEGARA", 0.99, null),
                new OcrTextBlock("LELAKI", 0.99, null)
        ));
        assertEquals("TAN WEI MING", one.getFullName());
        assertEquals("NO. 12 JALAN BUNGA, 50450 KUALA LUMPUR", one.getAddress());
        java.util.Map<String, Object> oneVal = valSvc.validate(one, cls, null, Collections.<java.util.Map<String, Object>>emptyList());
        assertEquals("REVIEW_REQUIRED", oneVal.get("status"));
        assertTrue(((List<String>) oneVal.get("reasons")).contains("NAME_NOT_CONFIRMED"));
        assertFalse(((List<String>) oneVal.get("reasons")).contains("MYKAD_NAME_ADDRESS_AMBIGUOUS"));

        // 2-line name with BIN
        ParsedDocumentData twoBin = profile.parse(Arrays.asList(
                new OcrTextBlock("MYKAD", 0.99, null),
                new OcrTextBlock("900101-14-5679", 0.99, null),
                new OcrTextBlock("MUHAMMAD AMIRUL HAKIM", 0.98, null),
                new OcrTextBlock("BIN ABDULLAH SANI", 0.98, null),
                new OcrTextBlock("NO. 15 JALAN MAWAR", 0.95, null),
                new OcrTextBlock("43000 KAJANG SELANGOR", 0.95, null),
                new OcrTextBlock("WARGANEGARA", 0.99, null),
                new OcrTextBlock("LELAKI", 0.99, null)
        ));
        assertEquals("MUHAMMAD AMIRUL HAKIM BIN ABDULLAH SANI", twoBin.getFullName());
        assertEquals("NO. 15 JALAN MAWAR, 43000 KAJANG SELANGOR", twoBin.getAddress());

        // 2-line name with A/P
        ParsedDocumentData twoAp = profile.parse(Arrays.asList(
                new OcrTextBlock("MYKAD", 0.99, null),
                new OcrTextBlock("920512-08-5124", 0.99, null),
                new OcrTextBlock("PRIYA DARSHINI", 0.98, null),
                new OcrTextBlock("A/P SUBRAMANIAM", 0.98, null),
                new OcrTextBlock("LOT 45 TAMAN JAYA", 0.95, null),
                new OcrTextBlock("30000 IPOH PERAK", 0.95, null),
                new OcrTextBlock("WARGANEGARA", 0.99, null),
                new OcrTextBlock("PEREMPUAN", 0.99, null)
        ));
        assertEquals("PRIYA DARSHINI A/P SUBRAMANIAM", twoAp.getFullName());
        assertEquals("LOT 45 TAMAN JAYA, 30000 IPOH PERAK", twoAp.getAddress());

        // 3-line name with BINTI
        ParsedDocumentData threeBinti = profile.parse(Arrays.asList(
                new OcrTextBlock("MYKAD", 0.99, null),
                new OcrTextBlock("950320-10-5432", 0.99, null),
                new OcrTextBlock("SITI NUR AISYAH", 0.98, null),
                new OcrTextBlock("BINTI MOHAMMAD", 0.98, null),
                new OcrTextBlock("SHAHRIZAL", 0.98, null),
                new OcrTextBlock("NO 8 LORONG MELOR 3", 0.95, null),
                new OcrTextBlock("47500 SUBANG JAYA SELANGOR", 0.95, null),
                new OcrTextBlock("WARGANEGARA", 0.99, null),
                new OcrTextBlock("PEREMPUAN", 0.99, null)
        ));
        assertEquals("SITI NUR AISYAH BINTI MOHAMMAD SHAHRIZAL", threeBinti.getFullName());
        assertEquals("NO 8 LORONG MELOR 3, 47500 SUBANG JAYA SELANGOR", threeBinti.getAddress());

        // 3-line name with A/L
        ParsedDocumentData threeAl = profile.parse(Arrays.asList(
                new OcrTextBlock("MYKAD", 0.99, null),
                new OcrTextBlock("880715-07-5231", 0.99, null),
                new OcrTextBlock("KAVIN RAJ", 0.98, null),
                new OcrTextBlock("A/L KRISHNAMURTHY", 0.98, null),
                new OcrTextBlock("NAIR", 0.98, null),
                new OcrTextBlock("BLK B-12-03 APT MELATI", 0.95, null),
                new OcrTextBlock("11700 PENANG", 0.95, null),
                new OcrTextBlock("WARGANEGARA", 0.99, null),
                new OcrTextBlock("LELAKI", 0.99, null)
        ));
        assertEquals("KAVIN RAJ A/L KRISHNAMURTHY NAIR", threeAl.getFullName());
        assertEquals("BLK B-12-03 APT MELATI, 11700 PENANG", threeAl.getAddress());

        // Ambiguous line (no clear address marker separating multi-line block) -> REVIEW_REQUIRED
        ParsedDocumentData ambig = profile.parse(Arrays.asList(
                new OcrTextBlock("MYKAD", 0.99, null),
                new OcrTextBlock("900101-14-5679", 0.99, null),
                new OcrTextBlock("ALI BIN ABU", 0.98, null),
                new OcrTextBlock("SERI KEMBANGAN", 0.96, null),
                new OcrTextBlock("WARGANEGARA", 0.99, null),
                new OcrTextBlock("LELAKI", 0.99, null)
        ));
        java.util.Map<String, Object> ambigVal = valSvc.validate(ambig, cls, null, Collections.<java.util.Map<String, Object>>emptyList());
        assertEquals("REVIEW_REQUIRED", ambigVal.get("status"));
        List<String> ambigReasons = (List<String>) ambigVal.get("reasons");
        assertTrue("Expected MYKAD_NAME_ADDRESS_AMBIGUOUS in " + ambigReasons, ambigReasons.contains("MYKAD_NAME_ADDRESS_AMBIGUOUS"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void myKadRejectsGdwKampungAddressInsideNameAndRequiresConnectorForMultiLineAccepted() {
        ServiceConfig cfg = new ServiceConfig();
        ReflectionTestUtils.setField(cfg, "myKadGenderConflictPrefer", "IC_PARITY");
        MyKadProfile profile = new MyKadProfile(cfg);
        DocumentValidationService valSvc = new DocumentValidationService(cfg);
        com.ubicompsystem.document.parser.profile.ClassificationResult cls =
                new com.ubicompsystem.document.parser.profile.ClassificationResult();
        cls.setMatchedProfile(profile);
        cls.setDocumentType(com.ubicompsystem.document.model.DocumentType.MYKAD);
        cls.setConfidence(1.0);

        // Case 1: GDW KAMPUNG CONTOH (address word in middle of line) + 2 name lines without BIN/BINTI/A/L/A/P
        ParsedDocumentData spaced = profile.parse(Arrays.asList(
                new OcrTextBlock("MYKAD", 0.99, null),
                new OcrTextBlock("900101-12-5679", 0.99, null),
                new OcrTextBlock("DANIEL MARCUS JAMES", 0.98, null),
                new OcrTextBlock("TESTERSON", 0.98, null),
                new OcrTextBlock("GDW KAMPUNG CONTOH", 0.97, null),
                new OcrTextBlock("89500 PENAMPANG", 0.97, null),
                new OcrTextBlock("SABAH", 0.97, null),
                new OcrTextBlock("WARGANEGARA", 0.99, null),
                new OcrTextBlock("LELAKI", 0.99, null)
        ));
        assertFalse("fullName must NOT contain GDW KAMPUNG CONTOH: " + spaced.getFullName(),
                spaced.getFullName() != null && spaced.getFullName().contains("KAMPUNG"));
        assertEquals("DANIEL MARCUS JAMES TESTERSON", spaced.getFullName());
        assertTrue("address should start with GDW KAMPUNG CONTOH: " + spaced.getAddress(),
                spaced.getAddress() != null && spaced.getAddress().startsWith("GDW KAMPUNG CONTOH"));
        java.util.Map<String, Object> spacedVal = valSvc.validate(spaced, cls, null, Collections.<java.util.Map<String, Object>>emptyList());
        assertEquals("REVIEW_REQUIRED", spacedVal.get("status"));
        assertTrue(((List<String>) spacedVal.get("reasons")).contains("MYKAD_NAME_ADDRESS_AMBIGUOUS"));

        // Case 2: Same layout with spaces lost in address line (GDWKAMPUNGCONTOH)
        ParsedDocumentData noSpace = profile.parse(Arrays.asList(
                new OcrTextBlock("MYKAD", 0.99, null),
                new OcrTextBlock("900101-12-5679", 0.99, null),
                new OcrTextBlock("DANIEL MARCUS JAMES", 0.98, null),
                new OcrTextBlock("TESTERSON", 0.98, null),
                new OcrTextBlock("GDWKAMPUNGCONTOH", 0.97, null),
                new OcrTextBlock("89500 PENAMPANG", 0.97, null),
                new OcrTextBlock("SABAH", 0.97, null),
                new OcrTextBlock("WARGANEGARA", 0.99, null),
                new OcrTextBlock("LELAKI", 0.99, null)
        ));
        assertFalse("fullName must NOT contain GDWKAMPUNGCONTOH: " + noSpace.getFullName(),
                noSpace.getFullName() != null && noSpace.getFullName().contains("KAMPUNG"));
        java.util.Map<String, Object> noSpaceVal = valSvc.validate(noSpace, cls, null, Collections.<java.util.Map<String, Object>>emptyList());
        assertEquals("REVIEW_REQUIRED", noSpaceVal.get("status"));
        assertTrue(((List<String>) noSpaceVal.get("reasons")).contains("MYKAD_NAME_ADDRESS_AMBIGUOUS"));

        // Case 3: Multi-line name WITH BIN followed directly by recognized address -> ACCEPTED
        ParsedDocumentData linked = profile.parse(Arrays.asList(
                new OcrTextBlock("MYKAD", 0.99, null),
                new OcrTextBlock("900101-14-5679", 0.99, null),
                new OcrTextBlock("MUHAMMAD AMIRUL HAKIM", 0.98, null),
                new OcrTextBlock("BIN ABDULLAH SANI", 0.98, null),
                new OcrTextBlock("GDW KAMPUNG CONTOH", 0.97, null),
                new OcrTextBlock("89500 PENAMPANG SABAH", 0.97, null),
                new OcrTextBlock("WARGANEGARA", 0.99, null),
                new OcrTextBlock("LELAKI", 0.99, null)
        ));
        assertEquals("MUHAMMAD AMIRUL HAKIM BIN ABDULLAH SANI", linked.getFullName());
        java.util.Map<String, Object> linkedVal = valSvc.validate(linked, cls, null, Collections.<java.util.Map<String, Object>>emptyList());
        assertEquals("REVIEW_REQUIRED", linkedVal.get("status"));
        assertTrue(((List<String>) linkedVal.get("reasons")).contains("NAME_NOT_CONFIRMED"));
        assertFalse(((List<String>) linkedVal.get("reasons")).contains("MYKAD_NAME_ADDRESS_AMBIGUOUS"));

        // Case 4: Single name line followed directly by GDWKAMPUNGCONTOH -> ACCEPTED
        ParsedDocumentData single = profile.parse(Arrays.asList(
                new OcrTextBlock("MYKAD", 0.99, null),
                new OcrTextBlock("900101-14-5679", 0.99, null),
                new OcrTextBlock("TAN WEI MING", 0.98, null),
                new OcrTextBlock("GDWKAMPUNGCONTOH", 0.97, null),
                new OcrTextBlock("89500 PENAMPANG SABAH", 0.97, null),
                new OcrTextBlock("WARGANEGARA", 0.99, null),
                new OcrTextBlock("LELAKI", 0.99, null)
        ));
        assertEquals("TAN WEI MING", single.getFullName());
        java.util.Map<String, Object> singleVal = valSvc.validate(single, cls, null, Collections.<java.util.Map<String, Object>>emptyList());
        assertEquals("REVIEW_REQUIRED", singleVal.get("status"));
        assertTrue(((List<String>) singleVal.get("reasons")).contains("NAME_NOT_CONFIRMED"));
        assertFalse(((List<String>) singleVal.get("reasons")).contains("MYKAD_NAME_ADDRESS_AMBIGUOUS"));
    }

    @Test
    public void uprightNormalizerProducesIdenticalMyKadFieldsAt0_90_180_270_Plus6_Minus6() {
        List<OcrTextBlock> base = Arrays.asList(
                boxedBlock("KAD PENGENALAN MALAYSIA", 0.99, 40, 40, 420, 65),
                boxedBlock("900101-14-5679", 0.99, 40, 100, 300, 125),
                boxedBlock("MUHAMMAD AMIRUL", 0.98, 40, 160, 310, 185),
                boxedBlock("BIN ABDULLAH", 0.98, 40, 210, 240, 235),
                boxedBlock("NO. 12 JALAN BUNGA", 0.96, 40, 270, 350, 295),
                boxedBlock("50450 KUALA LUMPUR", 0.96, 40, 320, 360, 345),
                boxedBlock("WARGANEGARA", 0.99, 40, 390, 240, 415),
                boxedBlock("LELAKI", 0.99, 40, 435, 130, 460)
        );
        double w = 800.0, h = 500.0;
        for (int deg : new int[]{0, 90, 180, 270, 6, -6}) {
            List<OcrTextBlock> rotated = rotateAndReverseBlocks(base, deg, w, h);
            ProviderExtractionResult raw = new ProviderExtractionResult();
            raw.setProviderName("PADDLE_OCR");
            raw.setTextBlocks(rotated);
            NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
            assertEquals("deg=" + deg + " documentType", "MYKAD", doc.getDocumentType());
            assertEquals("deg=" + deg + " documentNumber", "900101-14-5679", doc.getDocumentNumber());
            assertEquals("deg=" + deg + " fullName", "MUHAMMAD AMIRUL BIN ABDULLAH", doc.getFullName());
            assertEquals("deg=" + deg + " address", "NO. 12 JALAN BUNGA, 50450 KUALA LUMPUR", doc.getAddress());
            assertEquals("deg=" + deg + " nationality", "MYS", doc.getNationality());
            assertEquals("deg=" + deg + " gender", "M", doc.getGender());
            assertEquals("deg=" + deg + " dateOfBirth", "1990-01-01", doc.getDateOfBirth());
            assertEquals("deg=" + deg + " status", "REVIEW_REQUIRED", doc.getValidation().get("status"));
            assertTrue("deg=" + deg + " expected NAME_NOT_CONFIRMED",
                    ((List<String>) doc.getValidation().get("reasons")).contains("NAME_NOT_CONFIRMED"));
            assertFalse("deg=" + deg + " unexpected MYKAD_NAME_ADDRESS_AMBIGUOUS",
                    ((List<String>) doc.getValidation().get("reasons")).contains("MYKAD_NAME_ADDRESS_AMBIGUOUS"));
        }
    }

    private static List<OcrTextBlock> rotateAndReverseBlocks(List<OcrTextBlock> blocks, int deg, double w, double h) {
        double rad = Math.toRadians(deg);
        double cos = Math.cos(rad);
        double sin = Math.sin(rad);
        double cx = w / 2.0, cy = h / 2.0;
        java.util.List<OcrTextBlock> out = new java.util.ArrayList<OcrTextBlock>();
        for (OcrTextBlock b : blocks) {
            java.util.List<List<Double>> rbox = new java.util.ArrayList<List<Double>>();
            for (List<Double> pt : b.getBoundingBox()) {
                double dx = pt.get(0) - cx;
                double dy = pt.get(1) - cy;
                double nx = cx + dx * cos - dy * sin;
                double ny = cy + dx * sin + dy * cos;
                rbox.add(Arrays.asList(nx, ny));
            }
            out.add(new OcrTextBlock(b.getText(), b.getConfidence(), rbox));
        }
        if (deg == 90 || deg == 180) {
            Collections.reverse(out);
        }
        return out;
    }

    @Test
    public void myKadIgnoresHeaderAndPhotoColumnTextAcrossAllOrientations() {
        List<OcrTextBlock> withExtras = Arrays.asList(
                boxedBlock("KAD PENGENALAN MALAYSIA", 0.99, 40, 40, 420, 65),
                boxedBlock("TEST CARD", 0.99, 520, 40, 720, 65),
                boxedBlock("900101-14-5679", 0.99, 40, 100, 300, 125),
                boxedBlock("MUHAMMAD AMIRUL", 0.98, 40, 160, 310, 185),
                boxedBlock("NO PHOTO", 0.98, 560, 160, 720, 185),
                boxedBlock("BIN ABDULLAH", 0.98, 40, 210, 240, 235),
                boxedBlock("NO. 12 JALAN BUNGA", 0.96, 40, 270, 350, 295),
                boxedBlock("50450 KUALA LUMPUR", 0.96, 40, 320, 360, 345),
                boxedBlock("WARGANEGARA", 0.99, 40, 390, 240, 415),
                boxedBlock("LELAKI", 0.99, 40, 435, 130, 460)
        );
        List<OcrTextBlock> withoutExtras = Arrays.asList(
                boxedBlock("KAD PENGENALAN MALAYSIA", 0.99, 40, 40, 420, 65),
                boxedBlock("900101-14-5679", 0.99, 40, 100, 300, 125),
                boxedBlock("MUHAMMAD AMIRUL", 0.98, 40, 160, 310, 185),
                boxedBlock("BIN ABDULLAH", 0.98, 40, 210, 240, 235),
                boxedBlock("NO. 12 JALAN BUNGA", 0.96, 40, 270, 350, 295),
                boxedBlock("50450 KUALA LUMPUR", 0.96, 40, 320, 360, 345),
                boxedBlock("WARGANEGARA", 0.99, 40, 390, 240, 415),
                boxedBlock("LELAKI", 0.99, 40, 435, 130, 460)
        );

        double w = 800.0, h = 500.0;
        for (int deg : new int[]{0, 90, 180, 270, 6, -6}) {
            for (boolean extras : new boolean[]{false, true}) {
                List<OcrTextBlock> input = rotateAndReverseBlocks(extras ? withExtras : withoutExtras, deg, w, h);
                ProviderExtractionResult raw = new ProviderExtractionResult();
                raw.setProviderName("PADDLE_OCR");
                raw.setTextBlocks(input);
                NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
                String tag = "deg=" + deg + " extras=" + extras;
                assertEquals(tag + " documentType", "MYKAD", doc.getDocumentType());
                assertEquals(tag + " documentNumber", "900101-14-5679", doc.getDocumentNumber());
                assertEquals(tag + " fullName", "MUHAMMAD AMIRUL BIN ABDULLAH", doc.getFullName());
                assertEquals(tag + " address", "NO. 12 JALAN BUNGA, 50450 KUALA LUMPUR", doc.getAddress());
                assertEquals(tag + " status", "REVIEW_REQUIRED", doc.getValidation().get("status"));
                assertTrue(tag + " expected NAME_NOT_CONFIRMED",
                        ((List<String>) doc.getValidation().get("reasons")).contains("NAME_NOT_CONFIRMED"));
                assertFalse(tag + " unexpected MYKAD_NAME_ADDRESS_AMBIGUOUS",
                        ((List<String>) doc.getValidation().get("reasons")).contains("MYKAD_NAME_ADDRESS_AMBIGUOUS"));
            }
        }
    }

    @Test
    public void myKadWithOnlyHeaderAndPhotoColumnTextReturnsNullNameAndReviewRequired() {
        List<OcrTextBlock> blocks = Arrays.asList(
                boxedBlock("KAD PENGENALAN MALAYSIA", 0.99, 40, 40, 420, 65),
                boxedBlock("TEST CARD", 0.99, 520, 40, 720, 65),
                boxedBlock("900101-14-5679", 0.99, 40, 100, 300, 125),
                boxedBlock("NO PHOTO", 0.98, 560, 160, 720, 185),
                boxedBlock("NO. 12 JALAN BUNGA", 0.96, 40, 270, 350, 295),
                boxedBlock("50450 KUALA LUMPUR", 0.96, 40, 320, 360, 345),
                boxedBlock("WARGANEGARA", 0.99, 40, 390, 240, 415),
                boxedBlock("LELAKI", 0.99, 40, 435, 130, 460)
        );
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(blocks);
        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertNull("Header/photo text must not become fullName", doc.getFullName());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        assertFalse((Boolean) doc.getValidation().get("valid"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void passportGenderRejectsMinistryOfForeignAffairsAndPrefersMrzOnConflict() {
        // 1. "MINISTRY OF FOREIGN AFFAIRS" below /Sex must NOT be parsed as gender 'M'
        PassportParser parser = new PassportParser();
        List<OcrTextBlock> blocks = Arrays.asList(
                boxedBlock("/Sex", 0.8390, 671, 400, 720, 420),
                boxedBlock("MINISTRY OF FOREIGN AFFAIRS", 0.9430, 671, 430, 990, 455)
        );
        ParsedDocumentData vis = parser.parseVisualZone(blocks);
        assertNull("MINISTRY OF FOREIGN AFFAIRS must not be parsed as gender M", vis.getGender());

        // 2. When a valid separate visual gender 'M' conflicts with MRZ 'F' (even when MRZ is unvalidated & lower conf),
        //    keep MRZ value 'F' and report FIELD_DISCREPANCY.
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 100, 50, 250, 70),
                boxedBlock("/Sex", 0.95, 100, 200, 160, 220),
                boxedBlock("M", 0.99, 100, 225, 130, 248)
        ));
        raw.setMrzCandidates(Arrays.asList(
                boxedMrz("PMKORHONG<<GILSOON<<<<<<<<<<<<<<<<<<<<<<<<<<<<", 0.88, 100, 500),
                boxedMrz("M123A45670K0R8702010F3008150V20000000000000000", 0.90, 100, 540)
        ));
        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("F", doc.getGender());
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue("Expected FIELD_DISCREPANCY in " + reasons, reasons.contains("FIELD_DISCREPANCY"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void myKadIsNeverAcceptedAndAlwaysIncludesNameNotConfirmed() {
        ServiceConfig cfg = new ServiceConfig();
        ReflectionTestUtils.setField(cfg, "myKadGenderConflictPrefer", "IC_PARITY");
        MyKadProfile profile = new MyKadProfile(cfg);
        DocumentValidationService valSvc = new DocumentValidationService(cfg);
        com.ubicompsystem.document.parser.profile.ClassificationResult cls =
                new com.ubicompsystem.document.parser.profile.ClassificationResult();
        cls.setMatchedProfile(profile);
        cls.setDocumentType(com.ubicompsystem.document.model.DocumentType.MYKAD);
        cls.setConfidence(1.0);

        ParsedDocumentData data = profile.parse(Arrays.asList(
                new OcrTextBlock("MYKAD", 0.99, null),
                new OcrTextBlock("900101-14-5679", 0.99, null),
                new OcrTextBlock("TAN WEI MING", 0.98, null),
                new OcrTextBlock("NO. 12 JALAN BUNGA", 0.95, null),
                new OcrTextBlock("50450 KUALA LUMPUR", 0.95, null),
                new OcrTextBlock("WARGANEGARA", 0.99, null),
                new OcrTextBlock("LELAKI", 0.99, null)
        ));
        java.util.Map<String, Object> val = valSvc.validate(data, cls, null, Collections.<java.util.Map<String, Object>>emptyList());
        assertEquals("REVIEW_REQUIRED", val.get("status"));
        assertFalse((Boolean) val.get("valid"));
        List<String> reasons = (List<String>) val.get("reasons");
        assertTrue("Expected NAME_NOT_CONFIRMED in " + reasons, reasons.contains("NAME_NOT_CONFIRMED"));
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
