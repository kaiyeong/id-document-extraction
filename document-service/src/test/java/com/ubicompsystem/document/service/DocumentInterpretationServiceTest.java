package com.ubicompsystem.document.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Matchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.model.DocumentExtractionRequest;
import com.ubicompsystem.document.model.DocumentType;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class DocumentInterpretationServiceTest {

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
        ReflectionTestUtils.setField(config, "expiredAction", "WARN");
        ReflectionTestUtils.setField(config, "myKadGenderConflictPrefer", "IC_PARITY");
        ReflectionTestUtils.setField(config, "mrzIsoCorrectionPenalty", 0.95);
        ReflectionTestUtils.setField(config, "mrzUncheckedCorrectionPenalty", 0.85);

        List<DocumentProfile> profiles = Arrays.<DocumentProfile>asList(
                new PassportProfile(),
                new MyKadProfile(config),
                new NricProfile(),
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
    public void interpretsPassportEndToEndWithReconciliationAgreement() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                block("REISEPASS", 0.90),
                block("PASS-N/PASSPORTN", 0.96),
                block("AP1234567", 0.96),
                block("1.Familienname/Surname", 0.94),
                block("SPECIMEN", 0.99),
                block("2.Vorname/Given name", 0.94),
                block("MARIA", 0.99),
                block("5.Geburtsdatum/Date-of birth", 0.88),
                block("31.12.2000", 0.97),
                block("Goltig bis/Date of expiry", 0.85),
                block("30.11.2033", 0.98)
        ));
        raw.setMrzCandidates(Arrays.asList(
                mrz("PPAUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<", 0.85),
                mrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<<8", 0.93)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("PASSPORT", doc.getDocumentType());
        assertEquals("AP1234567", doc.getDocumentNumber());
        assertEquals("MARIA", doc.getFirstName());
        assertEquals("SPECIMEN", doc.getLastName());
        assertEquals("MARIA SPECIMEN", doc.getFullName());
        assertEquals("AUT", doc.getNationality());
        assertEquals("AUT", doc.getIssuingCountry());
        assertEquals("2000-12-31", doc.getDateOfBirth());
        assertEquals("F", doc.getGender());
        assertEquals("2033-11-30", doc.getExpiryDate());
        assertTrue((Boolean) doc.getValidation().get("valid"));
        assertTrue((Boolean) doc.getValidation().get("mrzChecksumValid"));
        assertFalse((Boolean) doc.getValidation().get("manualVerificationRequired"));
        assertNotNull(doc.getConfidence().get("methodology"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void reconciliationConflictKeepsBothDiscrepanciesAndFlagsManualVerification() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                block("PASSPORT", 0.95),
                block("PASSPORT NO: AP9999999", 0.95),
                block("SURNAME: SPECIMEN", 0.95),
                block("GIVEN NAMES: MARIA", 0.95)
        ));
        raw.setMrzCandidates(Arrays.asList(
                mrz("P<AUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<<", 0.90),
                mrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<<8", 0.90)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        // Valid MRZ preferred by rule
        assertEquals("AP1234567", doc.getDocumentNumber());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        assertFalse((Boolean) doc.getValidation().get("valid"));
        assertTrue((Boolean) doc.getValidation().get("manualVerificationRequired"));
        List<Map<String, Object>> discrepancies = (List<Map<String, Object>>) doc.getValidation().get("discrepancies");
        assertEquals(1, discrepancies.size());
        assertEquals("documentNumber", discrepancies.get(0).get("field"));
        List<Map<String, Object>> sources = (List<Map<String, Object>>) discrepancies.get(0).get("sources");
        assertNotNull(sources);
        assertEquals(2, sources.size());
        assertEquals("MRZ", sources.get(0).get("name"));
        assertEquals("AP1234567", sources.get(0).get("value"));
        assertEquals("VISUAL", sources.get(1).get("name"));
        assertEquals("AP9999999", sources.get(1).get("value"));
        assertEquals("MRZ", discrepancies.get(0).get("selectedSource"));
        assertEquals("AP1234567", discrepancies.get(0).get("selectedValue"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void lastNameDiscrepancyDoesNotDuplicateFullNameDiscrepancy() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                block("PASSPORT", 0.99),
                block("Surname: ERIKSEN", 0.98),
                block("Given names: ANNA MARIA", 0.98),
                block("Passport No: L898902C3", 0.98)
        ));
        raw.setMrzCandidates(Arrays.asList(
                mrz("P<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<", 0.985),
                mrz("L898902C36UTO7408122F1204159ZE184226B<<<<<10", 0.990)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        List<Map<String, Object>> discrepancies = (List<Map<String, Object>>) doc.getValidation().get("discrepancies");
        assertEquals(1, discrepancies.size());
        assertEquals("lastName", discrepancies.get(0).get("field"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void ocrCorrectedUncheckedMrzFieldAppliesPenaltyAndReview() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Collections.singletonList(block("PASSPORT", 0.99)));
        raw.setMrzCandidates(Arrays.asList(
                // UT0 instead of UTO in issuingCountry (unchecked field)
                mrz("P<UT0ERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<", 0.985),
                mrz("L898902C36UTO7408122F1204159ZE184226B<<<<<10", 0.990)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw, true);
        assertEquals("UTO", doc.getIssuingCountry());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue(reasons.contains("MRZ_OCR_CORRECTED_UNCHECKED"));
        Map<String, Object> fields = (Map<String, Object>) doc.getConfidence().get("fields");
        double issuingConf = (Double) ((Map<String, Object>) fields.get("issuingCountry")).get("score");
        assertTrue("Expected penalized issuingCountry confidence < 0.90, got " + issuingConf, issuingConf < 0.90);
        Map<String, String> corrections = (Map<String, String>) doc.getMrz().get("ocrCorrections");
        assertNotNull(corrections);
        assertEquals("UT0->UTO", corrections.get("issuingCountry"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void ocrCorrectionToValidIsoCodeAppliesSmallPenaltyWithoutReview() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                block("PASSPORT", 0.99),
                block("Surname: TAN", 0.99)
        ));
        raw.setMrzCandidates(Arrays.asList(
                // MY5 -> MYS (valid ISO 3166 alpha-3 code)
                mrz("P<MY5TAN<<JOHN<WEI<<<<<<<<<<<<<<<<<<<<<<<<<<", 0.985),
                mrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<<8", 0.990)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw, false);
        assertEquals("MYS", doc.getIssuingCountry());
        assertEquals("ACCEPTED", doc.getValidation().get("status"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertFalse(reasons.contains("MRZ_OCR_CORRECTED_UNCHECKED"));
        assertFalse(doc.getMrz().containsKey("ocrCorrections"));
        Map<String, Object> fields = (Map<String, Object>) doc.getConfidence().get("fields");
        double issuingConf = (Double) ((Map<String, Object>) fields.get("issuingCountry")).get("score");
        assertTrue("Expected slightly penalized issuingCountry confidence > 0.90 and < 0.99, got " + issuingConf,
                issuingConf > 0.90 && issuingConf < 0.99);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void ocrCorrectionCorroboratedByVisualAgreementDoesNotForceReview() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                block("PASSPORT", 0.99),
                block("Surname: TAN", 0.99),
                block("Given names: JOHN WEI", 0.99),
                block("Passport No: AP1234567", 0.99),
                block("Date of Birth: 31 DEC 2000", 0.99),
                block("Date of Expiry: 30 NOV 2033", 0.99)
        ));
        raw.setMrzCandidates(Arrays.asList(
                // J0HN -> JOHN corroborated by visual zone
                mrz("P<MYSTAN<<J0HN<WEI<<<<<<<<<<<<<<<<<<<<<<<<<<", 0.980),
                mrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<<8", 0.990)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw, true);
        assertEquals("JOHN", doc.getFirstName());
        assertEquals("WEI", doc.getMiddleName());
        assertEquals("ACCEPTED", doc.getValidation().get("status"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertFalse(reasons.contains("MRZ_OCR_CORRECTED_UNCHECKED"));
        Map<String, String> corrections = (Map<String, String>) doc.getMrz().get("ocrCorrections");
        assertNotNull(corrections);
        assertEquals("J0HN->JOHN", corrections.get("firstName"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void fullNameLowConfidenceWarningSuppressedWhenFirstNameAlreadyLow() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                block("PASSPORT", 0.99),
                block("Surname: SPECIMEN", 0.99),
                block("Given names: WRONG", 0.90),
                block("Passport No: AP1234567", 0.99)
        ));
        raw.setMrzCandidates(Arrays.asList(
                mrz("P<AUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<<", 0.90),
                mrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<<8", 0.95)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        List<String> warnings = (List<String>) doc.getValidation().get("warnings");
        boolean hasFirstNameWarn = false;
        boolean hasFullNameWarn = false;
        for (String w : warnings) {
            if (w.contains("Low confidence on critical field 'firstName'")) {
                hasFirstNameWarn = true;
            }
            if (w.contains("Low confidence on critical field 'fullName'")) {
                hasFullNameWarn = true;
            }
        }
        assertTrue(hasFirstNameWarn);
        assertFalse("fullName warning should be suppressed when firstName is already below threshold", hasFullNameWarn);
        Map<String, Object> fields = (Map<String, Object>) doc.getConfidence().get("fields");
        assertFalse((Boolean) ((Map<String, Object>) fields.get("fullName")).get("meetsThreshold"));
    }

    @Test
    public void mrzRawLinesHiddenUnlessDebugEnabled() {
        ProviderExtractionResult raw = samplePassportResult(0.985, 0.990, 0.980);
        NormalizedDocument noDebug = service.interpret(new DocumentExtractionRequest(), raw, false);
        assertFalse(noDebug.getMrz().containsKey("rawLines"));

        NormalizedDocument withDebug = service.interpret(new DocumentExtractionRequest(), raw, true);
        assertTrue(withDebug.getMrz().containsKey("rawLines"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void myKadGenderParityConflictAndBukanWarganegaraAndInvalidDate() {
        // 1. Gender parity conflict (IC ends in 4 = F, printed = LELAKI = M)
        ProviderExtractionResult conflict = new ProviderExtractionResult();
        conflict.setProviderName("PADDLE_OCR");
        conflict.setTextBlocks(Arrays.asList(
                block("KAD PENGENALAN MALAYSIA", 0.97),
                block("MYKAD", 0.98),
                block("850320-14-5124", 0.98),
                block("SITI NURHALIZA", 0.96),
                block("BUKAN WARGANEGARA", 0.95),
                block("LELAKI", 0.96)
        ));
        NormalizedDocument conflictDoc = service.interpret(new DocumentExtractionRequest(), conflict);
        assertNull(conflictDoc.getNationality()); // BUKAN WARGANEGARA must NOT yield MYS
        assertEquals("F", conflictDoc.getGender()); // Default IC_PARITY wins
        assertEquals("REVIEW_REQUIRED", conflictDoc.getValidation().get("status"));
        assertFalse((Boolean) conflictDoc.getValidation().get("valid"));
        List<String> conflictReasons = (List<String>) conflictDoc.getValidation().get("reasons");
        assertTrue(conflictReasons.contains("NATIONALITY_NOT_DETERMINED"));
        assertTrue(conflictReasons.contains("GENDER_PARITY_CONFLICT"));
        List<Map<String, Object>> discs = (List<Map<String, Object>>) conflictDoc.getValidation().get("discrepancies");
        assertEquals(1, discs.size());
        assertEquals("gender", discs.get(0).get("field"));
        List<Map<String, Object>> gSources = (List<Map<String, Object>>) discs.get(0).get("sources");
        assertNotNull(gSources);
        assertEquals(2, gSources.size());
        assertEquals("IC_PARITY", gSources.get(0).get("name"));
        assertEquals("F", gSources.get(0).get("value"));
        assertEquals("PRINTED_LABEL", gSources.get(1).get("name"));
        assertEquals("M", gSources.get(1).get("value"));
        assertEquals("IC_PARITY", discs.get(0).get("selectedSource"));
        assertEquals("F", discs.get(0).get("selectedValue"));
        Map<String, Object> genderConf = (Map<String, Object>) ((Map<String, Object>) conflictDoc.getConfidence().get("fields")).get("gender");
        assertEquals("RECONCILED_CONFLICT_IC_PARITY", genderConf.get("source"));
        assertFalse((Boolean) genderConf.get("meetsThreshold"));

        // 2. Invalid YYMMDD (month 13): REJECTED, IC_DATE_INVALID, docNum confidence penalized, extracted fields kept
        ProviderExtractionResult badDate = new ProviderExtractionResult();
        badDate.setProviderName("PADDLE_OCR");
        badDate.setTextBlocks(Arrays.asList(
                block("KAD PENGENALAN MALAYSIA", 0.97),
                block("MYKAD", 0.98),
                block("901312-10-5432", 0.98),
                block("ALI BIN ABU", 0.96),
                block("WARGANEGARA", 0.95),
                block("LELAKI", 0.96)
        ));
        NormalizedDocument badDateDoc = service.interpret(new DocumentExtractionRequest(), badDate);
        assertEquals("REJECTED", badDateDoc.getValidation().get("status"));
        assertFalse((Boolean) badDateDoc.getValidation().get("valid"));
        assertNull(badDateDoc.getDateOfBirth()); // Never guess/repair invalid date
        assertEquals("901312-10-5432", badDateDoc.getDocumentNumber()); // Still return extracted fields
        assertEquals("M", badDateDoc.getGender()); // Prefers printed label over invalid IC
        assertTrue(((List<String>) badDateDoc.getValidation().get("reasons")).contains("IC_DATE_INVALID"));
        Map<String, Object> docNumConf = (Map<String, Object>) ((Map<String, Object>) badDateDoc.getConfidence().get("fields")).get("documentNumber");
        assertFalse((Boolean) docNumConf.get("meetsThreshold"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void interpretsMyKadAndCrossChecksDobGenderAndAddress() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                block("KAD PENGENALAN MALAYSIA", 0.95),
                block("MYKAD", 0.97),
                block("900512-10-5432", 0.98),
                block("AHMAD BIN ALI", 0.94),
                block("NO 12 JALAN MERDEKA", 0.40), // Low confidence non-critical address!
                block("40000 SHAH ALAM", 0.42),
                block("WARGANEGARA", 0.96),
                block("PEREMPUAN", 0.95)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals(DocumentType.MYKAD.name(), doc.getDocumentType());
        assertEquals("900512-10-5432", doc.getDocumentNumber());
        assertEquals("1990-05-12", doc.getDateOfBirth());
        assertEquals("F", doc.getGender());
        assertEquals("AHMAD BIN ALI", doc.getFullName());
        assertEquals("MYS", doc.getNationality());
        assertEquals("MYS", doc.getIssuingCountry());
        // Low-confidence address warns and MyKad is never ACCEPTED (NAME_NOT_CONFIRMED)!
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        assertFalse((Boolean) doc.getValidation().get("valid"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue(reasons.contains("NAME_NOT_CONFIRMED"));
        List<String> warnings = (List<String>) doc.getValidation().get("warnings");
        assertFalse(warnings.isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void spatialLabelMatchingIgnoresInterleavedRightWatermark() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxedBlock("REISEPASS", 0.90, 47, 40, 204, 66),
                boxedBlock("PASS-N/PASSPORTN", 0.96, 731, 40, 879, 54),
                boxedBlock("AP1234567", 0.96, 717, 57, 892, 83),
                boxedBlock("1.Familienname/Surname", 0.95, 350, 150, 490, 166),
                boxedBlock("SPECIMEN", 0.9959, 351, 170, 463, 192),
                boxedBlock("2.Vomame/Given name", 0.94, 350, 225, 480, 239),
                boxedBlock("USTRVAAUS", 0.91, 810, 228, 901, 239),
                boxedBlock("MARIA", 0.9982, 350, 243, 426, 262),
                boxedBlock("5.Geburtsdatum/Date-of birth", 0.88, 350, 307, 505, 322),
                boxedBlock("StaatsanoehoogkeiuN", 0.83, 624, 309, 746, 320),
                boxedBlock("31.12.2000", 0.9767, 351, 322, 498, 344),
                boxedBlock("Goltig bis/Dare ot expir", 0.81, 368, 425, 492, 441),
                boxedBlock("BEHORDE", 0.99, 614, 422, 702, 442),
                boxedBlock("30.11.2033", 0.9841, 354, 441, 493, 462)
        ));
        raw.setMrzCandidates(Arrays.asList(
                mrz("PPAUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<", 0.8004),
                mrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<<8", 0.9270)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("MARIA", doc.getFirstName());
        assertEquals("MARIA SPECIMEN", doc.getFullName());
        assertEquals("2000-12-31", doc.getDateOfBirth());
        assertEquals("2033-11-30", doc.getExpiryDate());
        assertFalse((Boolean) doc.getValidation().get("manualVerificationRequired"));
        assertTrue(((List<?>) doc.getValidation().get("discrepancies")).isEmpty());
        Map<String, Object> fields = (Map<String, Object>) doc.getConfidence().get("fields");
        Map<String, Object> firstNameMeta = (Map<String, Object>) fields.get("firstName");
        assertEquals("MRZ_AND_VISUAL_AGREEMENT", firstNameMeta.get("source"));
        assertEquals(0.9982, (Double) firstNameMeta.get("score"), 0.0001);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void givenNamesTwoPartMrzMatchesVisualCombinedWithoutDiscrepancy() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                block("PASSPORT", 0.99),
                block("Surname: ERIKSSON", 0.98),
                block("Given names: ANNA MARIA", 0.97),
                block("Passport No: L898902C3", 0.98),
                block("Date of Birth: 12 AUG 1974", 0.98),
                block("Date of Expiry: 15 APR 2012", 0.98)
        ));
        raw.setMrzCandidates(Arrays.asList(
                mrz("P<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<", 0.985),
                mrz("L898902C36UTO7408122F1204159ZE184226B<<<<<10", 0.990)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("ANNA", doc.getFirstName());
        assertEquals("MARIA", doc.getMiddleName());
        assertEquals("ERIKSSON", doc.getLastName());
        assertEquals("ANNA MARIA ERIKSSON", doc.getFullName());
        assertFalse((Boolean) doc.getValidation().get("manualVerificationRequired"));
        assertTrue(((List<?>) doc.getValidation().get("discrepancies")).isEmpty());

        Map<String, Object> fields = (Map<String, Object>) doc.getConfidence().get("fields");
        assertEquals("MRZ_AND_VISUAL_AGREEMENT", ((Map<String, Object>) fields.get("firstName")).get("source"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void mrzConfidenceSourcesDistinguishCheckedVsUncheckedFields() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Collections.singletonList(block("PASSPORT", 0.99)));
        raw.setMrzCandidates(Arrays.asList(
                mrz("P<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<", 0.985),
                mrz("L898902C36UTO7408122F1204159ZE184226B<<<<<10", 0.990)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        Map<String, Object> fields = (Map<String, Object>) doc.getConfidence().get("fields");

        // Fields covered by ICAO 9303 check digits
        assertEquals("MRZ_CHECKSUM_VERIFIED", ((Map<String, Object>) fields.get("documentNumber")).get("source"));
        assertEquals("MRZ_CHECKSUM_VERIFIED", ((Map<String, Object>) fields.get("dateOfBirth")).get("source"));
        assertEquals("MRZ_CHECKSUM_VERIFIED", ((Map<String, Object>) fields.get("expiryDate")).get("source"));

        // Fields NOT covered by any MRZ check digit
        assertEquals("MRZ_PARSED_UNCHECKED", ((Map<String, Object>) fields.get("firstName")).get("source"));
        assertEquals("MRZ_PARSED_UNCHECKED", ((Map<String, Object>) fields.get("middleName")).get("source"));
        assertEquals("MRZ_PARSED_UNCHECKED", ((Map<String, Object>) fields.get("lastName")).get("source"));
        assertEquals("MRZ_PARSED_UNCHECKED", ((Map<String, Object>) fields.get("fullName")).get("source"));
        assertEquals("MRZ_PARSED_UNCHECKED", ((Map<String, Object>) fields.get("nationality")).get("source"));
        assertEquals("MRZ_PARSED_UNCHECKED", ((Map<String, Object>) fields.get("issuingCountry")).get("source"));
        assertEquals("MRZ_PARSED_UNCHECKED", ((Map<String, Object>) fields.get("gender")).get("source"));
    }

    @Test
    public void normalizedDocumentSerializesNullFields() throws Exception {
        NormalizedDocument doc = new NormalizedDocument();
        doc.setDocumentType("PASSPORT");
        doc.setDocumentNumber("L898902C3");

        ObjectMapper mapper = new ObjectMapper();
        JsonNode node = mapper.readTree(mapper.writeValueAsString(doc));
        assertTrue(node.has("issueDate"));
        assertTrue(node.get("issueDate").isNull());
        assertTrue(node.has("address"));
        assertTrue(node.get("address").isNull());
        assertTrue(node.has("middleName"));
        assertTrue(node.get("middleName").isNull());
    }

    @Test
    public void debugFieldsOmittedByDefaultAndIncludedWhenRequested() throws Exception {
        ServiceConfig cfg = new ServiceConfig();
        ReflectionTestUtils.setField(cfg, "includeDebug", false);

        ImageValidationService imgVal = mock(ImageValidationService.class);
        when(imgVal.validate(any(byte[].class), any(String.class)))
                .thenReturn(new ImageValidationService.ValidatedImageDimensions(800, 500));

        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Collections.singletonList(block("PASSPORT", 0.99)));
        raw.setMrzCandidates(Arrays.asList(
                mrz("P<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<", 0.985),
                mrz("L898902C36UTO7408122F1204159ZE184226B<<<<<10", 0.990)
        ));

        ProviderRouter router = mock(ProviderRouter.class);
        when(router.routeAndExtract(any(DocumentExtractionRequest.class))).thenReturn(raw);

        DocumentExtractionService extractionService = new DocumentExtractionService(
                imgVal, router, new TempFileService(cfg), service, cfg);

        // Default (debug=false): rawTextBlocks and mrzCandidates omitted (null)
        assertNull(extractionService.extract("r1", new byte[]{1}, "a.png", "image/png", null, null, null, false).getRawTextBlocks());
        assertNull(extractionService.extract("r1", new byte[]{1}, "a.png", "image/png", null, null, null, false).getMrzCandidates());

        // With debug=true: included
        assertNotNull(extractionService.extract("r2", new byte[]{1}, "a.png", "image/png", null, null, null, true).getRawTextBlocks());
        assertNotNull(extractionService.extract("r2", new byte[]{1}, "a.png", "image/png", null, null, null, true).getMrzCandidates());
    }

    @Test
    public void confidenceMovesWithOcrQuality() {
        NormalizedDocument crisp = service.interpret(new DocumentExtractionRequest(), samplePassportResult(0.985, 0.990, 0.980));
        NormalizedDocument blurry = service.interpret(new DocumentExtractionRequest(), samplePassportResult(0.620, 0.640, 0.610));

        double crispOverall = (Double) crisp.getConfidence().get("overall");
        double blurryOverall = (Double) blurry.getConfidence().get("overall");
        assertTrue("Expected crisp confidence (" + crispOverall + ") > blurry (" + blurryOverall + ")",
                crispOverall > blurryOverall);
        assertFalse((Boolean) crisp.getValidation().get("manualVerificationRequired"));
        assertTrue((Boolean) blurry.getValidation().get("manualVerificationRequired"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void philippinePassportSpecimenStructuralTd3AndFuzzyKeywordAndO0Equivalence() {
        // Exact OCR output captured from Philippine_Passport-1.png
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxedBlock("REPUBUIKANGPILIPINASREPUBUCOETHE PHILIPPINES", 0.8907, 129, 53, 845, 76),
                boxedBlock("RASAPORTE", 0.9902, 118, 85, 229, 108),
                boxedBlock("PHL", 0.608, 418, 98, 467, 134),
                boxedBlock("RASSPORT", 0.9662, 133, 110, 213, 131),
                boxedBlock("POOOOOOOA", 0.8122, 653, 104, 812, 130),
                boxedBlock("DELACRUZ", 0.8292, 319, 149, 456, 183),
                boxedBlock("MARIA", 0.9158, 320, 204, 404, 236),
                boxedBlock("SANTOS", 0.9971, 321, 264, 416, 287),
                boxedBlock("16MAR1980", 0.9893, 322, 314, 479, 339),
                boxedBlock("FILIPINO", 0.9846, 578, 317, 706, 340),
                boxedBlock("MANILA", 0.9825, 433, 372, 530, 392),
                boxedBlock("27JUN2016", 0.971, 322, 420, 482, 445),
                boxedBlock("26JUN2021", 0.9029, 177, 472, 487, 500),
                boxedBlock("DFAMANILA", 0.942, 579, 479, 729, 496)
        ));
        raw.setMrzCandidates(Arrays.asList(
                mrz("P<PHLDELA<CRUZ<<MARIA<<<<<<<<<<<<<<<<<<<<<<<", 0.9061),
                mrz("P0000000A0PHL8003166F2106269<<<<<<<<<<<<<<02", 0.8944)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("PASSPORT", doc.getDocumentType());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        assertFalse((Boolean) doc.getValidation().get("valid"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue("Expected MRZ_CHECKSUM_FAILED in " + reasons, reasons.contains("MRZ_CHECKSUM_FAILED"));
        assertTrue("Expected EXPIRED in " + reasons, reasons.contains("EXPIRED"));
        assertEquals("DELA CRUZ", doc.getLastName());
        assertEquals("MARIA", doc.getFirstName());
        assertEquals("PHL", doc.getNationality());
        assertEquals("1980-03-16", doc.getDateOfBirth());
        assertEquals("F", doc.getGender());
        assertEquals("2021-06-26", doc.getExpiryDate());
        assertEquals("P0000000A", doc.getDocumentNumber());
        List<Map<String, Object>> discrepancies = (List<Map<String, Object>>) doc.getValidation().get("discrepancies");
        assertTrue("Expected no discrepancy for O/0 equivalent doc number, got " + discrepancies,
                discrepancies == null || discrepancies.isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void documentNumberO0EquivalenceProducesNoteNotDiscrepancy() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                block("PASSPORT", 0.99),
                block("Passport No: POOOOOOOA", 0.90),
                block("Surname: DELA CRUZ", 0.95),
                block("Given names: MARIA", 0.95)
        ));
        raw.setMrzCandidates(Arrays.asList(
                mrz("P<PHLDELA<CRUZ<<MARIA<<<<<<<<<<<<<<<<<<<<<<<", 0.92),
                mrz("P0000000A0PHL8003166F2106269<<<<<<<<<<<<<<02", 0.91)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("P0000000A", doc.getDocumentNumber());
        List<Map<String, Object>> discrepancies = (List<Map<String, Object>>) doc.getValidation().get("discrepancies");
        assertTrue(discrepancies == null || discrepancies.isEmpty());
        List<String> warnings = (List<String>) doc.getValidation().get("warnings");
        boolean foundO0Note = false;
        for (String w : warnings) {
            if (w.contains("'O' and '0' as equivalent")) {
                foundO0Note = true;
                break;
            }
        }
        assertTrue("Expected O/0 equivalence note in warnings: " + warnings, foundO0Note);
    }

    @Test(expected = com.ubicompsystem.document.exception.DocumentServiceException.class)
    public void randomShoppingListIsStillRejectedAsDocumentNotRecognized() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                block("GROCERY LIST", 0.99),
                block("MILK", 0.98),
                block("BANANAS", 0.97),
                block("TOMATOES", 0.96),
                block("TOTAL 12.50", 0.95)
        ));
        raw.setMrzCandidates(Collections.<MrzCandidate>emptyList());
        service.interpret(new DocumentExtractionRequest(), raw);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void ocrCorrectionRuleTableDriven() {
        // Columns: caseName, mrzLine1, visualGivenNames, expectedStatus, mustContainReasons, mustNotContainReasons
        Object[][] cases = new Object[][]{
                // (a) Corrected name (J0HN->JOHN), visual zone agrees -> ACCEPTED
                {"a_name_corrected_visual_agrees",
                        "P<MYSTAN<<J0HN<WEI<<<<<<<<<<<<<<<<<<<<<<<<<<", "JOHN WEI",
                        "ACCEPTED", Collections.<String>emptyList(),
                        Arrays.asList("MRZ_OCR_CORRECTED_UNCHECKED", "FIELD_DISCREPANCY")},
                // (b) Corrected name (J0HN->JOHN), visual zone missing -> REVIEW_REQUIRED
                {"b_name_corrected_visual_missing",
                        "P<MYSTAN<<J0HN<WEI<<<<<<<<<<<<<<<<<<<<<<<<<<", null,
                        "REVIEW_REQUIRED", Collections.singletonList("MRZ_OCR_CORRECTED_UNCHECKED"),
                        Collections.singletonList("FIELD_DISCREPANCY")},
                // (c) Corrected name (J0HN->JOHN), visual zone disagrees -> REVIEW_REQUIRED (both reasons)
                {"c_name_corrected_visual_disagrees",
                        "P<MYSTAN<<J0HN<WEI<<<<<<<<<<<<<<<<<<<<<<<<<<", "JAMES WEI",
                        "REVIEW_REQUIRED", Arrays.asList("MRZ_OCR_CORRECTED_UNCHECKED", "FIELD_DISCREPANCY"),
                        Collections.<String>emptyList()},
                // (d1) Corrected country code -> known ISO 3166 alpha-3 (MY5->MYS) -> ACCEPTED
                {"d1_country_corrected_known_iso",
                        "P<MY5TAN<<JOHN<WEI<<<<<<<<<<<<<<<<<<<<<<<<<<", "JOHN WEI",
                        "ACCEPTED", Collections.<String>emptyList(),
                        Collections.singletonList("MRZ_OCR_CORRECTED_UNCHECKED")},
                // (d2) Corrected country code -> unknown code (UT0->UTO) -> REVIEW_REQUIRED
                {"d2_country_corrected_unknown_iso",
                        "P<UT0TAN<<JOHN<WEI<<<<<<<<<<<<<<<<<<<<<<<<<<", "JOHN WEI",
                        "REVIEW_REQUIRED", Collections.singletonList("MRZ_OCR_CORRECTED_UNCHECKED"),
                        Collections.<String>emptyList()}
        };

        for (Object[] tc : cases) {
            String name = (String) tc[0];
            String mrz1 = (String) tc[1];
            String visGiven = (String) tc[2];
            String expectedStatus = (String) tc[3];
            List<String> mustHave = (List<String>) tc[4];
            List<String> mustNotHave = (List<String>) tc[5];

            ProviderExtractionResult raw = new ProviderExtractionResult();
            raw.setProviderName("PADDLE_OCR");
            java.util.List<OcrTextBlock> blocks = new java.util.ArrayList<OcrTextBlock>();
            blocks.add(block("PASSPORT", 0.99));
            blocks.add(block("Surname: TAN", 0.99));
            if (visGiven != null) {
                blocks.add(block("Given names: " + visGiven, 0.99));
            }
            blocks.add(block("Passport No: AP1234567", 0.99));
            blocks.add(block("Date of Birth: 31 DEC 2000", 0.99));
            blocks.add(block("Date of Expiry: 30 NOV 2033", 0.99));
            raw.setTextBlocks(blocks);
            raw.setMrzCandidates(Arrays.asList(
                    mrz(mrz1, 0.985),
                    mrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<<8", 0.990)
            ));

            NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
            assertEquals("Case " + name + " status", expectedStatus, doc.getValidation().get("status"));
            List<String> reasons = (List<String>) doc.getValidation().get("reasons");
            for (String r : mustHave) {
                assertTrue("Case " + name + " missing reason " + r + " in " + reasons, reasons.contains(r));
            }
            for (String r : mustNotHave) {
                assertFalse("Case " + name + " should NOT contain reason " + r + " in " + reasons, reasons.contains(r));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void southKoreanPassportSpecimenWrongLine2LengthAndK0RCorrection() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Collections.singletonList(block("PASSPORT", 0.99)));
        raw.setMrzCandidates(Arrays.asList(
                mrz("PMKORHONG<<GILSOON<<<<", 0.95),
                mrz("M123A45670K0R8702010F3008150V20000000000000000", 0.95)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("PASSPORT", doc.getDocumentType());
        assertEquals("HONG", doc.getLastName());
        assertEquals("GILSOON", doc.getFirstName());
        assertEquals("M123A4567", doc.getDocumentNumber());
        assertEquals("KOR", doc.getNationality());
        assertEquals("1987-02-01", doc.getDateOfBirth());
        assertEquals("F", doc.getGender());
        assertEquals("2030-08-15", doc.getExpiryDate());
        assertEquals("KOR", doc.getIssuingCountry());
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        assertFalse((Boolean) doc.getValidation().get("valid"));

        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue("Expected MRZ_LENGTH_MISMATCH in " + reasons, reasons.contains("MRZ_LENGTH_MISMATCH"));
        assertTrue("Expected MRZ_CHECKSUM_FAILED in " + reasons, reasons.contains("MRZ_CHECKSUM_FAILED"));

        Map<String, Boolean> checkDigits = (Map<String, Boolean>) doc.getMrz().get("checkDigits");
        assertEquals(3, checkDigits.size());
        assertEquals(Boolean.FALSE, checkDigits.get("documentNumber"));
        assertEquals(Boolean.FALSE, checkDigits.get("dateOfBirth"));
        assertEquals(Boolean.FALSE, checkDigits.get("expiryDate"));
        assertFalse(checkDigits.containsKey("optionalData"));
        assertFalse(checkDigits.containsKey("composite"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void td3WrongLengthWithValidFirstThreeCheckDigitsDoesNotEmitChecksumFailed() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Collections.singletonList(block("PASSPORT", 0.99)));
        raw.setMrzCandidates(Arrays.asList(
                mrz("PMKORHONG<<GILSOON<<<<", 0.95),
                // Computed check digits: doc=4, dob=2, exp=5 (46 chars total)
                mrz("M123A45674K0R8702012F3008155V20000000000000000", 0.95)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
        assertFalse((Boolean) doc.getValidation().get("valid"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue("Expected MRZ_LENGTH_MISMATCH in " + reasons, reasons.contains("MRZ_LENGTH_MISMATCH"));
        assertFalse("Should NOT emit MRZ_CHECKSUM_FAILED when all computed checks passed: " + reasons,
                reasons.contains("MRZ_CHECKSUM_FAILED"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void td3Line2ShorterThan28CharsIsRejected() {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Collections.singletonList(block("PASSPORT", 0.99)));
        raw.setMrzCandidates(Arrays.asList(
                mrz("PMKORHONG<<GILSOON<<<<", 0.95),
                mrz("M123A45670K0R8702010", 0.95)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("REJECTED", doc.getValidation().get("status"));
        List<String> reasons = (List<String>) doc.getValidation().get("reasons");
        assertTrue(reasons.contains("MRZ_LENGTH_MISMATCH"));
        assertTrue(reasons.contains("MISSING_REQUIRED_FIELD"));
        assertFalse("Must not report MRZ_CHECKSUM_FAILED when no checks were computed: " + reasons,
                reasons.contains("MRZ_CHECKSUM_FAILED"));
    }

    private static ProviderExtractionResult samplePassportResult(double mrz1Conf, double mrz2Conf, double visConf) {
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                block("PASSPORT", visConf),
                block("Surname: ERIKSSON", visConf),
                block("Given names: ANNA MARIA", visConf),
                block("Passport No: L898902C3", visConf),
                block("Date of Birth: 12 AUG 1974", visConf),
                block("Date of Expiry: 15 APR 2012", visConf)
        ));
        raw.setMrzCandidates(Arrays.asList(
                mrz("P<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<", mrz1Conf),
                mrz("L898902C36UTO7408122F1204159ZE184226B<<<<<10", mrz2Conf)
        ));
        return raw;
    }

    private static OcrTextBlock block(String text, double conf) {
        return new OcrTextBlock(text, conf, Collections.<List<Double>>emptyList());
    }

    private static OcrTextBlock boxedBlock(String text, double conf, double x1, double y1, double x2, double y2) {
        return new OcrTextBlock(text, conf, Arrays.asList(
                Arrays.asList(x1, y1),
                Arrays.asList(x2, y1),
                Arrays.asList(x2, y2),
                Arrays.asList(x1, y2)
        ));
    }

    private static MrzCandidate mrz(String text, double conf) {
        return new MrzCandidate(text, conf, Collections.<List<Double>>emptyList());
    }
}
