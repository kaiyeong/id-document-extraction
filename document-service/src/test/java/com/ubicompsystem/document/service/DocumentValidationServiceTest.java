package com.ubicompsystem.document.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.parser.MrzParseResult;
import com.ubicompsystem.document.parser.ParsedDocumentData;
import com.ubicompsystem.document.parser.profile.ClassificationResult;
import com.ubicompsystem.document.parser.profile.MyKadProfile;
import com.ubicompsystem.document.parser.profile.PassportProfile;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class DocumentValidationServiceTest {

    @Test
    @SuppressWarnings("unchecked")
    public void tableDrivenStatusAndReasonRules() {
        Object[][] cases = new Object[][]{
                // name, hasError, mrzValid, hasDiscrepancy, manualFlag, classConf, expiryDate, expiredAction, expectedStatus, expectedValid, expectedReason
                {"clean_accepted", false, Boolean.TRUE, false, false, 1.0, "2033-11-30", "REVIEW", "ACCEPTED", true, null},
                {"mrz_checksum_failed", false, Boolean.FALSE, false, false, 1.0, "2033-11-30", "REVIEW", "REVIEW_REQUIRED", false, "MRZ_CHECKSUM_FAILED"},
                {"field_discrepancy", false, Boolean.TRUE, true, false, 1.0, "2033-11-30", "REVIEW", "REVIEW_REQUIRED", false, "FIELD_DISCREPANCY"},
                {"low_classification_conf", false, Boolean.TRUE, false, false, 0.55, "2033-11-30", "REVIEW", "REVIEW_REQUIRED", false, "LOW_CLASSIFICATION_CONFIDENCE"},
                {"expired_warn", false, Boolean.TRUE, false, false, 1.0, "2012-04-15", "WARN", "ACCEPTED", true, "EXPIRED"},
                {"expired_review", false, Boolean.TRUE, false, false, 1.0, "2012-04-15", "REVIEW", "REVIEW_REQUIRED", false, "EXPIRED"},
                {"expired_reject", false, Boolean.TRUE, false, false, 1.0, "2012-04-15", "REJECT", "REJECTED", false, "EXPIRED"},
                {"missing_doc_number_rejected", true, Boolean.TRUE, false, false, 1.0, "2033-11-30", "REVIEW", "REJECTED", false, "MISSING_REQUIRED_FIELD"}
        };

        for (Object[] tc : cases) {
            String name = (String) tc[0];
            boolean missingDocNum = (Boolean) tc[1];
            Boolean mrzValid = (Boolean) tc[2];
            boolean hasDisc = (Boolean) tc[3];
            boolean manualFlag = (Boolean) tc[4];
            double classConf = (Double) tc[5];
            String expiry = (String) tc[6];
            String expiredAction = (String) tc[7];
            String expectedStatus = (String) tc[8];
            boolean expectedValid = (Boolean) tc[9];
            String expectedReason = (String) tc[10];

            ServiceConfig cfg = new ServiceConfig();
            ReflectionTestUtils.setField(cfg, "classificationReviewThreshold", 0.70);
            ReflectionTestUtils.setField(cfg, "expiredAction", expiredAction);

            DocumentValidationService svc = new DocumentValidationService(cfg);

            ParsedDocumentData data = new ParsedDocumentData();
            if (!missingDocNum) {
                data.setDocumentNumber("AP1234567");
            }
            data.setFullName("MARIA SPECIMEN");
            data.setExpiryDate(expiry);
            data.setManualVerificationRequired(manualFlag);

            ClassificationResult cls = new ClassificationResult();
            cls.setMatchedProfile(new PassportProfile());
            cls.setDocumentType(DocumentType.PASSPORT);
            cls.setConfidence(classConf);

            MrzParseResult mrz = new MrzParseResult();
            mrz.setValid(mrzValid);
            if (Boolean.FALSE.equals(mrzValid)) {
                mrz.getCheckDigits().put("documentNumber", false);
            }

            List<Map<String, Object>> discs = hasDisc
                    ? Collections.singletonList(Collections.<String, Object>singletonMap("field", "lastName"))
                    : Collections.<Map<String, Object>>emptyList();

            Map<String, Object> res = svc.validate(data, cls, mrz, discs);
            assertEquals("Case " + name + " status", expectedStatus, res.get("status"));
            assertEquals("Case " + name + " valid", expectedValid, res.get("valid"));
            List<String> reasons = (List<String>) res.get("reasons");
            if (expectedReason != null) {
                assertTrue("Case " + name + " missing reason " + expectedReason + " in " + reasons,
                        reasons.contains(expectedReason));
            } else {
                assertTrue("Case " + name + " expected empty reasons, got " + reasons, reasons.isEmpty());
            }
        }
    }

    @Test
    public void myKadWithFullNameAndNullFirstLastIsAccepted() {
        ServiceConfig cfg = new ServiceConfig();
        ReflectionTestUtils.setField(cfg, "classificationReviewThreshold", 0.70);
        DocumentValidationService svc = new DocumentValidationService(cfg);

        ParsedDocumentData data = new ParsedDocumentData();
        data.setDocumentType("MYKAD");
        data.setDocumentNumber("850320-14-5124");
        data.setFullName("SITI NURHALIZA");
        data.setFirstName(null);
        data.setLastName(null);

        ClassificationResult cls = new ClassificationResult();
        cls.setMatchedProfile(new MyKadProfile(cfg));
        cls.setDocumentType(DocumentType.MYKAD);
        cls.setConfidence(1.0);

        Map<String, Object> res = svc.validate(data, cls, null, Collections.<Map<String, Object>>emptyList());
        assertEquals("REVIEW_REQUIRED", res.get("status"));
        assertFalse((Boolean) res.get("valid"));
        assertTrue((Boolean) res.get("manualVerificationRequired"));
        assertTrue(((List<String>) res.get("reasons")).contains("NAME_NOT_CONFIRMED"));
        assertFalse(((List<String>) res.get("reasons")).contains("MISSING_REQUIRED_FIELD"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void tableDrivenRequiredFieldsDatesAndHintConflict() {
        Object[][] cases = new Object[][]{
                // name, docNum, fullName, lastName, dob, expiry, hintConflict, validationErr, expectedStatus, expectedValid, expectedReason
                {"missing_both_names_rejected", "AP1234567", null, null, "1990-01-01", "2033-11-30", false, null, "REVIEW_REQUIRED", false, "MISSING_REQUIRED_FIELD"},
                {"last_name_only_accepted", "AP1234567", null, "SPECIMEN", "1990-01-01", "2033-11-30", false, null, "ACCEPTED", true, null},
                {"invalid_dob_format_review", "AP1234567", "MARIA SPECIMEN", null, "1990-13-01", "2033-11-30", false, null, "REVIEW_REQUIRED", false, "INVALID_DATE_FORMAT"},
                {"invalid_expiry_format_review", "AP1234567", "MARIA SPECIMEN", null, "1990-01-01", "30-11-2033", false, null, "REVIEW_REQUIRED", false, "INVALID_DATE_FORMAT"},
                {"hint_conflict_review", "AP1234567", "MARIA SPECIMEN", null, "1990-01-01", "2033-11-30", true, null, "REVIEW_REQUIRED", false, "HINT_CONFLICT"},
                {"explicit_validation_error_rejected", "901312-10-5432", "ALI BIN ABU", null, null, null, false, "IC_DATE_INVALID", "REJECTED", false, "IC_DATE_INVALID"}
        };

        for (Object[] tc : cases) {
            String name = (String) tc[0];
            String docNum = (String) tc[1];
            String fullName = (String) tc[2];
            String lastName = (String) tc[3];
            String dob = (String) tc[4];
            String expiry = (String) tc[5];
            boolean hintConflict = (Boolean) tc[6];
            String valErrReason = (String) tc[7];
            String expectedStatus = (String) tc[8];
            boolean expectedValid = (Boolean) tc[9];
            String expectedReason = (String) tc[10];

            ServiceConfig cfg = new ServiceConfig();
            ReflectionTestUtils.setField(cfg, "classificationReviewThreshold", 0.70);
            ReflectionTestUtils.setField(cfg, "expiredAction", "REVIEW");
            DocumentValidationService svc = new DocumentValidationService(cfg);

            ParsedDocumentData data = new ParsedDocumentData();
            data.setDocumentNumber(docNum);
            data.setFullName(fullName);
            data.setLastName(lastName);
            data.setDateOfBirth(dob);
            data.setExpiryDate(expiry);
            if (valErrReason != null) {
                data.getValidationErrors().add("Validation error: " + valErrReason);
                data.getReasons().add(valErrReason);
            }

            ClassificationResult cls = new ClassificationResult();
            cls.setMatchedProfile(new PassportProfile());
            cls.setDocumentType(DocumentType.PASSPORT);
            cls.setConfidence(1.0);
            if (hintConflict) {
                cls.setManualVerificationRequired(true);
                cls.getWarnings().add("Hint mismatch");
            }

            Map<String, Object> res = svc.validate(data, cls, null, Collections.<Map<String, Object>>emptyList());
            assertEquals("Case " + name + " status", expectedStatus, res.get("status"));
            assertEquals("Case " + name + " valid", expectedValid, res.get("valid"));
            if ("invalid_dob_format_review".equals(name)) {
                assertEquals("Case " + name + " dateOfBirth must be nulled", null, data.getDateOfBirth());
            }
            if ("invalid_expiry_format_review".equals(name)) {
                assertEquals("Case " + name + " expiryDate must be nulled", null, data.getExpiryDate());
            }
            List<String> reasons = (List<String>) res.get("reasons");
            if (expectedReason != null) {
                assertTrue("Case " + name + " missing reason " + expectedReason + " in " + reasons,
                        reasons.contains(expectedReason));
            } else {
                assertTrue("Case " + name + " expected empty reasons, got " + reasons, reasons.isEmpty());
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void lowConfidenceCriticalFieldTriggersReviewWhileNonCriticalAddressStaysAccepted() {
        ServiceConfig cfg = new ServiceConfig();
        ReflectionTestUtils.setField(cfg, "classificationReviewThreshold", 0.70);
        ReflectionTestUtils.setField(cfg, "criticalConfidenceMinimum", 0.75);
        ReflectionTestUtils.setField(cfg, "nonCriticalConfidenceMinimum", 0.50);
        ConfidenceEvaluationService confSvc = new ConfidenceEvaluationService(cfg);
        DocumentValidationService valSvc = new DocumentValidationService(cfg);

        ClassificationResult cls = new ClassificationResult();
        cls.setMatchedProfile(new PassportProfile());
        cls.setDocumentType(DocumentType.PASSPORT);
        cls.setConfidence(1.0);

        // Critical field below threshold -> REVIEW_REQUIRED with LOW_CONFIDENCE_CRITICAL_FIELD
        ParsedDocumentData lowCrit = new ParsedDocumentData();
        lowCrit.setDocumentNumber("AP1234567");
        lowCrit.setFullName("MARIA SPECIMEN");
        lowCrit.getFieldConfidences().put("documentNumber", 0.60);
        confSvc.evaluate(lowCrit);
        Map<String, Object> critRes = valSvc.validate(lowCrit, cls, null, Collections.<Map<String, Object>>emptyList());
        assertEquals("REVIEW_REQUIRED", critRes.get("status"));
        assertFalse((Boolean) critRes.get("valid"));
        assertTrue(((List<String>) critRes.get("reasons")).contains("LOW_CONFIDENCE_CRITICAL_FIELD"));

        // Non-critical address below threshold -> stays ACCEPTED with warning only
        ParsedDocumentData lowAddr = new ParsedDocumentData();
        lowAddr.setDocumentNumber("AP1234567");
        lowAddr.setFullName("MARIA SPECIMEN");
        lowAddr.setAddress("123 SAMPLE ST");
        lowAddr.getFieldConfidences().put("documentNumber", 0.95);
        lowAddr.getFieldConfidences().put("address", 0.40);
        confSvc.evaluate(lowAddr);
        Map<String, Object> addrRes = valSvc.validate(lowAddr, cls, null, Collections.<Map<String, Object>>emptyList());
        assertEquals("ACCEPTED", addrRes.get("status"));
        assertTrue((Boolean) addrRes.get("valid"));
        assertFalse(((List<String>) addrRes.get("warnings")).isEmpty());
    }
}
