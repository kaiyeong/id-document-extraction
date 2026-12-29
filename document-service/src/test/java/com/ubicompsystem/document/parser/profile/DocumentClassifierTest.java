package com.ubicompsystem.document.parser.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.ubicompsystem.document.config.ServiceConfig;
import com.ubicompsystem.document.exception.DocumentServiceException;
import com.ubicompsystem.document.model.DocumentExtractionRequest;
import com.ubicompsystem.document.model.DocumentType;
import com.ubicompsystem.document.model.ErrorCode;
import com.ubicompsystem.document.model.MrzCandidate;
import com.ubicompsystem.document.model.OcrTextBlock;
import com.ubicompsystem.document.parser.MrzParseResult;
import com.ubicompsystem.document.parser.MrzParser;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class DocumentClassifierTest {

    private DocumentClassifier classifier;
    private final MrzParser mrzParser = new MrzParser();

    @Before
    public void setUp() {
        ServiceConfig config = new ServiceConfig();
        ReflectionTestUtils.setField(config, "classificationMinScore", 0.45);
        List<DocumentProfile> profiles = Arrays.<DocumentProfile>asList(
                new PassportProfile(),
                new MyKadProfile(),
                new NricProfile(),
                new PhilSysProfile(),
                new KtpProfile()
        );
        classifier = new DocumentClassifier(config, profiles);
    }

    @Test
    public void classifiesValidPassportWithConfirmedMrz() {
        List<OcrTextBlock> blocks = Collections.singletonList(block("PASSPORT"));
        List<MrzCandidate> mrz = Arrays.asList(
                mrz("P<AUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<<"),
                mrz("AP12345673AUT0012315F3311307<<<<<<<<<<<<<<<8")
        );
        MrzParseResult mrzRes = mrzParser.parse(mrz);

        DocumentExtractionRequest req = new DocumentExtractionRequest();
        req.setDocumentType(DocumentType.PASSPORT);
        req.setIssuingCountry("AUT");

        ClassificationResult res = classifier.classify(req, blocks, mrz, mrzRes);
        assertEquals(DocumentType.PASSPORT, res.getDocumentType());
        assertEquals("AUT", res.getIssuingCountry());
        assertFalse(res.isManualVerificationRequired());
        assertTrue(res.getSignals().contains("CONFIRMED_TD3_MRZ_CHECKSUM_VALID"));
    }

    @Test
    public void classifiesPassportWithCorruptedMrzAtLowerConfidence() {
        List<OcrTextBlock> blocks = Collections.singletonList(block("PASSPORT"));
        List<MrzCandidate> mrz = Arrays.asList(
                mrz("P<AUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<<"),
                mrz("AP12345674AUT0012315F3311307<<<<<<<<<<<<<<<8")
        );
        MrzParseResult mrzRes = mrzParser.parse(mrz);
        assertFalse(mrzRes.isValid());

        ClassificationResult res = classifier.classify(new DocumentExtractionRequest(), blocks, mrz, mrzRes);
        assertEquals(DocumentType.PASSPORT, res.getDocumentType());
        assertTrue(res.getSignals().contains("STRUCTURAL_TD3_MRZ_CHECKSUM_FAILED"));
        assertTrue(res.getConfidence() < 1.0);
    }

    @Test
    public void classifiesMyKad() {
        List<OcrTextBlock> blocks = Arrays.asList(
                block("KAD PENGENALAN MALAYSIA"),
                block("MYKAD"),
                block("900512-10-5432")
        );
        ClassificationResult res = classifier.classify(new DocumentExtractionRequest(), blocks, null, null);
        assertEquals(DocumentType.MYKAD, res.getDocumentType());
        assertEquals("MYS", res.getIssuingCountry());
    }

    @Test
    public void classifiesNric() {
        List<OcrTextBlock> blocks = Arrays.asList(
                block("REPUBLIC OF SINGAPORE"),
                block("IDENTITY CARD NO. S8076606H")
        );
        ClassificationResult res = classifier.classify(new DocumentExtractionRequest(), blocks, null, null);
        assertEquals(DocumentType.NRIC, res.getDocumentType());
        assertEquals("SGP", res.getIssuingCountry());
    }

    @Test
    public void classifiesPhilSys() {
        List<OcrTextBlock> blocks = Arrays.asList(
                block("REPUBLIKA NG PILIPINAS"),
                block("Philippine IdentificationCard"),
                block("1234-5678-9101-1213")
        );
        ClassificationResult res = classifier.classify(new DocumentExtractionRequest(), blocks, null, null);
        assertEquals(DocumentType.PHILSYS, res.getDocumentType());
        assertEquals("PHL", res.getIssuingCountry());
    }

    @Test
    public void headerWithoutProfileThrowsUnsupportedDocument() {
        List<OcrTextBlock> blocks = Arrays.asList(
                block("REPUBLIC OF EXAMPLELAND"),
                block("NATIONAL IDENTITY CARD"),
                block("ID 99887766")
        );
        try {
            classifier.classify(new DocumentExtractionRequest(), blocks, null, null);
            fail("Expected UNSUPPORTED_DOCUMENT");
        } catch (DocumentServiceException ex) {
            assertEquals(ErrorCode.UNSUPPORTED_DOCUMENT, ex.getErrorCode());
        }
    }

    @Test
    public void blankBlocksThrowDocumentNotRecognized() {
        try {
            classifier.classify(new DocumentExtractionRequest(), Collections.<OcrTextBlock>emptyList(), null, null);
            fail("Expected DOCUMENT_NOT_RECOGNIZED");
        } catch (DocumentServiceException ex) {
            assertEquals(ErrorCode.DOCUMENT_NOT_RECOGNIZED, ex.getErrorCode());
        }
    }

    @Test
    public void ktpThrowsUnsupportedDocument() {
        List<OcrTextBlock> blocks = Arrays.asList(
                block("KARTU TANDA PENDUDUK"),
                block("NIK"),
                block("3171234567890001")
        );
        try {
            classifier.classify(new DocumentExtractionRequest(), blocks, null, null);
            fail("Expected UNSUPPORTED_DOCUMENT");
        } catch (DocumentServiceException ex) {
            assertEquals(ErrorCode.UNSUPPORTED_DOCUMENT, ex.getErrorCode());
        }
    }

    @Test
    public void unrecognizedTextThrowsDocumentNotRecognized() {
        List<OcrTextBlock> blocks = Collections.singletonList(block("RANDOM RECEIPT COFFEE 5.00"));
        try {
            classifier.classify(new DocumentExtractionRequest(), blocks, null, null);
            fail("Expected DOCUMENT_NOT_RECOGNIZED");
        } catch (DocumentServiceException ex) {
            assertEquals(ErrorCode.DOCUMENT_NOT_RECOGNIZED, ex.getErrorCode());
        }
    }

    @Test
    public void conflictingCallerHintKeepsDetectionAndFlagsManualVerification() {
        List<OcrTextBlock> blocks = Arrays.asList(
                block("KAD PENGENALAN MALAYSIA"),
                block("900512-10-5432")
        );
        DocumentExtractionRequest req = new DocumentExtractionRequest();
        req.setDocumentType(DocumentType.PASSPORT);
        req.setIssuingCountry("SGP");

        ClassificationResult res = classifier.classify(req, blocks, null, null);
        assertEquals(DocumentType.MYKAD, res.getDocumentType());
        assertTrue(res.isManualVerificationRequired());
        assertEquals(2, res.getWarnings().size());
    }

    private static OcrTextBlock block(String text) {
        return new OcrTextBlock(text, 0.95, Collections.<java.util.List<Double>>emptyList());
    }

    private static MrzCandidate mrz(String text) {
        return new MrzCandidate(text, 0.92, Collections.<java.util.List<Double>>emptyList());
    }
}
