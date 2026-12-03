package com.ubicompsystem.document.model;

import java.util.List;

public class MrzCandidate {
    private String text;
    private double confidence;
    private List<List<Double>> boundingBox;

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
}
