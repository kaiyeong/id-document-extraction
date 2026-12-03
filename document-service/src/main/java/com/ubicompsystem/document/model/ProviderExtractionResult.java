package com.ubicompsystem.document.model;

import java.util.ArrayList;
import java.util.List;

public class ProviderExtractionResult {
    private boolean success;
    private String providerName;
    private String engineVersion;
    private long processingTimeMs;
    private int imageWidth;
    private int imageHeight;
    private List<OcrTextBlock> textBlocks = new ArrayList<OcrTextBlock>();
    private List<MrzCandidate> mrzCandidates = new ArrayList<MrzCandidate>();
    private List<String> warnings = new ArrayList<String>();
    private NormalizedDocument normalizedDocument;

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getProviderName() {
        return providerName;
    }

    public void setProviderName(String providerName) {
        this.providerName = providerName;
    }

    public String getEngineVersion() {
        return engineVersion;
    }

    public void setEngineVersion(String engineVersion) {
        this.engineVersion = engineVersion;
    }

    public long getProcessingTimeMs() {
        return processingTimeMs;
    }

    public void setProcessingTimeMs(long processingTimeMs) {
        this.processingTimeMs = processingTimeMs;
    }

    public int getImageWidth() {
        return imageWidth;
    }

    public void setImageWidth(int imageWidth) {
        this.imageWidth = imageWidth;
    }

    public int getImageHeight() {
        return imageHeight;
    }

    public void setImageHeight(int imageHeight) {
        this.imageHeight = imageHeight;
    }

    public List<OcrTextBlock> getTextBlocks() {
        return textBlocks;
    }

    public void setTextBlocks(List<OcrTextBlock> textBlocks) {
        this.textBlocks = textBlocks != null ? textBlocks : new ArrayList<OcrTextBlock>();
    }

    public List<MrzCandidate> getMrzCandidates() {
        return mrzCandidates;
    }

    public void setMrzCandidates(List<MrzCandidate> mrzCandidates) {
        this.mrzCandidates = mrzCandidates != null ? mrzCandidates : new ArrayList<MrzCandidate>();
    }

    public List<String> getWarnings() {
        return warnings;
    }

    public void setWarnings(List<String> warnings) {
        this.warnings = warnings != null ? warnings : new ArrayList<String>();
    }

    public NormalizedDocument getNormalizedDocument() {
        return normalizedDocument;
    }

    public void setNormalizedDocument(NormalizedDocument normalizedDocument) {
        this.normalizedDocument = normalizedDocument;
    }
}
