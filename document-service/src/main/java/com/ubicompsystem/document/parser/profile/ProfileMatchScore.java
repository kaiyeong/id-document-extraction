package com.ubicompsystem.document.parser.profile;

import com.ubicompsystem.document.model.DocumentType;
import java.util.ArrayList;
import java.util.List;

public class ProfileMatchScore {
    private final String profileId;
    private final DocumentType documentType;
    private final String issuingCountry;
    private final double score;
    private final boolean supported;
    private final List<String> signals;

    public ProfileMatchScore(
            String profileId,
            DocumentType documentType,
            String issuingCountry,
            double score,
            boolean supported,
            List<String> signals) {
        this.profileId = profileId;
        this.documentType = documentType;
        this.issuingCountry = issuingCountry;
        this.score = Math.min(1.0, Math.max(0.0, score));
        this.supported = supported;
        this.signals = signals != null ? signals : new ArrayList<String>();
    }

    public String getProfileId() {
        return profileId;
    }

    public DocumentType getDocumentType() {
        return documentType;
    }

    public String getIssuingCountry() {
        return issuingCountry;
    }

    public double getScore() {
        return score;
    }

    public boolean isSupported() {
        return supported;
    }

    public List<String> getSignals() {
        return signals;
    }
}
