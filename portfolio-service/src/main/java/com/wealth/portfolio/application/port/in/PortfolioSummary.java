package com.wealth.portfolio.application.port.in;

import com.wealth.portfolio.domain.FreshnessState;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * @param partialValuation true when a holding is missing from {@code totalValue} because its price
 *                         or exchange rate is not known. An old price does not set it
 */
public record PortfolioSummary(
        String userId,
        int portfolioCount,
        int totalHoldings,
        BigDecimal totalValue,
        String baseCurrency,
        boolean partialValuation,
        Freshness assetPriceFreshness) {

    /** How recent the asset prices are. It says nothing about the exchange rates. */
    public record Freshness(
            FreshnessState state,
            Instant oldestKnownAssetPriceObservationTimestamp,
            int staleHoldings,
            int unknownPriceHoldings,
            int missingPriceHoldings) {}
}
