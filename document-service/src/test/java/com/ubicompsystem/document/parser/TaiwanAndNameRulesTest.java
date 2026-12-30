package com.ubicompsystem.document.parser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
import com.ubicompsystem.document.service.GuestActionResolver;
import com.ubicompsystem.document.service.ProviderReconciliationService;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.springframework.test.util.ReflectionTestUtils;

public class TaiwanAndNameRulesTest {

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
    public void taiwanSpecimenConfirmedByWholeNameWithCombinedLabelAndFuzzyDateLabels() {
        // Compute valid TD3 line 2 for TWN specimen (expiry 2027-12-25)
        String l2 = buildValidTd3Line2("300123456", "TWN", "900510", 'F', "271225");

        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 50, 20, 220, 45),
                boxedBlock("./Name(Sumame.Given names)", 0.93, 250, 80, 520, 100),
                boxedBlock("M", 0.65, 250, 104, 280, 122),
                boxedBlock("LIN,MEI-HUA", 0.97, 250, 126, 460, 150),
                boxedBlock("8/Asoknown as", 0.91, 250, 165, 420, 185),
                boxedBlock("MAYLIN", 0.95, 250, 190, 380, 212),
                boxedBlock("/Date of issuc", 0.92, 250, 230, 410, 250),
                boxedBlock("25-DEC-2017", 0.97, 250, 255, 420, 278),
                boxedBlock("/Datc of cxpi", 0.91, 250, 295, 410, 315),
                boxedBlock("25DEC2027", 0.97, 250, 320, 420, 343)
        ));
        raw.setMrzCandidates(Arrays.asList(
                boxedMrz("P<TWNLIN<<MEI<HUA<<<<<<<<<<<<<<<<<<<<<<<<<<<", 0.96, 50, 500),
                boxedMrz(l2, 0.97, 50, 540)
        ));

        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("LIN", doc.getLastName());
        assertEquals("MEI", doc.getFirstName());
        assertEquals("HUA", doc.getMiddleName());
        assertEquals("MEI HUA LIN", doc.getFullName());
        assertEquals("2017-12-25", doc.getIssueDate());
        assertEquals("2027-12-25", doc.getExpiryDate());
        assertEquals("ACCEPTED", doc.getValidation().get("status"));
        assertTrue((Boolean) doc.getValidation().get("valid"));
        assertEquals("CONFIRM", GuestActionResolver.resolve(doc).getGuestAction());
    }

    @Test
    public void dissimilarPrintedNameKeepsMrzNameWhileSimilarNoSurnameReturnsPrintedName() {
        // 1. Dissimilar: "M" vs "LIN" (100% edit distance > 25%) -> keeps MRZ name "LIN", REVIEW_REQUIRED
        ProviderExtractionResult dissim = new ProviderExtractionResult();
        dissim.setProviderName("PADDLE_OCR");
        dissim.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 50, 20, 220, 45),
                boxedBlock("Surname", 0.95, 250, 80, 380, 100),
                boxedBlock("M", 0.96, 250, 105, 280, 128),
                boxedBlock("Given names", 0.95, 250, 150, 380, 170),
                boxedBlock("MEI HUA", 0.96, 250, 175, 380, 198)
        ));
        dissim.setMrzCandidates(Arrays.asList(
                boxedMrz("P<TWNLIN<<MEI<HUA<<<<<<<<<<<<<<<<<<<<<<<<<<<", 0.96, 50, 500),
                boxedMrz(buildValidTd3Line2("300123456", "TWN", "900510", 'F', "271225"), 0.97, 50, 540)
        ));
        NormalizedDocument dissimDoc = service.interpret(new DocumentExtractionRequest(), dissim);
        assertEquals("LIN", dissimDoc.getLastName());
        assertEquals("MEI", dissimDoc.getFirstName());
        assertEquals("HUA", dissimDoc.getMiddleName());
        assertEquals("MEI HUA LIN", dissimDoc.getFullName());
        assertEquals("REVIEW_REQUIRED", dissimDoc.getValidation().get("status"));

        // 2. Regression: "ATNA CONTOH BTNTT UJTAN" vs printed "AINA CONTOH BINTI UJIAN" (15% <= 25%)
        //    -> returns printed name for checking, REVIEW_REQUIRED
        String mysL2 = buildValidTd3Line2("A12345678", "MYS", "020306", 'F', "310808");
        ProviderExtractionResult sim = new ProviderExtractionResult();
        sim.setProviderName("PADDLE_OCR");
        sim.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 50, 20, 220, 45),
                boxedBlock("Nama/Name", 0.95, 250, 80, 420, 100),
                boxedBlock("AINA CONTOH BINTI UJIAN", 0.96, 250, 105, 580, 130)
        ));
        sim.setMrzCandidates(Arrays.asList(
                boxedMrz("P<MYSATNA<CONTOH<BTNTT<UJTAN<<<<<<<<<<<<<<<<", 0.95, 50, 500),
                boxedMrz(mysL2, 0.97, 50, 540)
        ));
        NormalizedDocument simDoc = service.interpret(new DocumentExtractionRequest(), sim);
        assertEquals("AINA CONTOH BINTI UJIAN", simDoc.getFullName());
        assertEquals("REVIEW_REQUIRED", simDoc.getValidation().get("status"));
        assertEquals("CHECK_AND_CORRECT", GuestActionResolver.resolve(simDoc).getGuestAction());
    }

    @Test
    public void genuineOneLetterSurnameAcceptedAndIssueDateSanityEnforced() {
        // Genuine one-letter surname "X" matching MRZ "X"
        ProviderExtractionResult oneLetter = new ProviderExtractionResult();
        oneLetter.setProviderName("PADDLE_OCR");
        oneLetter.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 50, 20, 220, 45),
                boxedBlock("Surname", 0.95, 250, 80, 380, 100),
                boxedBlock("X", 0.98, 250, 105, 275, 128),
                boxedBlock("Given names", 0.95, 250, 150, 380, 170),
                boxedBlock("ANNA", 0.98, 250, 175, 360, 198),
                // Future issue date -> must be nulled
                boxedBlock("Date of issue", 0.95, 250, 220, 400, 240),
                boxedBlock("25-DEC-2029", 0.98, 250, 245, 400, 268)
        ));
        oneLetter.setMrzCandidates(Arrays.asList(
                boxedMrz("P<AUTX<<ANNA<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<", 0.96, 50, 500),
                boxedMrz(buildValidTd3Line2("AP1234567", "AUT", "001231", 'F', "331130"), 0.97, 50, 540)
        ));
        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), oneLetter);
        assertEquals("X", doc.getLastName());
        assertEquals("ANNA", doc.getFirstName());
        assertEquals("ANNA X", doc.getFullName());
        assertNull("Future issueDate must be nulled", doc.getIssueDate());
        assertEquals("ACCEPTED", doc.getValidation().get("status"));
    }

    @Test
    public void alsoKnownAsValueNeverUsedAsName() {
        PassportParser parser = new PassportParser();
        ParsedDocumentData data = parser.parseVisualZone(Arrays.asList(
                boxedBlock("8/Asoknown as", 0.91, 250, 165, 420, 185),
                boxedBlock("MAYLIN", 0.95, 250, 190, 380, 212)
        ));
        assertNull(data.getLastName());
        assertNull(data.getFirstName());
        assertNull(data.getFullName());

        // Also test whole-name confirmation ignores "MAYLIN" when it is the value of "Also known as"
        ProviderExtractionResult raw = new ProviderExtractionResult();
        raw.setProviderName("PADDLE_OCR");
        raw.setTextBlocks(Arrays.asList(
                boxedBlock("PASSPORT", 0.99, 50, 20, 220, 45),
                boxedBlock("8/Also known as", 0.91, 250, 165, 420, 185),
                boxedBlock("MAYLIN", 0.95, 250, 190, 380, 212)
        ));
        raw.setMrzCandidates(Arrays.asList(
                boxedMrz("P<TWNMAY<<LIN<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<<", 0.96, 50, 500),
                boxedMrz(buildValidTd3Line2("300123456", "TWN", "900510", 'F', "271225"), 0.97, 50, 540)
        ));
        NormalizedDocument doc = service.interpret(new DocumentExtractionRequest(), raw);
        assertEquals("REVIEW_REQUIRED", doc.getValidation().get("status"));
    }

    private static String buildValidTd3Line2(String docNum, String nat, String dob, char sex, String exp) {
        String docC = String.valueOf(cd(docNum));
        String dobC = String.valueOf(cd(dob));
        String expC = String.valueOf(cd(exp));
        String opt = "<<<<<<<<<<<<<<";
        String optC = "<";
        String comp = String.valueOf(cd(docNum + docC + dob + dobC + exp + expC + opt + optC));
        return docNum + docC + nat + dob + dobC + sex + exp + expC + opt + optC + comp;
    }

    private static char cd(String s) {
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
