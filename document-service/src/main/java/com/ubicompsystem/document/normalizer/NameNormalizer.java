package com.ubicompsystem.document.normalizer;

public final class NameNormalizer {

    private NameNormalizer() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replace("<", " ")
                .replaceAll("\\s+", " ")
                .trim()
                .toUpperCase();
        return cleaned.isEmpty() ? null : cleaned;
    }

    /**
     * Splits a given-names string into [firstName, middleName], matching MRZ splitting semantics.
     * Example: "JOHN WEI" -> ["JOHN", "WEI"], "JOHN WEI KIAT" -> ["JOHN", "WEI KIAT"], "MARIA" -> ["MARIA", null].
     */
    public static String[] splitGivenNames(String raw) {
        String norm = normalize(raw);
        if (norm == null) {
            return new String[]{null, null};
        }
        int sp = norm.indexOf(' ');
        if (sp < 0) {
            return new String[]{norm, null};
        }
        String first = norm.substring(0, sp).trim();
        String middle = norm.substring(sp + 1).trim();
        return new String[]{first.isEmpty() ? null : first, middle.isEmpty() ? null : middle};
    }

    public static String combineFullName(String firstName, String middleName, String lastName) {
        StringBuilder sb = new StringBuilder();
        appendPart(sb, firstName);
        appendPart(sb, middleName);
        appendPart(sb, lastName);
        String result = sb.toString().trim();
        return result.isEmpty() ? null : result;
    }

    private static void appendPart(StringBuilder sb, String part) {
        if (part != null && !part.trim().isEmpty()) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(part.trim());
        }
    }
}
