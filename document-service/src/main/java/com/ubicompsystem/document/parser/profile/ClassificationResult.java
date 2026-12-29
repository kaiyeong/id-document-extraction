package com.ubicompsystem.document.parser.profile;

import com.ubicompsystem.document.model.DocumentType;
import java.util.ArrayList;
import java.util.List;

public class ClassificationResult {
    private DocumentProfile matchedProfile;
    private DocumentType documentType;
    private String issuingCountry;
    private double confidence;
    private List<String> signals = new ArrayList<String>();
    private List<String> warnings = new ArrayList<String>();
    private boolean manualVerificationRequired;

    public DocumentProfile getMatchedProfile() {
        return matchedProfile;
    }

    public void setMatchedProfile(DocumentProfile matchedProfile) {
        this.matchedProfile = matchedProfile;
    }

    public DocumentType getDocumentType() {
        return documentType;
    }

    public void setDocumentType(DocumentType documentType) {
        this.documentType = documentType;
    }

    public String getIssuingCountry() {
        return issuingCountry;
    }

    public void setIssuingCountry(String issuingCountry) {
        this.issuingCountry = issuingCountry;
    }

    public double getConfidence() {
        return confidence;
    }

    public void setConfidence(double confidence) {
        this.confidence = confidence;
    }

    public List<String> getSignals() {
        return signals;
    }

    public void setSignals(List<String> signals) {
        this.signals = signals;
    }

    public List<String> getWarnings() {
        return warnings;
    }

    public void setWarnings(List<String> warnings) {
        this.warnings = warnings;
    }

    public boolean isManualVerificationRequired() {
        return manualVerificationRequired;
    }

    public void setManualVerificationRequired(boolean manualVerificationRequired) {
        this.manualVerificationRequired = manualVerificationRequired;
    }
}
