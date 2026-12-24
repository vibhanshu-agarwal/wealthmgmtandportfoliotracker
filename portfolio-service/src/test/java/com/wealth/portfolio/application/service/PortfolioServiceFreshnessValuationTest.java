package com.wealth.portfolio.application.service;

import com.wealth.portfolio.application.port.out.ValuationStore;
import com.wealth.portfolio.application.port.out.PortfolioStore;
import com.wealth.portfolio.application.port.in.PortfolioSummary;
import com.wealth.portfolio.application.AssetPriceFreshnessProperties;
import com.wealth.portfolio.application.FxProperties;
import com.wealth.portfolio.application.port.out.FxRateProvider;
import com.wealth.portfolio.application.port.out.HoldingValuationRow;
import com.wealth.portfolio.domain.FreshnessState;
import com.wealth.portfolio.domain.FxRateUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Task 8.6: valuation rules for stale / unknown / missing, empty portfolio, and unchanged FX skip.
 */
@ExtendWith(MockitoExtension.class)
class PortfolioServiceFreshnessValuationTest {

    private static final String USER_ID = "00000000-0000-0000-0000-000000000001";
    // Runtime-relative, not a fixed literal: PortfolioService#getSummary evaluates freshness
    // against real Instant.now(), so a hardcoded past date drifts out of the 50h threshold as
    // real time passes, silently flipping "fresh" fixtures to STALE independent of any code change.
    private static final Instant NOWISH = Instant.now();

    @Mock FxRateProvider fxRateProvider;
    @Mock PortfolioStore portfolioStore;
    @Mock ValuationStore valuationStore;

    PortfolioService service;

    @BeforeEach
    void setUp() {
        service =
                new PortfolioService(
                        portfolioStore,
                        valuationStore,
                        fxRateProvider,
                        new FxProperties("USD", null, null, null),
                        AssetPriceFreshnessProperties.defaults());
        when(portfolioStore.userExists(UUID.fromString(USER_ID))).thenReturn(true);
        when(portfolioStore.findByUserId(USER_ID)).thenReturn(List.of());
    }

    @Test
    void emptyPortfolio_isFreshWithZeroCountsAndAbsentTimestamp() {
        when(valuationStore.holdingRows(USER_ID))
                .thenReturn(List.of());

        PortfolioSummary summary = service.getSummary(USER_ID);

        assertThat(summary.totalValue()).isEqualByComparingTo("0");
        assertThat(summary.partialValuation()).isFalse();
        assertThat(summary.assetPriceFreshness().state()).isEqualTo(FreshnessState.FRESH);
        assertThat(summary.assetPriceFreshness().staleHoldings()).isZero();
        assertThat(summary.assetPriceFreshness().unknownPriceHoldings()).isZero();
        assertThat(summary.assetPriceFreshness().missingPriceHoldings()).isZero();
        assertThat(summary.assetPriceFreshness().oldestKnownAssetPriceObservationTimestamp()).isNull();
    }

    @Test
    void staleHolding_isIncludedInTotal_andDoesNotSetPartialValuation() {
        Instant staleAt = NOWISH.minusSeconds(51 * 3600);
        when(valuationStore.holdingRows(USER_ID))
                .thenReturn(
                        List.of(
                                new HoldingValuationRow(
                                        "AAPL",
                                        new BigDecimal("5"),
                                        new BigDecimal("200"),
                                        "USD",
                                        true,
                                        staleAt)));

        PortfolioSummary summary = service.getSummary(USER_ID);

        assertThat(summary.totalValue()).isEqualByComparingTo("1000.0000");
        assertThat(summary.partialValuation()).isFalse();
        assertThat(summary.assetPriceFreshness().state()).isEqualTo(FreshnessState.STALE);
        assertThat(summary.assetPriceFreshness().staleHoldings()).isEqualTo(1);
        assertThat(summary.assetPriceFreshness().oldestKnownAssetPriceObservationTimestamp())
                .isEqualTo(staleAt);
    }

    @Test
    void unknownHolding_isIncludedInTotal() {
        when(valuationStore.holdingRows(USER_ID))
                .thenReturn(
                        List.of(
                                new HoldingValuationRow(
                                        "AAPL",
                                        new BigDecimal("5"),
                                        new BigDecimal("200"),
                                        "USD",
                                        true,
                                        null)));

        PortfolioSummary summary = service.getSummary(USER_ID);

        assertThat(summary.totalValue()).isEqualByComparingTo("1000.0000");
        assertThat(summary.partialValuation()).isFalse();
        assertThat(summary.assetPriceFreshness().state()).isEqualTo(FreshnessState.UNKNOWN);
        assertThat(summary.assetPriceFreshness().unknownPriceHoldings()).isEqualTo(1);
        assertThat(summary.assetPriceFreshness().oldestKnownAssetPriceObservationTimestamp()).isNull();
    }

    @Test
    void missingHolding_isExcludedAndSetsPartialValuation() {
        when(valuationStore.holdingRows(USER_ID))
                .thenReturn(
                        List.of(
                                new HoldingValuationRow("AAPL", new BigDecimal("5"), new BigDecimal("200"), "USD"),
                                new HoldingValuationRow(
                                        "MSFT", new BigDecimal("1"), null, null, false, null)));

        PortfolioSummary summary = service.getSummary(USER_ID);

        assertThat(summary.totalValue()).isEqualByComparingTo("1000.0000");
        assertThat(summary.partialValuation()).isTrue();
        assertThat(summary.assetPriceFreshness().state()).isEqualTo(FreshnessState.MISSING);
        assertThat(summary.assetPriceFreshness().missingPriceHoldings()).isEqualTo(1);
    }

    @Test
    void unavailableFx_stillExcludesAndSetsPartialValuation_withoutChangingFreshnessMeaning() {
        Instant observedAt = NOWISH.minusSeconds(3600);
        when(valuationStore.holdingRows(USER_ID))
                .thenReturn(
                        List.of(
                                new HoldingValuationRow(
                                        "AAPL",
                                        new BigDecimal("5"),
                                        new BigDecimal("200"),
                                        "USD",
                                        true,
                                        observedAt),
                                new HoldingValuationRow(
                                        "EXOTIC",
                                        new BigDecimal("1"),
                                        new BigDecimal("50"),
                                        "XYZ",
                                        true,
                                        observedAt)));
        when(fxRateProvider.getRate("XYZ", "USD"))
                .thenThrow(new FxRateUnavailableException("XYZ", "USD", null));

        PortfolioSummary summary = service.getSummary(USER_ID);

        assertThat(summary.totalValue()).isEqualByComparingTo("1000.0000");
        assertThat(summary.partialValuation()).isTrue();
        assertThat(summary.assetPriceFreshness().state()).isEqualTo(FreshnessState.FRESH);
        assertThat(summary.assetPriceFreshness().missingPriceHoldings()).isZero();
        assertThat(summary.assetPriceFreshness().oldestKnownAssetPriceObservationTimestamp())
                .isEqualTo(observedAt);
    }
}
