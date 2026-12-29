package com.ubicompsystem.document.normalizer;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class NationalityNormalizer {

    private static final Map<String, String> ALIASES;
    private static final Set<String> ISO3_COUNTRIES;

    static {
        Set<String> isoSet = new HashSet<String>();
        for (String iso2 : Locale.getISOCountries()) {
            try {
                String iso3 = new Locale("", iso2).getISO3Country();
                if (iso3 != null && iso3.length() == 3) {
                    isoSet.add(iso3.toUpperCase(Locale.ENGLISH));
                }
            } catch (Exception ignored) {
            }
        }
        ISO3_COUNTRIES = Collections.unmodifiableSet(isoSet);
        Map<String, String> map = new HashMap<String, String>();
        // Standard ISO alpha-3 & ICAO codes
        map.put("MYS", "MYS");
        map.put("MALAYSIA", "MYS");
        map.put("MALAYSIAN", "MYS");
        map.put("WARGANEGARA", "MYS");
        map.put("MY", "MYS");

        map.put("SGP", "SGP");
        map.put("SINGAPORE", "SGP");
        map.put("SINGAPOREAN", "SGP");
        map.put("SG", "SGP");

        map.put("IDN", "IDN");
        map.put("INDONESIA", "IDN");
        map.put("INDONESIAN", "IDN");
        map.put("ID", "IDN");

        map.put("PHL", "PHL");
        map.put("PHILIPPINES", "PHL");
        map.put("FILIPINO", "PHL");
        map.put("PH", "PHL");

        map.put("AUT", "AUT");
        map.put("AUSTRIA", "AUT");
        map.put("AUSTRIAN", "AUT");
        map.put("OSTERREICH", "AUT");
        map.put("ÖSTERREICH", "AUT");
        map.put("AT", "AUT");

        map.put("DEU", "DEU");
        map.put("D", "DEU");
        map.put("GERMANY", "DEU");
        map.put("GERMAN", "DEU");
        map.put("DE", "DEU");

        map.put("GBR", "GBR");
        map.put("UNITED KINGDOM", "GBR");
        map.put("BRITISH", "GBR");
        map.put("UK", "GBR");
        map.put("GB", "GBR");

        map.put("USA", "USA");
        map.put("UNITED STATES", "USA");
        map.put("AMERICAN", "USA");
        map.put("US", "USA");

        map.put("THA", "THA");
        map.put("THAILAND", "THA");
        map.put("THAI", "THA");
        map.put("TH", "THA");

        map.put("JPN", "JPN");
        map.put("JAPAN", "JPN");
        map.put("JAPANESE", "JPN");
        map.put("JP", "JPN");

        map.put("CHN", "CHN");
        map.put("CHINA", "CHN");
        map.put("CHINESE", "CHN");
        map.put("CN", "CHN");

        map.put("IND", "IND");
        map.put("INDIA", "IND");
        map.put("INDIAN", "IND");
        map.put("IN", "IND");

        map.put("AUS", "AUS");
        map.put("AUSTRALIA", "AUS");
        map.put("AUSTRALIAN", "AUS");
        map.put("AU", "AUS");

        // ICAO 9303 test country code
        map.put("UTO", "UTO");
        map.put("UTOPIA", "UTO");

        ALIASES = Collections.unmodifiableMap(map);
    }

    private NationalityNormalizer() {
    }

    /**
     * Normalizes a nationality or issuing-country string to ISO 3166 alpha-3.
     * Returns null when missing or unrecognized (never infers nationality from issuing country).
     */
    public static String normalizeToIso3(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String cleaned = raw.trim().toUpperCase(Locale.ENGLISH)
                .replace("<", "")
                .replaceAll("[^A-ZÖÄÜ\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        String mapped = ALIASES.get(cleaned);
        if (mapped != null) {
            return mapped;
        }
        if (cleaned.matches("[A-Z]{3}")) {
            return cleaned;
        }
        return null;
    }

    /**
     * Returns true only for real ISO 3166-1 alpha-3 country codes (e.g. MYS, AUT).
     * Test codes such as ICAO "UTO" return false.
     */
    public static boolean isIso3166Alpha3(String code) {
        if (code == null || code.length() != 3) {
            return false;
        }
        return ISO3_COUNTRIES.contains(code.toUpperCase(Locale.ENGLISH));
    }
}
