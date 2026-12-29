package com.ubicompsystem.document.parser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class MrzParseResult {
    private String format; // TD3, TD1, TD2
    private boolean valid;
    private boolean fillersNormalized;
    private boolean lengthMismatch;
    private boolean line1Missing;
    private boolean nameSeparatorMissing;
    private boolean line1RefineMismatch;
    private String rawNameZone;
    private String documentCode;
    private String issuingCountry;
    private String documentNumber;
    private String firstName;
    private String middleName;
    private String lastName;
    private String fullName;
    private String nationality;
    private String dateOfBirth;
    private String gender;
    private String expiryDate;
    private String optionalData;
    private double averageLineConfidence;
    private List<String> rawLines = new ArrayList<String>();
    private Map<String, Boolean> checkDigits = new LinkedHashMap<String, Boolean>();
    private Set<String> ocrCorrectedUncheckedFields = new LinkedHashSet<String>();
    private Map<String, String> ocrCorrections = new LinkedHashMap<String, String>();
    private List<String> warnings = new ArrayList<String>();

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public boolean isValid() {
        return valid;
    }

    public void setValid(boolean valid) {
        this.valid = valid;
    }

    public boolean isFillersNormalized() {
        return fillersNormalized;
    }

    public void setFillersNormalized(boolean fillersNormalized) {
        this.fillersNormalized = fillersNormalized;
    }

    public boolean isLengthMismatch() {
        return lengthMismatch;
    }

    public void setLengthMismatch(boolean lengthMismatch) {
        this.lengthMismatch = lengthMismatch;
    }

    public boolean isLine1Missing() {
        return line1Missing;
    }

    public void setLine1Missing(boolean line1Missing) {
        this.line1Missing = line1Missing;
    }

    public boolean isNameSeparatorMissing() {
        return nameSeparatorMissing;
    }

    public void setNameSeparatorMissing(boolean nameSeparatorMissing) {
        this.nameSeparatorMissing = nameSeparatorMissing;
    }

    public String getRawNameZone() {
        return rawNameZone;
    }

    public void setRawNameZone(String rawNameZone) {
        this.rawNameZone = rawNameZone;
    }

    public boolean hasFailedCheckDigit() {
        for (Boolean ok : checkDigits.values()) {
            if (Boolean.FALSE.equals(ok)) {
                return true;
            }
        }
        return false;
    }

    public String getDocumentCode() {
        return documentCode;
    }

    public void setDocumentCode(String documentCode) {
        this.documentCode = documentCode;
    }

    public String getIssuingCountry() {
        return issuingCountry;
    }

    public void setIssuingCountry(String issuingCountry) {
        this.issuingCountry = issuingCountry;
    }

    public String getDocumentNumber() {
        return documentNumber;
    }

    public void setDocumentNumber(String documentNumber) {
        this.documentNumber = documentNumber;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getMiddleName() {
        return middleName;
    }

    public void setMiddleName(String middleName) {
        this.middleName = middleName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getNationality() {
        return nationality;
    }

    public void setNationality(String nationality) {
        this.nationality = nationality;
    }

    public String getDateOfBirth() {
        return dateOfBirth;
    }

    public void setDateOfBirth(String dateOfBirth) {
        this.dateOfBirth = dateOfBirth;
    }

    public String getGender() {
        return gender;
    }

    public void setGender(String gender) {
        this.gender = gender;
    }

    public String getExpiryDate() {
        return expiryDate;
    }

    public void setExpiryDate(String expiryDate) {
        this.expiryDate = expiryDate;
    }

    public String getOptionalData() {
        return optionalData;
    }

    public void setOptionalData(String optionalData) {
        this.optionalData = optionalData;
    }

    public double getAverageLineConfidence() {
        return averageLineConfidence;
    }

    public void setAverageLineConfidence(double averageLineConfidence) {
        this.averageLineConfidence = averageLineConfidence;
    }

    public List<String> getRawLines() {
        return rawLines;
    }

    public void setRawLines(List<String> rawLines) {
        this.rawLines = rawLines;
    }

    public Map<String, Boolean> getCheckDigits() {
        return checkDigits;
    }

    public void setCheckDigits(Map<String, Boolean> checkDigits) {
        this.checkDigits = checkDigits;
    }

    public Set<String> getOcrCorrectedUncheckedFields() {
        return ocrCorrectedUncheckedFields;
    }

    public void setOcrCorrectedUncheckedFields(Set<String> ocrCorrectedUncheckedFields) {
        this.ocrCorrectedUncheckedFields = ocrCorrectedUncheckedFields;
    }

    public Map<String, String> getOcrCorrections() {
        return ocrCorrections;
    }

    public void setOcrCorrections(Map<String, String> ocrCorrections) {
        this.ocrCorrections = ocrCorrections;
    }

    public List<String> getWarnings() {
        return warnings;
    }

    public void setWarnings(List<String> warnings) {
        this.warnings = warnings;
    }

    public boolean isLine1RefineMismatch() {
        return line1RefineMismatch;
    }

    public void setLine1RefineMismatch(boolean line1RefineMismatch) {
        this.line1RefineMismatch = line1RefineMismatch;
    }
}
