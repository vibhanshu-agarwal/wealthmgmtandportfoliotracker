package com.wealth.portfolio.adapter.in.web.internal;


import com.wealth.portfolio.adapter.in.web.composition.StrictExpectedVersionDeserializer;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Demo-reset request envelope. Carries only the caller-observed portfolio version; the demo user
 * identity is compiled into {@code DemoResetService}, never accepted from the wire.
 */
public record DemoResetRequest(
        @NotNull
        @JsonDeserialize(using = StrictExpectedVersionDeserializer.class)
        Long expectedVersion) {}
