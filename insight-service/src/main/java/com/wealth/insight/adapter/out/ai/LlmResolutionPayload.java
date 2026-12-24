package com.wealth.insight.adapter.out.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.wealth.insight.domain.Intent;
import com.wealth.insight.domain.LlmResolution;

import java.util.List;

/** The JSON answer of the model. Fields it adds on its own are ignored instead of failing the call. */
@JsonIgnoreProperties(ignoreUnknown = true)
record LlmResolutionPayload(
        Intent intent,
        List<String> entities,
        List<String> resolvedTickers,
        List<String> candidateTickers,
        String categoryFilter,
        String clarificationReason
) {
    LlmResolution toDomain() {
        return new LlmResolution(
                intent, entities, resolvedTickers, candidateTickers, categoryFilter, clarificationReason);
    }
}
