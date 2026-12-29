package com.ubicompsystem.document.parser.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.model.DocumentExtractionRequest;
import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.NormalizedDocument;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.model.ProviderExtractionResult;
import com.ubicompsystem.document.normalizer.DateNormalizer;
import com.ubicompsystem.document.parser.MrzParser;
import com.ubicompsystem.document.parser.NationalIdParser;
import com.ubicompsystem.document.parser.PassportParser;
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

public class Phase3bProfilesTest {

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
    public void nricCheckLetterTableDriven() {
        // S8076606H: weights 2,7,6,5,4,3,2 -> 16+0+42+30+24+0+12 = 124, 124%11=3 -> H
        NricProfile.NricValidationResult sValid = NricProfile.validateNric("S8076606H");
        assertEquals("S8076606H", sValid.getNormalizedNumber());
        assertFalse(sValid.isHasAmbiguousDigits());
        assertEquals(Boolean.TRUE, sValid.getCheckLetterValid());
        assertFalse(sValid.isPrefixUnvalidated());

        // Wrong check letter
        NricProfile.NricValidationResult sInvalid = NricProfile.validateNric("S8076606A");
        assertEquals(Boolean.FALSE, sInvalid.getCheckLetterValid());

        // T prefix (+4 offset): T0000001 -> 2+4=6, 6%11=6 -> E
        NricProfile.NricValidationResult tValid = NricProfile.validateNric("T0000001E");
        assertEquals(Boolean.TRUE, tValid.getCheckLetterValid());
        assertEquals(Boolean.FALSE, NricProfile.validateNric("T0000001A").getCheckLetterValid());

        // F prefix: F0000001 -> 2, 2%11=2 -> U
        NricProfile.NricValidationResult fValid = NricProfile.validateNric("F0000001U");
        assertEquals(Boolean.TRUE, fValid.getCheckLetterValid());

        // G prefix (+4 offset): G0000001 -> 2+4=6, 6%11=6 -> P
        NricProfile.NricValidationResult gValid = NricProfile.validateNric("G0000001P");
        assertEquals(Boolean.TRUE, gValid.getCheckLetterValid());

        // M prefix: unvalidated (no guessed table)
        NricProfile.NricValidationResult mUnval = NricProfile.validateNric("M1234567A");
        assertTrue(mUnval.isPrefixUnvalidated());
        assertNull(mUnval.getCheckLetterValid());

        // Missing/unreadable check letter
        NricProfile.NricValidationResult noCheck = NricProfile.validateNric("S8076606");
        assertEquals(Boolean.FALSE, noCheck.getCheckLetterValid());

        // OCR O/0 confusion in digits is flagged
        NricProfile.NricValidationResult ocrAmb = NricProfile.validateNric("S8O76606H");
        assertTrue(ocrAmb.isHasAmbiguousDigits());
        assertEquals("S8076606H", ocrAmb.getNormalizedNumber());
    }

    @Test
    public void philSysNumberFormatTableDriven() {
        assertTrue(PhilSysProfile.isValidPhilSysFormat("1234-5678-9101-1213"));
        assertTrue(PhilSysProfile.isValidPhilSysFormat("1234567891011213"));
        assertFalse(PhilSysProfile.isValidPhilSysFormat("1234-5678-9101"));
        assertFalse(PhilSysProfile.isValidPhilSysFormat("1234-5678-9101-121A"));
        assertFalse(PhilSysProfile.isValidPhilSysFormat(""));
        assertFalse(PhilSysProfile.isValidPhilSysFormat(null));
    }

    @Test
    public void monthNameDateParsingAllTwelveMonthsAndMergedText() {
        String[][] cases = {
                {"JANUARY01,1990", "1990-01-01"},
                {"FEBRUARY 14, 1991", "1991-02-14"},
                {"March 03, 1992", "1992-03-03"},
                {"APRIL09,1993", "1993-04-09"},
                {"May 21, 1994", "1994-05-21"},
                {"JUNE15,1995", "1995-06-15"},
                {"July04,1996", "1996-07-04"},
                {"AUGUST 31, 1997", "1997-08-31"},
                {"September05,1998", "1998-09-05"},
                {"OCTOBER 10, 1999", "1999-10-10"},
                {"NOVEMBER11,2000", "2000-11-11"},
                {"December 25, 2001", "2001-12-25"},
                {"JAN01,1990", "1990-01-01"},
                {"07-07-1980", "1980-07-07"}
        };
        for (String[] tc : cases) {
            assertEquals("Failed for " + tc[0], tc[1], DateNormalizer.normalizeVisualDate(tc[0]));
        }
    }

