package com.ubicompsystem.document.model;

public enum DocumentType {
    PASSPORT,
    MYKAD,
    NRIC,
    PHILSYS,
    KTP,
    NATIONAL_ID,
    TRAVEL_DOCUMENT,
    UNKNOWN;

    public static DocumentType fromString(String value) {
        if (value == null || value.trim().isEmpty()) {
            return UNKNOWN;
        }
        try {
            return DocumentType.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return UNKNOWN;
        }
    }
}
