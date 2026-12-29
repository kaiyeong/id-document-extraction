package com.ubicompsystem.document.parser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.ubicompsystem.document.model.MrzCandidate;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

public class MrzParserTest {

    private final MrzParser parser = new MrzParser();

    @Test
    public void validTd3SpecimenWithAllCheckDigitsAndMiddleName() {
        // ICAO 9303 Doc 9303 example-style TD3
        String l1 = "P<UTOERIKSSON<<ANNA<MARIA<<<<<<<<<<<<<<<<<<<";
        String l2 = "L898902C36UTO7408122F1204159ZE184226B<<<<<10";
        // Recompute exact composite check digit for l2[0..9]+l2[13..19]+l2[21..42]
        int comp = MrzParser.computeCheckDigit(l2.substring(0, 10) + l2.substring(13, 20) + l2.substring(21, 43));
        l2 = l2.substring(0, 43) + comp;

        MrzParseResult res = parser.parse(Arrays.asList(
                new MrzCandidate(l1, 0.96, Collections.<java.util.List<Double>>emptyList()),
                new MrzCandidate(l2, 0.95, Collections.<java.util.List<Double>>emptyList())
        ));

        assertTrue(res.isValid());
        assertEquals("TD3", res.getFormat());
        assertEquals("UTO", res.getIssuingCountry());
        assertEquals("ERIKSSON", res.getLastName());
        assertEquals("ANNA", res.getFirstName());
        assertEquals("MARIA", res.getMiddleName());
        assertEquals("ANNA MARIA ERIKSSON", res.getFullName());
        assertEquals("L898902C3", res.getDocumentNumber());
        assertEquals("1974-08-12", res.getDateOfBirth());
        assertEquals("F", res.getGender());
        assertEquals("2012-04-15", res.getExpiryDate());
    }

    @Test
    public void validTd3WithCollapsedFillersNormalized() {
        String l1 = "PPAUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<";
        String l2 = "AP12345673AUT0012315F3311307<<<<<<<<<<<<<<<8";
        MrzParseResult res = parser.parse(Arrays.asList(
                new MrzCandidate(l1, 0.80, Collections.<java.util.List<Double>>emptyList()),
                new MrzCandidate(l2, 0.93, Collections.<java.util.List<Double>>emptyList())
        ));

        assertTrue(res.isValid());
        assertTrue(res.isFillersNormalized());
        assertEquals("AUT", res.getIssuingCountry());
        assertEquals("SPECIMEN", res.getLastName());
        assertEquals("MARIA", res.getFirstName());
        assertEquals("AP1234567", res.getDocumentNumber());
        assertEquals("2000-12-31", res.getDateOfBirth());
        assertEquals("F", res.getGender());
        assertEquals("2033-11-30", res.getExpiryDate());
    }

    @Test
    public void corruptedCheckDigitsDetectedAsInvalid() {
        String l1 = "P<AUTSPECIMEN<<MARIA<<<<<<<<<<<<<<<<<<<<<<<<";
        // Corrupt document number check digit (3 -> 4)
        String l2BadDoc = "AP12345674AUT0012315F3311307<<<<<<<<<<<<<<<8";
        MrzParseResult r1 = parser.tryParseTd3(l1, l2BadDoc, 0.9);
        assertFalse(r1.isValid());
        assertFalse(r1.getCheckDigits().get("documentNumber"));
        assertTrue(r1.getWarnings().contains("MRZ document number check digit failed."));

        // Corrupt DOB check digit (5 -> 6)
        String l2BadDob = "AP12345673AUT0012316F3311307<<<<<<<<<<<<<<<8";
        MrzParseResult r2 = parser.tryParseTd3(l1, l2BadDob, 0.9);
        assertFalse(r2.isValid());
        assertFalse(r2.getCheckDigits().get("dateOfBirth"));
        assertTrue(r2.getWarnings().contains("MRZ date of birth check digit failed."));

        // Corrupt expiry check digit (7 -> 9)
        String l2BadExp = "AP12345673AUT0012315F3311309<<<<<<<<<<<<<<<8";
        MrzParseResult r3 = parser.tryParseTd3(l1, l2BadExp, 0.9);
        assertFalse(r3.isValid());
        assertFalse(r3.getCheckDigits().get("expiryDate"));
        assertTrue(r3.getWarnings().contains("MRZ expiry date check digit failed."));

        // Corrupt composite check digit (8 -> 1)
        String l2BadComp = "AP12345673AUT0012315F3311307<<<<<<<<<<<<<<<1";
        MrzParseResult r4 = parser.tryParseTd3(l1, l2BadComp, 0.9);
        assertFalse(r4.isValid());
        assertFalse(r4.getCheckDigits().get("composite"));
        assertTrue(r4.getWarnings().contains("MRZ composite check digit failed."));
    }

    @Test
    public void ocrCharacterCorrectionAppliesInNumericAndAlphaPositions() {
        assertEquals("001231", MrzParser.correctNumeric("OOI23I".replace("I", "1")));
        assertEquals("01258", MrzParser.correctNumeric("OIZSB"));
        assertEquals("AUT", MrzParser.correctAlpha("AUT"));
        assertEquals("OISZB", MrzParser.correctAlpha("01528"));
    }

    @Test
    public void td1ThreeLineMrzParsedAndValidated() {
        String l1Prefix = "I<UTOD23145890";
        int docChk = MrzParser.computeCheckDigit("D23145890");
        String l1 = l1Prefix + docChk + "<<<<<<<<<<<<<<<";

        String dob = "740812";
        int dobChk = MrzParser.computeCheckDigit(dob);
        String exp = "120415";
        int expChk = MrzParser.computeCheckDigit(exp);
        String l2NoComp = dob + dobChk + "F" + exp + expChk + "UTO<<<<<<<<<<<";
        int comp = MrzParser.computeCheckDigit(l1.substring(5, 30) + l2NoComp.substring(0, 7) + l2NoComp.substring(8, 15) + l2NoComp.substring(18, 29));
        String l2 = l2NoComp + comp;
        String l3 = "ERIKSSON<<ANNA<MARIA<<<<<<<<<<";

        MrzParseResult res = parser.parse(Arrays.asList(
                new MrzCandidate(l1, 0.95, Collections.<java.util.List<Double>>emptyList()),
                new MrzCandidate(l2, 0.95, Collections.<java.util.List<Double>>emptyList()),
                new MrzCandidate(l3, 0.95, Collections.<java.util.List<Double>>emptyList())
        ));
        assertTrue(res.isValid());
        assertEquals("TD1", res.getFormat());
        assertEquals("D23145890", res.getDocumentNumber());
        assertEquals("ERIKSSON", res.getLastName());
    }
}