    @Test
    public void addressLightNormalizationAddsSpacesAfterPunctuationOnly() {
        assertEquals(
                "833 SISA ST. BRGY526ZONE52SAMPALOKMANILA CITY, METROMANILA",
                PhilSysProfile.normalizeAddressLight("833 SISA ST.BRGY526ZONE52SAMPALOKMANILA CITY,METROMANILA")
        );
        assertNull(PhilSysProfile.normalizeAddressLight("   "));
        assertNull(PhilSysProfile.normalizeAddressLight(null));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void singaporeNricEndToEndSpecimenOutput() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxed("REPUBLICOF SINGAPORE", 0.9693, 70, 34, 517, 69),
                boxed("IDENTITYCARD NO.S8076606H", 0.9302, 66, 78, 569, 115),
                boxed("ZHANG JIZHANG", 0.9625, 327, 208, 562, 237),
                boxed("3K", 0.7773, 330, 287, 376, 320),
                boxed("Race", 0.9970, 322, 326, 363, 344),
                boxed("CHINESE", 0.9976, 326, 352, 420, 370),
                boxed("Date of birth", 0.9103, 323, 380, 421, 397),
                boxed("Sex", 0.9957, 491, 382, 516, 397),
                boxed("07-07-1980", 0.9898, 322, 404, 460, 425),
                boxed("M", 0.9961, 494, 408, 509, 424),
                boxed("Country-ofbirth", 0.9542, 323, 434, 449, 454),
                boxed("CHINA", 0.9976, 325, 461, 396, 483)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("NRIC", doc.getDocumentType());
        assertEquals("S8076606H", doc.getDocumentNumber());
        assertEquals("ZHANG JIZHANG", doc.getFullName());
        assertNull(doc.getFirstName());
        assertNull(doc.getLastName());
        assertEquals("1980-07-07", doc.getDateOfBirth());
        assertEquals("M", doc.getGender());
        assertEquals("SGP", doc.getIssuingCountry());
        assertNull(doc.getNationality());
        assertNull(doc.getExpiryDate());
        assertNull(doc.getAddress());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        assertFalse((Boolean) doc.getValidation().get("valid"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue(reasons.contains("NATIONALITY_NOT_DETERMINED"));
        assertFalse(reasons.contains("EXPIRED"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void singaporeNricCorruptedCheckLetterTriggersCheckLetterReason() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxed("REPUBLIC OF SINGAPORE", 0.97, 70, 34, 517, 69),
                boxed("IDENTITY CARD NO. S8076606A", 0.95, 66, 78, 569, 115),
                boxed("TAN MEI LING", 0.96, 327, 208, 562, 237),
                boxed("Date of birth", 0.92, 323, 380, 421, 397),
                boxed("Sex", 0.99, 491, 382, 516, 397),
                boxed("07-07-1980", 0.98, 322, 404, 460, 425),
                boxed("F", 0.99, 494, 408, 509, 424)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("NRIC", doc.getDocumentType());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue(reasons.contains("NRIC_CHECK_LETTER_FAILED"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void philSysEndToEndSpecimenOutput() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxed("REPUBLIKA NG PILIPINAS", 0.9570, 267, 33, 474, 47),
                boxed("Republic of the Philippines", 0.9617, 287, 51, 453, 66),
                boxed("PAMBANSANG PAGKAKAKILANLAN", 0.9814, 226, 70, 516, 84),
                boxed("Philippine IdentificationCard", 0.9724, 282, 89, 459, 103),
                boxed("1234-5678-9101-1213", 0.9716, 77, 126, 255, 145),
                boxed("Apelyido/Last Name", 0.9781, 342, 141, 469, 158),
                boxed("DELA CRUZ", 0.9348, 344, 158, 436, 175),
                boxed("Mga Pangalan/Given Names", 0.9748, 344, 185, 515, 199),
                boxed("JUAN", 0.9967, 341, 200, 391, 217),
                boxed("Gitnang Apelyido/Middle Name", 0.9802, 341, 244, 536, 260),
                boxed("MARTINEZ", 0.9969, 342, 261, 432, 278),
                boxed("Petsa ng Kapanganakan/Date of Birth", 0.9571, 341, 286, 574, 302),
                boxed("JANUARY01,1990", 0.9616, 342, 302, 496, 319),
                boxed("PHL", 0.9964, 615, 314, 667, 341),
                boxed("Tirahan/Address", 0.9958, 110, 330, 210, 344),
                boxed("833 SISA ST.BRGY526ZONE52SAMPALOKMANILA", 0.9426, 109, 345, 553, 362),
                boxed("CITY,METROMANILA", 0.9767, 109, 363, 289, 380)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("PHILSYS", doc.getDocumentType());
        assertEquals("1234-5678-9101-1213", doc.getDocumentNumber());
        assertEquals("DELA CRUZ", doc.getLastName());
        assertEquals("JUAN", doc.getFirstName());
        assertEquals("MARTINEZ", doc.getMiddleName());
        assertEquals("1990-01-01", doc.getDateOfBirth());
        assertEquals("833 SISA ST. BRGY526ZONE52SAMPALOKMANILA CITY, METROMANILA", doc.getAddress());
        assertEquals("PHL", doc.getIssuingCountry());
        assertNull(doc.getNationality());
        assertNull(doc.getGender());
        assertNull(doc.getExpiryDate());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue(reasons.contains("NATIONALITY_NOT_DETERMINED"));
        assertNotNull(doc.getConfidence().get("fields"));
    }

    private static OcrTextBlock boxed(String text, double conf, double x1, double y1, double x2, double y2) {
        return new OcrTextBlock(text, conf, Arrays.asList(
                Arrays.asList(x1, y1),
                Arrays.asList(x2, y1),
                Arrays.asList(x2, y2),
                Arrays.asList(x1, y2)
        ));
    }
}
