package com.ubicompsystem.document.normalizer;

import java.time.LocalDate;
import java.time.Year;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class DateNormalizer {

    private static final DateTimeFormatter ISO_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE;

    private static DateTimeFormatter ciPattern(String pattern) {
        return new DateTimeFormatterBuilder()
                .parseCaseInsensitive()
                .appendPattern(pattern)
                .toFormatter(Locale.ENGLISH)
                .withResolverStyle(ResolverStyle.STRICT);
    }

    private static final List<DateTimeFormatter> VISUAL_FORMATS = Arrays.asList(
            ciPattern("uuuu-MM-dd"),
            ciPattern("dd.MM.uuuu"),
            ciPattern("dd/MM/uuuu"),
            ciPattern("dd-MM-uuuu"),
            ciPattern("uuuu/MM/dd"),
            ciPattern("uuuuMMdd"),
            ciPattern("dd MMM uuuu"),
            ciPattern("d MMM uuuu"),
            ciPattern("dd-MMM-uuuu"),
            ciPattern("d-MMM-uuuu"),
            ciPattern("dd.MMM.uuuu"),
            ciPattern("d.MMM.uuuu"),
            ciPattern("dd/MMM/uuuu"),
            ciPattern("d/MMM/uuuu"),
            ciPattern("ddMMM uuuu"),
            ciPattern("dMMM uuuu"),
            ciPattern("ddMMMuuuu"),
            ciPattern("dMMMuuuu"),
            ciPattern("dd MMMuuuu"),
            ciPattern("d MMMuuuu"),
            ciPattern("dd MMMM uuuu"),
            ciPattern("d MMMM uuuu"),
            ciPattern("dd-MMMM-uuuu"),
            ciPattern("dd.MMMM.uuuu"),
            ciPattern("dd/MMMM/uuuu"),
            ciPattern("ddMMMM uuuu"),
            ciPattern("ddMMMMuuuu"),
            ciPattern("MMM dd, uuuu"),
            ciPattern("MMM d, uuuu"),
            ciPattern("MMMM dd, uuuu"),
            ciPattern("MMMM d, uuuu"),
            ciPattern("MMMMdd,uuuu"),
            ciPattern("MMMMd,uuuu"),
            ciPattern("MMMdd,uuuu"),
            ciPattern("MMMd,uuuu"),
            ciPattern("MMMM dd,uuuu"),
            ciPattern("MMM dd,uuuu")
    );

    private DateNormalizer() {
    }

    /**
     * Parses a 6-digit MRZ date (YYMMDD) for birth dates.
     * Century rule: if yy > currentYearTwoDigit, 1900 + yy; else 2000 + yy.
     */
    public static String normalizeMrzBirthDate(String yymmdd) {
        return normalizeMrzDate(yymmdd, true, Year.now().getValue());
    }

    /**
     * Parses a 6-digit MRZ date (YYMMDD) for expiry dates.
     * Century rule: 2000 + yy unless yy is more than 30 years ahead of current two-digit year
     * (e.g. 80..99 in 2026 -> 1980..1999).
     */
    public static String normalizeMrzExpiryDate(String yymmdd) {
        return normalizeMrzDate(yymmdd, false, Year.now().getValue());
    }

    public static String normalizeMrzDate(String yymmdd, boolean isBirthDate, int referenceYear) {
        if (yymmdd == null || !yymmdd.matches("\\d{6}")) {
            return null;
        }
        int yy = Integer.parseInt(yymmdd.substring(0, 2));
        int mm = Integer.parseInt(yymmdd.substring(2, 4));
        int dd = Integer.parseInt(yymmdd.substring(4, 6));

        int currentTwoDigit = referenceYear % 100;
        int fullYear;
        if (isBirthDate) {
            fullYear = (yy > currentTwoDigit) ? (1900 + yy) : (2000 + yy);
        } else {
            int expiryUpperPivot = (currentTwoDigit + 50) % 100;
            if (currentTwoDigit + 50 < 100) {
                fullYear = (yy > expiryUpperPivot) ? (1900 + yy) : (2000 + yy);
            } else {
                fullYear = (yy > expiryUpperPivot && yy <= currentTwoDigit + 50) ? (2000 + yy) : (1900 + yy);
            }
        }

        try {
            LocalDate date = LocalDate.of(fullYear, mm, dd);
            return date.format(ISO_FORMAT);
        } catch (Exception ex) {
            return null;
        }
    }

    public static String normalizeVisualDate(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String cleaned = raw.trim().replaceAll("\\s+", " ");
        for (DateTimeFormatter fmt : VISUAL_FORMATS) {
            try {
                LocalDate date = LocalDate.parse(cleaned, fmt);
                return date.format(ISO_FORMAT);
            } catch (DateTimeParseException ignored) {
            }
        }
        return null;
    }

    public static boolean isValidIsoDate(String isoDate) {
        if (isoDate == null || !isoDate.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return false;
        }
        try {
            LocalDate.parse(isoDate, ISO_FORMAT);
            return true;
        } catch (DateTimeParseException ex) {
            return false;
        }
    }
}
