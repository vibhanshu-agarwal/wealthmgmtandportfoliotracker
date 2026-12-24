package com.wealth.portfolio.application.service;

import com.wealth.portfolio.application.port.out.ValuationStore;
import com.wealth.portfolio.application.port.out.PortfolioStore;
import com.wealth.portfolio.application.port.in.PortfolioSummary;
import com.wealth.portfolio.application.FxProperties;
import com.wealth.portfolio.application.port.out.HoldingValuationRow;
import com.wealth.portfolio.domain.ExchangeRates;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Unit tests for {@link PortfolioService#getSummary} with fixed exchange rates. No Spring
 * context, no database, no network — pure arithmetic verification.
 */
@ExtendWith(MockitoExtension.class)
class PortfolioServiceFxTest {

  private static final String USER_ID = "00000000-0000-0000-0000-000000000001";

  @Mock PortfolioStore portfolioStore;
  @Mock ValuationStore valuationStore;

  /** Units per USD. A currency that is not here has no rate. */
  private final Map<String, BigDecimal> unitsPerUsd = new HashMap<>(Map.of("USD", BigDecimal.ONE));

  PortfolioService service;

  @BeforeEach
  void setUp() {
    FxProperties props = new FxProperties("USD", null, null, null);
    service =
        new PortfolioService(
            portfolioStore, valuationStore, () -> new ExchangeRates(unitsPerUsd), props,
            com.wealth.portfolio.application.AssetPriceFreshnessProperties.defaults(),
            mock(PlatformTransactionManager.class));
  }

  /** Sets the rate so that one unit of the currency is worth this many US dollars. */
  private void usdPerUnit(String currency, String usd) {
    unitsPerUsd.put(currency, BigDecimal.ONE.divide(new BigDecimal(usd), MathContext.DECIMAL64));
  }

  // Property 7: FX-normalised total value — 10 × 100 EUR × 1.08 = 1080.0000 USD
  @Test
  void totalValueConvertsEurHoldingToUsd() {
    when(portfolioStore.userExists(UUID.fromString(USER_ID))).thenReturn(true);
    when(portfolioStore.findByUserId(USER_ID)).thenReturn(List.of());
    when(valuationStore.holdingRows(USER_ID))
        .thenReturn(
            List.of(
                new HoldingValuationRow(
                    "EURASSET", new BigDecimal("10"), new BigDecimal("100"), "EUR")));
    usdPerUnit("EUR", "1.08");

    PortfolioSummary summary = service.getSummary(USER_ID);

    assertThat(summary.totalValue()).isEqualByComparingTo("1080.0000");
  }

  // Property 8: a USD portfolio is complete even when no rates are available
  @Test
  void theSameCurrencyNeedsNoRates() {
    unitsPerUsd.clear();
    when(portfolioStore.userExists(UUID.fromString(USER_ID))).thenReturn(true);
    when(portfolioStore.findByUserId(USER_ID)).thenReturn(List.of());
    when(valuationStore.holdingRows(USER_ID))
        .thenReturn(
            List.of(
                new HoldingValuationRow(
                    "AAPL", new BigDecimal("5"), new BigDecimal("200"), "USD")));

    PortfolioSummary summary = service.getSummary(USER_ID);

    assertThat(summary.totalValue()).isEqualByComparingTo("1000.0000");
    assertThat(summary.partialValuation()).isFalse();
  }

  // Property 9: baseCurrency propagation — DTO carries the configured base currency
  @Test
  void summaryDtoCarriesBaseCurrency() {
    when(portfolioStore.userExists(UUID.fromString(USER_ID))).thenReturn(true);
    when(portfolioStore.findByUserId(USER_ID)).thenReturn(List.of());
    when(valuationStore.holdingRows(USER_ID))
        .thenReturn(List.of());

    PortfolioSummary summary = service.getSummary(USER_ID);

    assertThat(summary.baseCurrency()).isEqualTo("USD");
  }

  // Task 6.2: FX unavailable → holding excluded from aggregate (partial-availability, not exception)
  @Test
  void unavailableRate_excludesHoldingFromAggregatePartialAvailability() {
    when(portfolioStore.userExists(UUID.fromString(USER_ID))).thenReturn(true);
    when(portfolioStore.findByUserId(USER_ID)).thenReturn(List.of());
    when(valuationStore.holdingRows(USER_ID))
        .thenReturn(
            List.of(
                // USD holding (valued), XYZ holding (FX unavailable → excluded)
                new HoldingValuationRow("AAPL", new BigDecimal("5"), new BigDecimal("200"), "USD"),
                new HoldingValuationRow("EXOTIC", new BigDecimal("1"), new BigDecimal("50"), "XYZ")));

    // Total should include only the USD holding (partial availability)
    PortfolioSummary summary = service.getSummary(USER_ID);
    assertThat(summary.totalValue())
        .as("XYZ holding should be excluded; only USD holding counted")
        .isEqualByComparingTo("1000.0000");
  }

  // Multi-currency portfolio: USD + EUR holdings aggregated correctly
  @Test
  void multiCurrencyPortfolioAggregatesCorrectly() {
    when(portfolioStore.userExists(UUID.fromString(USER_ID))).thenReturn(true);
    when(portfolioStore.findByUserId(USER_ID)).thenReturn(List.of());
    when(valuationStore.holdingRows(USER_ID))
        .thenReturn(
            List.of(
                new HoldingValuationRow(
                    "AAPL",
                    new BigDecimal("5"),
                    new BigDecimal("200"),
                    "USD"), // 5 × 200 × 1.0 = 1000
                new HoldingValuationRow(
                    "EURASSET",
                    new BigDecimal("10"),
                    new BigDecimal("100"),
                    "EUR") // 10 × 100 × 1.08 = 1080
                ));
    usdPerUnit("EUR", "1.08");

    PortfolioSummary summary = service.getSummary(USER_ID);

    // 1000 + 1080 = 2080
    assertThat(summary.totalValue()).isEqualByComparingTo("2080.0000");
  }
}
