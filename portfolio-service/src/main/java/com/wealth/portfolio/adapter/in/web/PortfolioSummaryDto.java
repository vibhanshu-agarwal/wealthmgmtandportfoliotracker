package com.wealth.portfolio.adapter.in.web;

import com.wealth.portfolio.application.port.in.PortfolioSummary;
import java.math.BigDecimal;

/**
 * Summary response for {@code GET /api/portfolio/summary}.
 *
 * @param partialValuation true when one or more holdings were excluded from {@code totalValue}
 *                         (unavailable FX or missing price). Staleness does not set this flag.
 */
public record PortfolioSummaryDto(
        String userId,
        int portfolioCount,
        int totalHoldings,
        BigDecimal totalValue,
        String baseCurrency,
        boolean partialValuation,
        AssetPriceFreshnessDto assetPriceFreshness
) {
    public static PortfolioSummaryDto from(PortfolioSummary summary) {
        return new PortfolioSummaryDto(
                summary.userId(),
                summary.portfolioCount(),
                summary.totalHoldings(),
                summary.totalValue(),
                summary.baseCurrency(),
                summary.partialValuation(),
                AssetPriceFreshnessDto.from(summary.assetPriceFreshness()));
    }
}
