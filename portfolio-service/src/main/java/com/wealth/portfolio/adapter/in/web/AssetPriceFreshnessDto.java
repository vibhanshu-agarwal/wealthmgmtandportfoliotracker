package com.wealth.portfolio.adapter.in.web;

import com.wealth.portfolio.application.port.in.PortfolioSummary;
import com.wealth.portfolio.domain.FreshnessState;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;

/**
 * Asset-price freshness only — not whole-valuation freshness. FX rate age is out of scope
 * (Requirement 9.46, 9.47).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AssetPriceFreshnessDto(
        FreshnessState state,
        Instant oldestKnownAssetPriceObservationTimestamp,
        int staleHoldings,
        int unknownPriceHoldings,
        int missingPriceHoldings) {

    public static AssetPriceFreshnessDto from(PortfolioSummary.Freshness freshness) {
        return new AssetPriceFreshnessDto(
                freshness.state(),
                freshness.oldestKnownAssetPriceObservationTimestamp(),
                freshness.staleHoldings(),
                freshness.unknownPriceHoldings(),
                freshness.missingPriceHoldings());
    }
}
