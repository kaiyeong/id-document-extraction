package com.ubicompsystem.document.normalizer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NormalizersTest {

    @Test
    public void mrzBirthDateCenturyBoundaries() {
        assertEquals("1999-01-01", DateNormalizer.normalizeMrzDate("990101", true, 2026));
        assertEquals("2000-12-31", DateNormalizer.normalizeMrzDate("001231", true, 2026));
        assertEquals("2026-05-10", DateNormalizer.normalizeMrzDate("260510", true, 2026));
        assertEquals("1927-05-10", DateNormalizer.normalizeMrzDate("270510", true, 2026));
    }

    @Test
    public void mrzExpiryDateCenturyBoundaries() {
        assertEquals("2033-11-30", DateNormalizer.normalizeMrzDate("331130", false, 2026));
        assertEquals("1995-01-01", DateNormalizer.normalizeMrzDate("950101", false, 2026));
    }

    @Test
    public void visualDatesNormalizedToIso() {
        assertEquals("2000-12-31", DateNormalizer.normalizeVisualDate("31.12.2000"));
        assertEquals("1990-01-01", DateNormalizer.normalizeVisualDate("JANUARY 01, 1990"));
        assertEquals("1990-01-01", DateNormalizer.normalizeVisualDate("JANUARY01,1990"));
        assertEquals("2002-03-06", DateNormalizer.normalizeVisualDate("06MAR 2002"));
        assertEquals("2026-08-08", DateNormalizer.normalizeVisualDate("08AUG2026"));
        assertEquals("2017-12-25", DateNormalizer.normalizeVisualDate("25-DEC-2017"));
        assertEquals("2017-12-25", DateNormalizer.normalizeVisualDate("25.DEC.2017"));
        assertEquals("2017-12-25", DateNormalizer.normalizeVisualDate("25/DEC/2017"));
        assertEquals("2027-12-25", DateNormalizer.normalizeVisualDate("25DEC2027"));
        assertEquals("2033-11-30", DateNormalizer.normalizeVisualDate("30/11/2033"));
        assertTrue(DateNormalizer.isValidIsoDate("2000-12-31"));
        assertNull(DateNormalizer.normalizeVisualDate("not-a-date"));
    }

    @Test
    public void nationalityNormalizerMapsAliasesToIso3() {
        assertEquals("MYS", NationalityNormalizer.normalizeToIso3("MALAYSIAN"));
        assertEquals("AUT", NationalityNormalizer.normalizeToIso3("Österreich"));
        assertEquals("DEU", NationalityNormalizer.normalizeToIso3("D"));
        assertEquals("UTO", NationalityNormalizer.normalizeToIso3("Utopia"));
        assertNull(NationalityNormalizer.normalizeToIso3("UNKNOWN_PLACE"));
    }

    @Test
    public void nameNormalizerCleansFillersAndWhitespace() {
        assertEquals("DOE JOHN", NameNormalizer.normalize("DOE<<JOHN<<<"));
        assertEquals("JOHN MICHAEL DOE", NameNormalizer.combineFullName("JOHN", "MICHAEL", "DOE"));
    }
}
