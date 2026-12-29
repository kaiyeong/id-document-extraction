package com.ubicompsystem.document.normalizer;

public final class DocumentNumberNormalizer {

    private DocumentNumberNormalizer() {
    }

    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replace("<", "")
                .replaceAll("[\\s]+", "")
                .trim()
                .toUpperCase();
        return cleaned.isEmpty() ? null : cleaned;
    }

    public static String normalizeForComparison(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replace("<", "")
                .replaceAll("[\\s-]+", "")
                .trim()
                .toUpperCase();
        return cleaned.isEmpty() ? null : cleaned;
    }

    /**
     * Normalizes a document number for OCR-tolerant comparison by treating 'O' and '0' as equivalent.
     */
    public static String normalizeOcrEquivalent(String raw) {
        String base = normalizeForComparison(raw);
        return base == null ? null : base.replace('O', '0');
    }
}
