package com.ubicompsystem.document.model;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public class ProviderStatus {
    private String name;
    private boolean configured;
    private boolean healthy;
    private String status;
    private String message;

    public ProviderStatus() {
    }

    public ProviderStatus(String name, boolean configured, boolean healthy, String status, String message) {
        this.name = name;
        this.configured = configured;
        this.healthy = healthy;
        this.status = status;
        this.message = message;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public boolean isConfigured() {
        return configured;
    }

    public void setConfigured(boolean configured) {
        this.configured = configured;
    }

    public boolean isHealthy() {
        return healthy;
    }

    public void setHealthy(boolean healthy) {
        this.healthy = healthy;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
