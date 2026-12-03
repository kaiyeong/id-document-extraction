package com.ubicompsystem.document.model;

import java.util.Map;

public class HealthResponse {
    private String status;
    private boolean ready;
    private String service;
    private String version;
    private Map<String, ProviderStatus> providers;

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public boolean isReady() {
        return ready;
    }

    public void setReady(boolean ready) {
        this.ready = ready;
    }

    public String getService() {
        return service;
    }

    public void setService(String service) {
        this.service = service;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public Map<String, ProviderStatus> getProviders() {
        return providers;
    }

    public void setProviders(Map<String, ProviderStatus> providers) {
        this.providers = providers;
    }
}
