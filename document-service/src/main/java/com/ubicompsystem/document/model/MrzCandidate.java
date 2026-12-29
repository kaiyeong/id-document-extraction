package com.ubicompsystem.document.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class MrzCandidate {
    private String text;
    private double confidence;
    private List<List<Double>> boundingBox;
    private String refinedText;
    private Double refinedConfidence;
    private Boolean refineMismatch;

    public MrzCandidate() {
    }

    public MrzCandidate(String text, double confidence, List<List<Double>> boundingBox) {
        this.text = text;
        this.confidence = confidence;
        this.boundingBox = boundingBox;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public double getConfidence() {
        return confidence;
    }

    public void setConfidence(double confidence) {
        this.confidence = confidence;
    }

    public List<List<Double>> getBoundingBox() {
        return boundingBox;
    }

    public void setBoundingBox(List<List<Double>> boundingBox) {
        this.boundingBox = boundingBox;
    }

    public String getRefinedText() {
        return refinedText;
    }

    public void setRefinedText(String refinedText) {
        this.refinedText = refinedText;
    }

    public Double getRefinedConfidence() {
        return refinedConfidence;
    }

    public void setRefinedConfidence(Double refinedConfidence) {
        this.refinedConfidence = refinedConfidence;
    }

    public Boolean getRefineMismatch() {
        return refineMismatch;
    }

    public void setRefineMismatch(Boolean refineMismatch) {
        this.refineMismatch = refineMismatch;
    }

    public boolean isRefineMismatch() {
        return Boolean.TRUE.equals(refineMismatch);
    }
}
