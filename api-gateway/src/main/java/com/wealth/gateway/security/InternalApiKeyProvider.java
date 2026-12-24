package com.wealth.gateway.security;

import org.springframework.stereotype.Component;

@Component
public final class InternalApiKeyProvider {

    private final String value;

    public InternalApiKeyProvider() {
        this(System.getenv("INTERNAL_API_KEY"));
    }

    public InternalApiKeyProvider(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public boolean isConfigured() {
        return value != null && !value.isBlank();
    }
}
