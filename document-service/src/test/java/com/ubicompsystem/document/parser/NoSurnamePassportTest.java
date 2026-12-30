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
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class NoSurnamePassportTest {

    private static final String VALID_L2 = "A123456784MYS0203063F3108088<<<<<<<<<<<<<<<4";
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

        List<DocumentProfile> profiles = Arrays.<DocumentProfile>asList(
                new PassportProfile(),
                new MyKadProfile(config),
                new NricProfile(),
                new PhilSysProfile(),
                new KtpProfile()
        );
        service = new DocumentInterpretationService(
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
    @SuppressWarnings("unchecked")
    public void malaysianPassportWithoutSurnameBintiBinAlAndChineseStyleAccepted() {
        String[][] cases = new String[][]{
                {"P<MYSAINA<CONTOH<BINTI<UJIAN<<<<<<<<<<<<<<<<", "AINA CONTOH BINTI UJIAN", "Nama/Name", "P-F"},
                {"P<MYSAMIR<CONTOH<BIN<UJIAN<<<<<<<<<<<<<<<<<<", "AMIR CONTOH BIN UJIAN", "Nama", "L-M"},
                {"P<MYSRINA<CONTOH<A<L<SURAJ<<<<<<<<<<<<<<<<<<", "RINA CONTOH A/L SURAJ", "Name", "P/F"},
                {"P<MYSLIM<MEI<LING<<<<<<<<<<<<<<<<<<<<<<<<<<<", "LIM MEI LING", "Full Name", "L/M"}
        };

        for (String[] tc : cases) {
            String l1 = tc[0];
            String printedName = tc[1];
            String nameLabel = tc[2];
            String printedSex = tc[3];
            String expectedSex = printedSex.endsWith("F") ? "F" : "M";
            String l2 = VALID_L2.replace("0203063F", "0203063" + expectedSex);
            // Recompute composite check digit when sex changed to M
            if ("M".equals(expectedSex)) {
                l2 = l2.substring(0, 43) + computeCheckDigit(l2.substring(0, 10) + l2.substring(13, 20) + l2.substring(21, 43));
            }

            ProviderExtractionResult raw = new ProviderExtractionResult();
            raw.setProviderName("PADDLE_OCR");
            raw.setTextBlocks(Arrays.asList(
                    boxedBlock("PASSPORT", 0.99, 50, 20, 220, 45),
                    boxedBlock(nameLabel, 0.95, 250, 80, 420, 100),
                    boxedBlock(printedName, 0.96, 250, 105, 580, 130),
                    boxedBlock("Sex", 0.95, 250, 150, 310, 170),
                    boxedBlock(printedSex, 0.96, 250, 175, 310, 198),
                    boxedBlock("Date of birth", 0.95, 250, 215, 400, 235),
                    boxedBlock("06MAR 2002", 0.96, 250, 240, 400, 263),
                    boxedBlock("Date of issue", 0.95, 250, 280, 400, 300),
                    boxedBlock("08AUG2026", 0.96, 250, 305, 400, 328),
                    boxedBlock("Date of expiry", 0.95, 250, 345, 400, 365),
                    boxedBlock("08AUG2031", 0.96, 250, 370, 400, 393)
            ));
            raw.setMrzCandidates(Arrays.asList(
                    boxedMrz(l1, 0.95, 50, 500),
                    boxedMrz(l2, 0.97, 50, 540)
            ));

            NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
            assertEquals(printedName, doc.getFullName());
            assertNull(doc.getLastName());
            assertNull(doc.getFirstName());
            assertNull(doc.getMiddleName());
            assertEquals("2002-03-06", doc.getDateOfBirth());
            assertEquals("2026-08-08", doc.getIssueDate());
            assertEquals("2031-08-08", doc.getExpiryDate());
            assertEquals(expectedSex, doc.getGender());
            assertEquals("MYS", doc.getNationality());
            assertEquals("MYS", doc.getIssuingCountry());
            assertEquals(Boolean.TRUE, doc.getMrz().get("valid"));
            assertEquals(Boolean.TRUE, doc.getValidation().get("mrzChecksumValid"));
            assertEquals("ACCEPTED", doc.getValidation().get("status"));
            assertTrue((Boolean) doc.getValidation().get("valid"));

            List<String> reasons = (List<String>) doc.getValidation().get("reasons");
            assertFalse("Unexpected MRZ_NAME_SEPARATOR_MISSING in " + reasons, reasons.contains("MRZ_NAME_SEPARATOR_MISSING"));
            assertFalse("Unexpected NAME_NOT_CONFIRMED in " + reasons, reasons.contains("NAME_NOT_CONFIRMED"));
            assertFalse("Unexpected MISSING_REQUIRED_FIELD in " + reasons, reasons.contains("MISSING_REQUIRED_FIELD"));

            Map<String, Object> cls = (Map<String, Object>) doc.getValidation().get("classification");
            List<String> signals = (List<String>) cls.get("signals");
            assertTrue("Expected CONFIRMED_TD3_MRZ_CHECKSUM_VALID in " + signals,
                    signals.contains("CONFIRMED_TD3_MRZ_CHECKSUM_VALID"));
            assertFalse("Unexpected STRUCTURAL_TD3_MRZ_CHECKSUM_FAILED in " + signals,
                    signals.contains("STRUCTURAL_TD3_MRZ_CHECKSUM_FAILED"));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void oneLetterMismatchReturnsPrintedNameWithFieldDiscrepancyAndReviewRequired() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 50, 20, 220, 45),
                boxedBlock("Nama/Name", 0.95, 250, 80, 420, 100),
                boxedBlock("AINA CONTOH BINTI UJIAM", 0.96, 250, 105, 580, 130)
        ));
        raw.setMrzCandidates(Arrays.asList(
                boxedMrz("P<MYSAINA<CONTOH<BINTI<UJIAN<<<<<<<<<<<<<<<<", 0.95, 50, 500),
                boxedMrz(VALID_L2, 0.97, 50, 540)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("AINA CONTOH BINTI UJIAM", doc.getFullName());
        assertNull(doc.getLastName());
        assertNull(doc.getFirstName());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        assertTrue(((List<String>) doc.getValidation().get("reasons")).contains("FIELD_DISCREPANCY"));
        assertEquals(Boolean.TRUE, doc.getMrz().get("valid"));
        assertEquals(Boolean.TRUE, doc.getValidation().get("mrzChecksumValid"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void missingPrintedNameReturnsMrzNameWithNameNotConfirmedAndValidChecksums() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Collections.singletonList(
                boxedBlock("PASSPORT", 0.99, 50, 20, 220, 45)
        ));
        raw.setMrzCandidates(Arrays.asList(
                boxedMrz("P<MYSAINA<CONTOH<BINTI<UJIAN<<<<<<<<<<<<<<<<", 0.95, 50, 500),
                boxedMrz(VALID_L2, 0.97, 50, 540)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("AINA CONTOH BINTI UJIAN", doc.getFullName());
        assertNull(doc.getLastName());
        assertNull(doc.getFirstName());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue("Expected NAME_NOT_CONFIRMED in " + reasons, reasons.contains("NAME_NOT_CONFIRMED"));
        assertFalse("Unexpected MRZ_NAME_SEPARATOR_MISSING in " + reasons, reasons.contains("MRZ_NAME_SEPARATOR_MISSING"));
        assertFalse("Unexpected MISSING_REQUIRED_FIELD in " + reasons, reasons.contains("MISSING_REQUIRED_FIELD"));
        assertEquals(Boolean.TRUE, doc.getMrz().get("valid"));
        assertEquals(Boolean.TRUE, doc.getValidation().get("mrzChecksumValid"));
    }

    @Test
    public void sumameLabelConfusionAndExactBlockSurnameConfirmationWorkWithoutFuzzyMatching() {
        // 1. "Sumame" (rn -> m confusion) reads visual surname
        PassportParser parser = new PassportParser();
        ParsedDocumentData vis = parser.parseVisualZone(Arrays.asList(
                boxedBlock("1.Sumame", 0.95, 200, 100, 320, 120),
                boxedBlock("SPECIMEN", 0.99, 200, 125, 340, 148)
        ));
        assertEquals("SPECIMEN", vis.getLastName());

        // 2. Exact complete OCR block outside MRZ confirms MRZ surname
        ProviderExtractionResult exact = new ProviderExtractionResult();
        exact.setProviderName("PADDLE_OCR");
        exact.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 50, 20, 220, 45),
                boxedBlock("SPECIMEN", 0.99, 200, 125, 340, 148)
        ));
        exact.setMrzCandidates(Arrays.asList(
                boxedMrz("P<AUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<<", 0.96, 50, 500),
                boxedMrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<8", 0.97, 50, 540)
        ));
        NormalizedDocument exactDoc = service.interpret(new DocumentExtractionRequest(), exact);
        assertEquals("ACCEPTED", exactDoc.getValidation().get("status"));

        // 3. SPECTMEN vs SPECIMEN must NOT confirm (no fuzzy matching on names)
        ProviderExtractionResult fuzzy = new ProviderExtractionResult();
        fuzzy.setProviderName("PADDLE_OCR");
        fuzzy.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 50, 20, 220, 45),
                boxedBlock("SPECTMEN", 0.99, 200, 125, 340, 148)
        ));
        fuzzy.setMrzCandidates(Arrays.asList(
                boxedMrz("P<AUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<<", 0.96, 50, 500),
                boxedMrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<8", 0.97, 50, 540)
        ));
        NormalizedDocument fuzzyDoc = service.interpret(new DocumentExtractionRequest(), fuzzy);
        assertEquals("REVIEW_REQUIRED", fuzzyDoc.getValidation().get("status"));
        assertNotNull(fuzzyDoc.getValidation().get("reasons"));
    }

    private static char computeCheckDigit(String s) {
        int[] weights = {7, 3, 1};
        int sum = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int val = (c >= '0' && c <= '9') ? (c - '0') : ((c >= 'A' && c <= 'Z') ? (c - 'A' + 10) : 0);
            sum += val * weights[i % 3];
        }
        return (char) ('0' + (sum % 10));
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
