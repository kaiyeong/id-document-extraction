package com.ubicompsystem.document.parser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Intermediate parsed document fields + per-field source confidence and warnings
 * before final reconciliation, confidence evaluation, and validation.
 */
public class ParsedDocumentData {
    private String documentType;
    private String documentNumber;
    private String firstName;
    private String middleName;
    private String lastName;
    private String fullName;
    private String nationality;
    private String dateOfBirth;
    private String gender;
    private String issueDate;
    private String expiryDate;
    private String address;
    private String issuingCountry;

    private Map<String, Double> fieldConfidences = new LinkedHashMap<String, Double>();
    private Map<String, String> fieldSources = new LinkedHashMap<String, String>();
    private List<String> warnings = new ArrayList<String>();
    private List<String> validationErrors = new ArrayList<String>();
    private List<String> reasons = new ArrayList<String>();
    private List<Map<String, Object>> discrepancies = new ArrayList<Map<String, Object>>();
    private boolean manualVerificationRequired;

    public String getDocumentType() {
        return documentType;
    }

    public void setDocumentType(String documentType) {
        this.documentType = documentType;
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

    public String getIssueDate() {
        return issueDate;
    }

    public void setIssueDate(String issueDate) {
        this.issueDate = issueDate;
    }

    public String getExpiryDate() {
        return expiryDate;
    }

    public void setExpiryDate(String expiryDate) {
        this.expiryDate = expiryDate;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getIssuingCountry() {
        return issuingCountry;
    }

    public void setIssuingCountry(String issuingCountry) {
        this.issuingCountry = issuingCountry;
    }

    public Map<String, Double> getFieldConfidences() {
        return fieldConfidences;
    }

    public Map<String, String> getFieldSources() {
        return fieldSources;
    }

    public List<String> getWarnings() {
        return warnings;
    }

    public List<String> getValidationErrors() {
        return validationErrors;
    }

    public List<String> getReasons() {
        return reasons;
    }

    public List<Map<String, Object>> getDiscrepancies() {
        return discrepancies;
    }

    public boolean isManualVerificationRequired() {
        return manualVerificationRequired;
    }

    public void setManualVerificationRequired(boolean manualVerificationRequired) {
        this.manualVerificationRequired = manualVerificationRequired;
    }
}
