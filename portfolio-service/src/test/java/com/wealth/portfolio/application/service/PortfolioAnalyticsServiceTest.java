package com.wealth.portfolio.application.service;

import com.wealth.portfolio.adapter.out.persistence.PortfolioRepository;
import com.wealth.portfolio.adapter.out.persistence.UserRepository;
import com.wealth.portfolio.application.FxProperties;
import com.wealth.portfolio.application.port.in.PortfolioAnalyticsDto.HoldingAnalyticsDto;
import com.wealth.portfolio.application.port.in.PortfolioAnalyticsDto.PerformanceCoverageDto;
import com.wealth.portfolio.application.port.in.PortfolioAnalyticsDto.PerformancePointDto;
import com.wealth.portfolio.application.port.in.PortfolioAnalyticsDto;
import com.wealth.portfolio.application.port.out.AnalyticsQueryRow;
import com.wealth.portfolio.application.port.out.FxRateProvider;
import com.wealth.portfolio.domain.DisplayAssetClassMapper;
import com.wealth.portfolio.domain.FxRateUnavailableException;
import com.wealth.portfolio.domain.UserNotFoundException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;


import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * Unit tests for {@link PortfolioAnalyticsService}.
 *
 * <p>Covers core logic, Task 5 correctness properties, and parameterised edge cases:
 * <ul>
 *   <li>Task 5.1: real P&amp;L from cost basis (nullable; never coerced to 0)</li>
 *   <li>Task 5.2: tolerance-window 24h change (nullable; change basis label)</li>
 *   <li>Task 5.3: performance series coverage metadata (partial / synthetic flags)</li>
 *   <li>Task 5.4: canonical display asset-class mapping</li>
 * </ul>
 */
class PortfolioAnalyticsServiceTest {

    private JdbcTemplate jdbcTemplate;
    private UserRepository userRepository;
    private PortfolioRepository portfolioRepository;
    private FxRateProvider fxRateProvider;
    private FxProperties fxProperties;
    private SeedTickerRegistry seedTickerRegistry;
    private PortfolioAnalyticsService service;

    private static final String USER_ID = "550e8400-e29b-41d4-a716-446655440000";
    private static final String BASE_CURRENCY = "USD";

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        userRepository = mock(UserRepository.class);
        fxRateProvider = mock(FxRateProvider.class);
        fxProperties = mock(FxProperties.class);
        seedTickerRegistry = mock(SeedTickerRegistry.class);
        PortfolioRepository pr = mock(PortfolioRepository.class);
        this.portfolioRepository = pr;

        when(fxProperties.baseCurrency()).thenReturn(BASE_CURRENCY);
        when(userRepository.existsById(UUID.fromString(USER_ID))).thenReturn(true);
        when(portfolioRepository.existsByUserId(USER_ID)).thenReturn(true);
        // Default: any ticker not explicitly stubbed → empty → OTHER
        when(seedTickerRegistry.find(anyString())).thenReturn(Optional.empty());

        service = new PortfolioAnalyticsService(
                jdbcTemplate, userRepository, portfolioRepository,
                fxRateProvider, fxProperties, seedTickerRegistry,
                com.wealth.portfolio.application.AssetPriceFreshnessProperties.defaults());
    }

    // ── Core behaviour tests ─────────────────────────────────────────────────

    @Test
    void singleHolding_sameCurrency_noFxCall() {
        stubQuery(
                List.of(
                        holdingRow("AAPL", "10", "200.00", "USD", null, null, null, null, null),
                        historyRow("AAPL", "USD", daysAgo(2), "195.00"),
                        historyRow("AAPL", "USD", daysAgo(1), "198.00"),
                        historyRow("AAPL", "USD", daysAgo(0), "200.00"),
                        historyRow("AAPL", "USD", daysAgo(3), "192.00"),
                        historyRow("AAPL", "USD", daysAgo(4), "191.00"),
                        historyRow("AAPL", "USD", daysAgo(5), "190.00"),
                        historyRow("AAPL", "USD", daysAgo(6), "189.00")));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        verifyNoInteractions(fxRateProvider);
        assertThat(result.totalValue()).isEqualByComparingTo("2000.0000");
        assertThat(result.holdings()).hasSize(1);
        assertThat(result.holdings().getFirst().currentValueBase()).isEqualByComparingTo("2000.0000");
    }

    @Test
    void singleHolding_foreignCurrency_fxApplied() {
        when(fxRateProvider.getRate("EUR", "USD")).thenReturn(new BigDecimal("1.10"));

        stubQuery(
                List.of(
                        holdingRow("AAPL", "10", "100.00", "EUR", null, null, null, null, null),
                        historyRow("AAPL", "EUR", daysAgo(1), "98.00"),
                        historyRow("AAPL", "EUR", daysAgo(2), "97.00"),
                        historyRow("AAPL", "EUR", daysAgo(3), "96.00"),
                        historyRow("AAPL", "EUR", daysAgo(4), "95.00"),
                        historyRow("AAPL", "EUR", daysAgo(5), "94.00"),
                        historyRow("AAPL", "EUR", daysAgo(6), "93.00"),
                        historyRow("AAPL", "EUR", daysAgo(7), "92.00")));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        // 10 × 100 × 1.10 = 1100
        assertThat(result.totalValue()).isEqualByComparingTo("1100.0000");
        assertThat(result.holdings().getFirst().currentValueBase()).isEqualByComparingTo("1100.0000");
    }

    @Test
    void emptyHoldings_returnsSentinelAndZeroTotals() {
        stubQuery(List.of());

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.totalValue()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(result.totalCostBasis()).isEqualByComparingTo(BigDecimal.ZERO);
        // Task 5.1: null P&L for empty portfolio (no basis available)
        assertThat(result.totalUnrealizedPnL()).isNull();
        assertThat(result.totalUnrealizedPnLPercent()).isNull();
        assertThat(result.holdings()).isEmpty();
        assertThat(result.performanceSeries()).isEmpty();
        assertThat(result.bestPerformer().ticker()).isEqualTo("N/A");
        assertThat(result.worstPerformer().ticker()).isEqualTo("N/A");
    }

    @Test
    void userNotFound_throwsUserNotFoundException() {
        when(portfolioRepository.existsByUserId(USER_ID)).thenReturn(false);
        when(userRepository.existsById(UUID.fromString(USER_ID))).thenReturn(false);

        assertThatThrownBy(() -> service.getAnalytics(USER_ID))
                .isInstanceOf(UserNotFoundException.class);
    }

    // ── Task 5.1: Unrealised P&L tests ──────────────────────────────────────

    // ── Issue #1 & #2: Missing current price (no market_prices row) ─────────

    @Test
    void missingPrice_currentPriceNull_currentValueBaseNullNotZero() {
        // No market_prices row → currentPrice is null in the SQL result.
        // currentValueBase must be null (not 0) to avoid a false $0.00 position value.
        stubQuery(List.of(holdingRow("AAPL", "10", null, "USD", null, null, null, null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        HoldingAnalyticsDto h = result.holdings().getFirst();
        assertThat(h.currentPrice()).isNull();
        assertThat(h.currentValueBase()).isNull();
    }

    @Test
    void missingPrice_pnlIsNull_neverFalse100PctLoss() {
        // A holding with basis but no price must not produce a false −100% loss.
        // Per-holding: P&L must be null (no current value to subtract basis from).
        // Aggregate: totalUnrealizedPnL must also be null (not −1800) and totalCostBasis
        // must be 0 (the missing-price holding must not contribute basis without value).
        stubQuery(List.of(holdingRow("AAPL", "10", null, "USD", null, null, null, "180.00", "USD")));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        HoldingAnalyticsDto h = result.holdings().getFirst();
        assertThat(h.unrealizedPnL()).isNull();
        assertThat(h.unrealizedPnLPercent()).isNull();

        // Problem A regression: totalCostBasis must not include the basis of a missing-price
        // holding (that would make totalPnL = 0 - 1800 = -1800, a phantom 100% loss).
        assertThat(result.totalCostBasis()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(result.totalUnrealizedPnL()).isNull();
    }

    @Test
    void missingPrice_changeIsNull_neverFalse100PctChange() {
        // A holding with history but no current price must not produce a false −100% change.
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        stubQuery(List.of(holdingRow("AAPL", "10", null, "USD", "190.00", refAt, "WITHIN_24H_WINDOW", null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        HoldingAnalyticsDto h = result.holdings().getFirst();
        assertThat(h.change24hPercent()).isNull();
        assertThat(h.change24hAbsolute()).isNull();
    }

    @Test
    void missingPrice_excludedFromTotalValue() {
        // Holdings with null price must not contribute $0 to the total.
        // AAPL has a price, BTC does not → totalValue = AAPL only.
        stubQuery(List.of(
                holdingRow("AAPL", "10", "200.00", "USD", null, null, null, null, null),
                holdingRow("BTC-USD", "0.5", null, "USD", null, null, null, null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.totalValue()).isEqualByComparingTo("2000.0000");
    }

    @Test
    void missingPrice_mixedPortfolio_aggregatePnlExcludesMissingPriceHolding() {
        // AAPL: priced at 200, basis 180 → P&L = (200-180)×10 = +200
        // BTC:  no price, basis 50000   → must NOT contribute to aggregate (Problem A fix)
        // Expected: totalValue=2000, totalCostBasis=1800, totalPnL=+200, not -48000
        stubQuery(List.of(
                holdingRow("AAPL",    "10",  "200.00", "USD", null, null, null, "180.00", "USD"),
                holdingRow("BTC-USD", "1",   null,     "USD", null, null, null, "50000.00", "USD")));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.totalValue()).isEqualByComparingTo("2000.0000");
        assertThat(result.totalCostBasis()).isEqualByComparingTo("1800.0000");
        assertThat(result.totalUnrealizedPnL()).isNotNull();
        assertThat(result.totalUnrealizedPnL()).isEqualByComparingTo("200.0000");
    }

    @Test
    void task51_realPnL_noBasis_returnsNullPnL_neverZero() {        // No avg_cost_basis provided → unrealizedPnL must be null, not 0
        stubQuery(List.of(holdingRow("AAPL", "10", "200.00", "USD", null, null, null, null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        HoldingAnalyticsDto h = result.holdings().getFirst();
        assertThat(h.unrealizedPnL()).isNull();
        assertThat(h.unrealizedPnLPercent()).isNull();
        // Top-level aggregate also null
        assertThat(result.totalUnrealizedPnL()).isNull();
        assertThat(result.totalUnrealizedPnLPercent()).isNull();
    }

    @Test
    void task51_realPnL_withBasis_sameCurrency() {
        // AAPL cost basis = 180 USD, current price = 200 USD
        // Qty = 10, P&L = (200 - 180) × 10 = +200
        stubQuery(List.of(holdingRow("AAPL", "10", "200.00", "USD", null, null, null, "180.00", "USD")));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        HoldingAnalyticsDto h = result.holdings().getFirst();
        assertThat(h.unrealizedPnL()).isNotNull();
        assertThat(h.unrealizedPnL()).isEqualByComparingTo("200.0000");
        assertThat(h.unrealizedPnLPercent()).isNotNull();
        // (200 - 180) / 180 × 100 ≈ 11.1111%
        assertThat(h.unrealizedPnLPercent()).isEqualByComparingTo("11.1111");

        // Aggregate P&L is non-null when at least one holding has basis
        assertThat(result.totalUnrealizedPnL()).isNotNull();
        assertThat(result.totalUnrealizedPnL()).isEqualByComparingTo("200.0000");
    }

    @Test
    void task51_realPnL_negativePnL_basisAboveCurrentPrice() {
        // Cost basis = 220 USD > current price 200 USD → negative P&L
        stubQuery(List.of(holdingRow("AAPL", "5", "200.00", "USD", null, null, null, "220.00", "USD")));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        HoldingAnalyticsDto h = result.holdings().getFirst();
        assertThat(h.unrealizedPnL()).isNotNull();
        assertThat(h.unrealizedPnL()).isEqualByComparingTo("-100.0000");
        assertThat(h.unrealizedPnLPercent()).isNotNull();
        assertThat(h.unrealizedPnLPercent()).isNegative();
    }

    @Test
    void task51_realPnL_crossCurrencyBasis_fxApplied() {
        // INFY.NS: quote currency INR, cost basis also INR = 1400
        // Current price = 1500 INR, qty = 5
        // FX rate INR→USD = 0.012
        // currentValueBase = 5 × 1500 × 0.012 = 90
        // costBasisBase    = 5 × 1400 × 0.012 = 84
        // P&L = 90 - 84 = +6
        when(fxRateProvider.getRate("INR", "USD")).thenReturn(new BigDecimal("0.012"));

        stubQuery(List.of(holdingRow("INFY.NS", "5", "1500.00", "INR", null, null, null, "1400.00", "INR")));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        HoldingAnalyticsDto h = result.holdings().getFirst();
        assertThat(h.unrealizedPnL()).isNotNull();
        assertThat(h.unrealizedPnL()).isEqualByComparingTo("6.0000");
    }

    @Test
    void task51_realPnL_genuinelyCrossCurrency_differentQuoteAndBasis() {
        // A US stock bought when priced in EUR (e.g. dual-listed or historical basis in EUR).
        // quote = USD (current price), cost basis = EUR.
        // current price = 200 USD, qty = 10
        // FX USD→USD = 1.0 (same currency)
        // FX EUR→USD = 1.10
        // currentValueBase = 10 × 200 × 1.0 = 2000
        // costBasisBase    = 10 × 165.00 × 1.10 = 1815
        // P&L = 2000 - 1815 = +185
        when(fxRateProvider.getRate("EUR", "USD")).thenReturn(new BigDecimal("1.10"));

        stubQuery(List.of(holdingRow("AAPL", "10", "200.00", "USD", null, null, null, "165.00", "EUR")));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        HoldingAnalyticsDto h = result.holdings().getFirst();
        assertThat(h.unrealizedPnL()).isNotNull();
        assertThat(h.unrealizedPnL()).isEqualByComparingTo("185.0000");
        assertThat(h.costBasisCurrency()).isEqualTo("EUR");
    }

    @Test
    void task51_aggregate_excludesHoldingWhenCostBasisFxUnavailable() {
        // AAPL (USD quote, USD basis) — included; P&L = (200-180)×10 = +200
        // INFY.NS (INR quote, INR basis) — quote FX available, but cost-basis FX unavailable
        // → the INFY.NS holding must be excluded from BOTH totalValue and totalCostBasis
        //   to avoid reporting its full value as profit.
        when(fxRateProvider.getRate("INR", "USD"))
                .thenThrow(new FxRateUnavailableException("INR", "USD", null));

        stubQuery(List.of(
                holdingRow("AAPL",    "10", "200.00", "USD", null, null, null, "180.00", "USD"),
                holdingRow("INFY.NS", "5",  "1500.00", "INR", null, null, null, "1400.00", "INR")));
        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        // AAPL P&L: (200-180)×10 = 200
        assertThat(result.totalUnrealizedPnL()).isNotNull();
        assertThat(result.totalUnrealizedPnL()).isEqualByComparingTo("200.0000");
        // INFY excluded → totalValue only from AAPL = 2000
        assertThat(result.totalValue()).isEqualByComparingTo("2000.0000");
        assertThat(result.partialValuation()).isTrue();
    }

    @Test
    void task51_aggregate_costBasisFxUnavailableOnlySingleHolding_pnlNullNotZero() {
        // Edge case: single holding whose quote FX resolves but whose cost-basis currency FX
        // is unavailable → goes into unavailableCostBasisTickers → excluded from both
        // totalValue and totalCostBasis. anyHasBasis must also exclude it, so the aggregate
        // reports null (unavailable) not $0.00 / 0% (phantom break-even).
        when(fxRateProvider.getRate("EUR", "USD"))
                .thenThrow(new FxRateUnavailableException("EUR", "USD", null));

        // quote = USD (resolves to 1.0), cost basis = EUR (FX unavailable)
        stubQuery(List.of(
                holdingRow("AAPL", "10", "200.00", "USD", null, null, null, "165.00", "EUR")));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.totalUnrealizedPnL()).isNull();
        assertThat(result.totalCostBasis()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void task51_pnlIdentity_totalPnLEqualsTotalValueMinusTotalCostBasis() {
        // When basis is present, totalPnL = totalValue - totalCostBasis
        stubQuery(List.of(
                holdingRow("AAPL", "10", "200.00", "USD", null, null, null, "180.00", "USD"),
                historyRow("AAPL", "USD", daysAgo(1), "195.00"),
                historyRow("AAPL", "USD", daysAgo(2), "193.00"),
                historyRow("AAPL", "USD", daysAgo(3), "191.00"),
                historyRow("AAPL", "USD", daysAgo(4), "189.00"),
                historyRow("AAPL", "USD", daysAgo(5), "187.00"),
                historyRow("AAPL", "USD", daysAgo(6), "185.00"),
                historyRow("AAPL", "USD", daysAgo(7), "183.00")));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.totalUnrealizedPnL()).isNotNull();
        assertThat(result.totalUnrealizedPnL())
                .isEqualByComparingTo(result.totalValue().subtract(result.totalCostBasis()));
    }

    @Test
    void task51_mixedHoldings_oneWithBasisOneWithout_aggregateNonNull() {
        // One holding has basis, one does not; aggregate should still be non-null (from the holding that has it)
        stubQuery(List.of(
                holdingRow("AAPL", "10", "200.00", "USD", null, null, null, "180.00", "USD"),
                holdingRow("TSLA", "5", "300.00", "USD", null, null, null, null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        // AAPL has basis, TSLA does not
        HoldingAnalyticsDto aapl = result.holdings().stream()
                .filter(h -> "AAPL".equals(h.ticker())).findFirst().orElseThrow();
        HoldingAnalyticsDto tsla = result.holdings().stream()
                .filter(h -> "TSLA".equals(h.ticker())).findFirst().orElseThrow();
        assertThat(aapl.unrealizedPnL()).isNotNull();
        assertThat(tsla.unrealizedPnL()).isNull();

        // Aggregate non-null because at least one holding has basis
        assertThat(result.totalUnrealizedPnL()).isNotNull();
    }

    // ── Task 5.2: Tolerance-window change tests ──────────────────────────────

    @Test
    void task52_noReferenceInWindow_changeIsNull() {
        // price24hAgo = null means no row fell in the 18–36h window
        stubQuery(List.of(holdingRow("AAPL", "5", "150.00", "USD", null, null, null, null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        HoldingAnalyticsDto h = result.holdings().getFirst();
        assertThat(h.change24hPercent()).isNull();
        assertThat(h.change24hAbsolute()).isNull();
        assertThat(h.changeBasis()).isNull();
        assertThat(h.change24hReferenceAt()).isNull();
    }

    @Test
    void task52_referenceInWindow_changeNonNullAndLabeledCorrectly() {
        // Reference at 24h ago is in the 18–36h window → label WITHIN_24H_WINDOW
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        stubQuery(List.of(holdingRow("AAPL", "10", "200.00", "USD", "190.00", refAt, "WITHIN_24H_WINDOW", null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        HoldingAnalyticsDto h = result.holdings().getFirst();
        assertThat(h.change24hPercent()).isNotNull();
        assertThat(h.change24hAbsolute()).isNotNull();
        assertThat(h.changeBasis()).isEqualTo("WITHIN_24H_WINDOW");
        assertThat(h.change24hReferenceAt()).isNotNull();
    }

    @Test
    void task52_referenceSinceSnapshot_labeledCorrectly() {
        // Reference is older than 36h (snapshot fallback) → SINCE_PREVIOUS_SNAPSHOT
        Instant refAt = Instant.now().minus(48, ChronoUnit.HOURS);
        stubQuery(List.of(holdingRow("AAPL", "10", "200.00", "USD", "185.00", refAt, "SINCE_PREVIOUS_SNAPSHOT", null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        HoldingAnalyticsDto h = result.holdings().getFirst();
        assertThat(h.changeBasis()).isEqualTo("SINCE_PREVIOUS_SNAPSHOT");
        assertThat(h.change24hPercent()).isNotNull();
        assertThat(h.change24hReferenceAt()).isNotNull();
    }

    @Test
    void task52_changeFormula_correctValues() {
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        // current = 200, ref = 100 → +100%
        stubQuery(List.of(holdingRow("AAPL", "1", "200.00", "USD", "100.00", refAt, "WITHIN_24H_WINDOW", null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        HoldingAnalyticsDto h = result.holdings().getFirst();
        assertThat(h.change24hPercent()).isEqualByComparingTo("100.0000");
        assertThat(h.change24hAbsolute()).isEqualByComparingTo("100.0000");
    }

    @Test
    void task52_changeBasisLabel_withinWindow() {
        // 24h ago is within 18–36h window
        assertThat(service.computeChangeBasis(Instant.now().minus(24, ChronoUnit.HOURS)))
                .isEqualTo("WITHIN_24H_WINDOW");
        assertThat(service.computeChangeBasis(Instant.now().minus(18, ChronoUnit.HOURS)))
                .isEqualTo("WITHIN_24H_WINDOW");
        assertThat(service.computeChangeBasis(Instant.now().minus(36, ChronoUnit.HOURS)))
                .isEqualTo("WITHIN_24H_WINDOW");
    }

    @Test
    void task52_changeBasisLabel_nullWhenNoReference() {
        assertThat(service.computeChangeBasis(null)).isNull();
    }

    @Test
    void task52_change24hPercent_nullWhenNoReference() {
        assertThat(service.computeChange24hPercent(new BigDecimal("200"), null)).isNull();
    }

    // ── D11 (finding F13): position-level 24h value in base currency ────────
    // Expected values are worked by hand in each comment; none is derived from the code under test.

    @Test
    void d11_positionValue_isQuantityTimesPerUnitChange() {
        // 12 × (1126.48 − 1000.00) = 12 × 126.48 = 1517.76; the per-unit field keeps its meaning.
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        stubQuery(List.of(holdingRow("AAPL", "12", "1126.48", "USD", "1000.00", refAt, "WITHIN_24H_WINDOW", null, null)));

        HoldingAnalyticsDto h = service.getAnalytics(USER_ID).holdings().getFirst();

        assertThat(h.change24hAbsolute()).isEqualByComparingTo("126.4800");
        assertThat(h.change24hValueBase()).isEqualByComparingTo("1517.7600");
    }

    @Test
    void d11_positionValue_isConvertedToBaseCurrency() {
        // 5 × (1242.30 − 1200.00) INR × 0.012 USD/INR = 5 × 42.30 × 0.012 = 2.538 USD.
        when(fxRateProvider.getRate("INR", "USD")).thenReturn(new BigDecimal("0.012"));
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        stubQuery(List.of(holdingRow("RELIANCE.NS", "5", "1242.30", "INR", "1200.00", refAt, "WITHIN_24H_WINDOW", null, null)));

        HoldingAnalyticsDto h = service.getAnalytics(USER_ID).holdings().getFirst();

        assertThat(h.change24hAbsolute()).isEqualByComparingTo("42.3000");
        assertThat(h.change24hValueBase()).isEqualByComparingTo("2.5380");
    }

    @Test
    void d11_positionValue_isRoundedOnceFromUnroundedPrices() {
        // 3 × (1.23456 − 1.23450) = 3 × 0.00006 = 0.00018 → 0.0002 (HALF_UP, scale 4).
        // Multiplying the rounded per-unit change (0.0001) would give 0.0003 instead.
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        stubQuery(List.of(holdingRow("DOGE-USD", "3", "1.23456", "USD", "1.23450", refAt, "WITHIN_24H_WINDOW", null, null)));

        HoldingAnalyticsDto h = service.getAnalytics(USER_ID).holdings().getFirst();

        assertThat(h.change24hAbsolute()).isEqualByComparingTo("0.0001");
        assertThat(h.change24hValueBase()).isEqualByComparingTo("0.0002");
    }

    @Test
    void d11_positionValue_nullWithoutReference_withoutPrice_orWithoutFx() {
        when(fxRateProvider.getRate("INR", "USD"))
                .thenThrow(new FxRateUnavailableException("INR", "USD", null));
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        stubQuery(List.of(
                holdingRow("AAPL", "10", "200.00", "USD", null, null, null, null, null),
                holdingRow("SOL-USD", "40", null, "USD", "150.00", refAt, "WITHIN_24H_WINDOW", null, null),
                holdingRow("INFY.NS", "5", "1500.00", "INR", "1450.00", refAt, "WITHIN_24H_WINDOW", null, null)));

        Map<String, HoldingAnalyticsDto> byTicker = byTicker(service.getAnalytics(USER_ID));

        assertThat(byTicker.get("AAPL").change24hValueBase()).isNull();
        assertThat(byTicker.get("SOL-USD").change24hValueBase()).isNull();
        // The per-unit change is known in INR, but its base-currency value is not.
        assertThat(byTicker.get("INFY.NS").change24hAbsolute()).isEqualByComparingTo("50.0000");
        assertThat(byTicker.get("INFY.NS").change24hValueBase()).isNull();
    }

    @Test
    void d11_totals_mixedPortfolio_subsetTotalIsMarkedPartial() {
        // AAPL    12 @ 1126.48, ref 1000.00 → value 13517.76, change +1517.76
        // BTC-USD 0.5 @ 60000, ref 62000    → value 30000.00, change −1000.00
        // ETH-USD 2 @ 3000, no reference     → value  6000.00, change unknown: in totalValue only
        // SOL-USD 40, no price               → excluded from everything
        // total change = 1517.76 − 1000.00 = 517.76
        // prior value of the covered holdings = (13517.76 − 1517.76) + (30000 + 1000) = 43000
        // percent = 517.76 / 43000 × 100 = 1.204093… → 1.2041
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        stubQuery(List.of(
                holdingRow("AAPL", "12", "1126.48", "USD", "1000.00", refAt, "WITHIN_24H_WINDOW", null, null),
                holdingRow("BTC-USD", "0.5", "60000.00", "USD", "62000.00", refAt, "WITHIN_24H_WINDOW", null, null),
                holdingRow("ETH-USD", "2", "3000.00", "USD", null, null, null, null, null),
                holdingRow("SOL-USD", "40", null, null, null, null, null, null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.totalValue()).isEqualByComparingTo("49517.7600");
        assertThat(result.totalChange24hBase()).isEqualByComparingTo("517.7600");
        assertThat(result.totalChange24hPercent()).isEqualByComparingTo("1.2041");
        // Coverage: AAPL and BTC-USD contribute (2); AAPL, BTC-USD and ETH-USD are counted in
        // totalValue (3); the portfolio holds 4. The subset total must say so.
        assertCoverage(result, 2, 3, 4, true);
    }

    @Test
    void d11_totals_excludeHoldingWithoutFx() {
        // AAPL 10 @ 200, ref 190 → change 100, value 2000. INFY.NS has no INR rate → excluded.
        // percent = 100 / (2000 − 100) × 100 = 5.263157… → 5.2632
        when(fxRateProvider.getRate("INR", "USD"))
                .thenThrow(new FxRateUnavailableException("INR", "USD", null));
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        stubQuery(List.of(
                holdingRow("AAPL", "10", "200.00", "USD", "190.00", refAt, "WITHIN_24H_WINDOW", null, null),
                holdingRow("INFY.NS", "5", "1500.00", "INR", "1450.00", refAt, "WITHIN_24H_WINDOW", null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.totalChange24hBase()).isEqualByComparingTo("100.0000");
        assertThat(result.totalChange24hPercent()).isEqualByComparingTo("5.2632");
        // Missing FX: only AAPL contributes and is counted; the portfolio holds 2.
        assertCoverage(result, 1, 1, 2, true);
    }

    @Test
    void d11_coverage_missingPriceIsPartial_evenThoughTheCountedHoldingsAllContribute() {
        // SOL-USD has no price, so it is not counted in totalValue. Counting only the counted
        // holdings would call this complete (1 of 1); against every holding it is 1 of 2.
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        stubQuery(List.of(
                holdingRow("AAPL", "10", "200.00", "USD", "190.00", refAt, "WITHIN_24H_WINDOW", null, null),
                holdingRow("SOL-USD", "40", null, null, null, null, null, null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.totalChange24hBase()).isEqualByComparingTo("100.0000");
        assertCoverage(result, 1, 1, 2, true);
    }

    @Test
    void d11_coverage_missingHistoryIsPartial() {
        // ETH-USD is priced and counted, but has no reference: 1 contributing of 2 counted, 2 held.
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        stubQuery(List.of(
                holdingRow("AAPL", "10", "200.00", "USD", "190.00", refAt, "WITHIN_24H_WINDOW", null, null),
                holdingRow("ETH-USD", "2", "3000.00", "USD", null, null, null, null, null)));

        assertCoverage(service.getAnalytics(USER_ID), 1, 2, 2, true);
    }

    @Test
    void d11_coverage_completeWhenEveryHoldingContributes() {
        // AAPL 10 × (200 − 190) = 100 and BTC-USD 0.5 × (60000 − 62000) = −1000 → −900; 2 of 2 of 2.
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        stubQuery(List.of(
                holdingRow("AAPL", "10", "200.00", "USD", "190.00", refAt, "WITHIN_24H_WINDOW", null, null),
                holdingRow("BTC-USD", "0.5", "60000.00", "USD", "62000.00", refAt, "WITHIN_24H_WINDOW", null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.totalChange24hBase()).isEqualByComparingTo("-900.0000");
        assertCoverage(result, 2, 2, 2, false);
    }

    @Test
    void d11_totals_excludeHoldingThatTotalValueExcludesForCostBasisFx() {
        // SAP is quoted in USD, so its own 24h value is known: 4 × (150 − 140) = 40.
        // Its EUR cost basis has no rate, so totalValue excludes it; the 24h totals must too.
        // Totals therefore come from AAPL alone: change 100, percent 5.2632 (as above).
        when(fxRateProvider.getRate("EUR", "USD"))
                .thenThrow(new FxRateUnavailableException("EUR", "USD", null));
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        stubQuery(List.of(
                holdingRow("AAPL", "10", "200.00", "USD", "190.00", refAt, "WITHIN_24H_WINDOW", null, null),
                holdingRow("SAP", "4", "150.00", "USD", "140.00", refAt, "WITHIN_24H_WINDOW", "120.00", "EUR")));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(byTicker(result).get("SAP").change24hValueBase()).isEqualByComparingTo("40.0000");
        assertThat(result.totalValue()).isEqualByComparingTo("2000.0000");
        assertThat(result.totalChange24hBase()).isEqualByComparingTo("100.0000");
        assertThat(result.totalChange24hPercent()).isEqualByComparingTo("5.2632");
        // SAP has its own 24h value but is not counted, so it does not contribute: 1 of 1 of 2.
        assertCoverage(result, 1, 1, 2, true);
    }

    @Test
    void d11_totals_nullWhenNoCountedHoldingHasAChange() {
        stubQuery(List.of(
                holdingRow("AAPL", "10", "200.00", "USD", null, null, null, null, null),
                holdingRow("SOL-USD", "40", null, null, null, null, null, null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.totalChange24hBase()).isNull();
        assertThat(result.totalChange24hPercent()).isNull();
        // AAPL is counted without a reference; SOL-USD has no price: 0 of 1 of 2.
        assertCoverage(result, 0, 1, 2, true);
    }

    @Test
    void d11_totals_nullForAnEmptyPortfolio() {
        stubQuery(List.of());

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.totalChange24hBase()).isNull();
        assertThat(result.totalChange24hPercent()).isNull();
        // Nothing held, so nothing is missing.
        assertCoverage(result, 0, 0, 0, false);
    }

    @Test
    void d11_percent_nullWhenThePriorValueIsZero() {
        // 1 × (10 − 0) = 10 change on a prior value of 10 − 10 = 0: the amount exists, the percent does not.
        Instant refAt = Instant.now().minus(24, ChronoUnit.HOURS);
        stubQuery(List.of(holdingRow("NEW", "1", "10.00", "USD", "0.00", refAt, "WITHIN_24H_WINDOW", null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.totalChange24hBase()).isEqualByComparingTo("10.0000");
        assertThat(result.totalChange24hPercent()).isNull();
    }

    @Test
    void task52_change24hPercent_zeroWhenRefIsZero() {
        assertThat(service.computeChange24hPercent(new BigDecimal("200"), BigDecimal.ZERO))
                .isEqualByComparingTo(BigDecimal.ZERO);
    }

    // ── Task 5.2: parameterised change formula ───────────────────────────────

    @ParameterizedTest
    @MethodSource("change24hCases")
    void task52_change24hFormula(String current, String ago, String expectedPct) {
        BigDecimal result = service.computeChange24hPercent(
                new BigDecimal(current), ago == null ? null : new BigDecimal(ago));
        if (expectedPct == null) {
            assertThat(result).isNull();
        } else {
            assertThat(result).isEqualByComparingTo(new BigDecimal(expectedPct));
        }
    }

    static Stream<Arguments> change24hCases() {
        return Stream.of(
                // Equal prices → 0%
                Arguments.of("200", "200", "0"),
                // Doubled → 100%
                Arguments.of("200", "100", "100.0000"),
                // Halved → −50%
                Arguments.of("50", "100", "-50.0000"),
                // price24hAgo = 0 → 0 (no division)
                Arguments.of("200", "0", "0"),
                // price24hAgo = null → null (Task 5.2: not 0)
                Arguments.of("200", null, null)
        );
    }

    // ── Task 5.3: Performance series coverage tests ──────────────────────────

    @Test
    void task53_syntheticSeries_coveredMarkedPartialAndSynthetic() {
        // Fewer than 7 history dates → synthetic, partial=true, synthetic=true
        stubQuery(List.of(
                holdingRow("AAPL", "10", "200.00", "USD", null, null, null, null, null),
                historyRow("AAPL", "USD", daysAgo(1), "195.00"),
                historyRow("AAPL", "USD", daysAgo(2), "193.00")
        ));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.performanceSeries()).hasSize(7);
        assertThat(result.performanceSeries().getLast().value())
                .isEqualByComparingTo(result.totalValue());

        PerformanceCoverageDto cov = result.performanceCoverage();
        assertThat(cov.partial()).isTrue();
        assertThat(cov.synthetic()).isTrue();
        assertThat(cov.totalHoldings()).isEqualTo(1);
    }

    @Test
    void task53_realSeries_allHoldingsCovered_notPartial() {
        // 7 distinct dates AND all holdings have history → partial=false, synthetic=false
        List<AnalyticsQueryRow> rows = new ArrayList<>();
        rows.add(holdingRow("AAPL", "10", "200", "USD", null, null, null, null, null));
        for (int i = 6; i >= 0; i--) {
            rows.add(historyRow("AAPL", "USD", daysAgo(i), "19" + i + ".00"));
        }
        stubQuery(rows);

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        PerformanceCoverageDto cov = result.performanceCoverage();
        assertThat(cov.partial()).isFalse();
        assertThat(cov.synthetic()).isFalse();
        assertThat(cov.holdingsWithHistory()).isEqualTo(1);
        assertThat(cov.totalHoldings()).isEqualTo(1);
    }

    @Test
    void task53_realSeries_someHoldingsMissingHistory_markedPartial() {
        // AAPL has history, TSLA does not → partial=true, synthetic=false (>= 7 dates from AAPL)
        List<AnalyticsQueryRow> rows = new ArrayList<>();
        rows.add(holdingRow("AAPL", "10", "200", "USD", null, null, null, null, null));
        rows.add(holdingRow("TSLA", "5", "300", "USD", null, null, null, null, null));
        for (int i = 6; i >= 0; i--) {
            rows.add(historyRow("AAPL", "USD", daysAgo(i), "19" + i + ".00"));
        }
        stubQuery(rows);

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        PerformanceCoverageDto cov = result.performanceCoverage();
        assertThat(cov.partial()).isTrue();
        assertThat(cov.synthetic()).isFalse();
        assertThat(cov.holdingsWithHistory()).isEqualTo(1);
        assertThat(cov.totalHoldings()).isEqualTo(2);
    }

    // ── Task 5.4: Asset class mapping tests ─────────────────────────────────

    @Test
    void task54_displayAssetClass_usEquity_mapsToStock() {
        stubSeedTicker("AAPL", "US_EQUITY", "USD");
        stubQuery(List.of(holdingRow("AAPL", "1", "200", "USD", null, null, null, null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.holdings().getFirst().displayAssetClass()).isEqualTo("STOCK");
    }

    @Test
    void task54_displayAssetClass_nse_mapsToStock() {
        stubSeedTicker("RELIANCE.NS", "NSE", "INR");
        when(fxRateProvider.getRate("INR", "USD")).thenReturn(new BigDecimal("0.012"));
        stubQuery(List.of(holdingRow("RELIANCE.NS", "1", "2800", "INR", null, null, null, null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.holdings().getFirst().displayAssetClass()).isEqualTo("STOCK");
    }

    @Test
    void task54_displayAssetClass_crypto_mapsToCrypto() {
        stubSeedTicker("BTC-USD", "CRYPTO", "USD");
        stubQuery(List.of(holdingRow("BTC-USD", "0.5", "67000", "USD", null, null, null, null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.holdings().getFirst().displayAssetClass()).isEqualTo("CRYPTO");
    }

    @Test
    void task54_displayAssetClass_forex_mapsToCash() {
        stubSeedTicker("EURUSD=X", "FOREX", "USD");
        stubQuery(List.of(holdingRow("EURUSD=X", "1000", "1.08", "USD", null, null, null, null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.holdings().getFirst().displayAssetClass()).isEqualTo("CASH");
    }

    @Test
    void task54_displayAssetClass_unknownTicker_mapsToOther() {
        // Unknown ticker (registry returns empty) → OTHER
        when(seedTickerRegistry.find("UNKNOWN")).thenReturn(Optional.empty());
        stubQuery(List.of(holdingRow("UNKNOWN", "1", "50", "USD", null, null, null, null, null)));

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        assertThat(result.holdings().getFirst().displayAssetClass()).isEqualTo("OTHER");
    }

    @ParameterizedTest
    @MethodSource("assetClassMappingCases")
    void task54_displayAssetClassMapper_allValues(String rawClass, String expectedDisplay) {
        assertThat(DisplayAssetClassMapper.map(rawClass)).isEqualTo(expectedDisplay);
    }

    static Stream<Arguments> assetClassMappingCases() {
        return Stream.of(
                Arguments.of("US_EQUITY", "STOCK"),
                Arguments.of("NSE",       "STOCK"),
                Arguments.of("CRYPTO",    "CRYPTO"),
                Arguments.of("FOREX",     "CASH"),
                Arguments.of("BOND",      "BOND"),
                Arguments.of("COMMODITY", "COMMODITY"),
                Arguments.of("UNKNOWN",   "OTHER"),
                Arguments.of(null,        "OTHER")
        );
    }

    // ── Property 1: Performer ordering invariant ─────────────────────────────

    @ParameterizedTest
    @MethodSource("holdingListsForPerformerOrdering")
    void property1_bestPerformerChangeGteWorstPerformerChange(List<AnalyticsQueryRow> rows) {
        stubQuery(rows);

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        // Only compare performers when both have non-null change
        if (result.bestPerformer().change24hPercent() != null
                && result.worstPerformer().change24hPercent() != null) {
            assertThat(result.bestPerformer().change24hPercent())
                    .isGreaterThanOrEqualTo(result.worstPerformer().change24hPercent());
        }
    }

    static Stream<Arguments> holdingListsForPerformerOrdering() {
        Instant ref24h = Instant.now().minus(24, ChronoUnit.HOURS);
        return Stream.of(
                // Single holding with change
                Arguments.of(List.of(holdingRow("AAPL", "10", "200", "USD", "190", ref24h, "WITHIN_24H_WINDOW", null, null))),
                // Two holdings with equal change
                Arguments.of(List.of(
                        holdingRow("AAPL", "10", "200", "USD", "190", ref24h, "WITHIN_24H_WINDOW", null, null),
                        holdingRow("TSLA", "5", "300", "USD", "285", ref24h, "WITHIN_24H_WINDOW", null, null))),
                // Two holdings with different change
                Arguments.of(List.of(
                        holdingRow("AAPL", "10", "200", "USD", "180", ref24h, "WITHIN_24H_WINDOW", null, null),
                        holdingRow("TSLA", "5", "300", "USD", "310", ref24h, "WITHIN_24H_WINDOW", null, null))),
                // Mixed change / no-reference
                Arguments.of(List.of(
                        holdingRow("AAPL", "10", "200", "USD", "180", ref24h, "WITHIN_24H_WINDOW", null, null),
                        holdingRow("TSLA", "5", "300", "USD", null, null, null, null, null)))
        );
    }

    // ── Property 2: Value decomposition ─────────────────────────────────────

    @ParameterizedTest
    @MethodSource("holdingValueDecompositionCases")
    void property2_totalValueEqualsSumOfHoldingValues(List<AnalyticsQueryRow> rows) {
        stubQuery(rows);

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        BigDecimal sumOfHoldings = result.holdings().stream()
                .map(HoldingAnalyticsDto::currentValueBase)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        assertThat(result.totalValue()).isEqualByComparingTo(sumOfHoldings);
    }

    static Stream<Arguments> holdingValueDecompositionCases() {
        return Stream.of(
                Arguments.of(List.of(holdingRow("AAPL", "10", "200", "USD", null, null, null, null, null))),
                Arguments.of(List.of(
                        holdingRow("AAPL", "10", "200", "USD", null, null, null, null, null),
                        holdingRow("TSLA", "5", "300", "USD", null, null, null, null, null))),
                Arguments.of(List.of(
                        holdingRow("AAPL", "10", "200", "USD", null, null, null, null, null),
                        holdingRow("TSLA", "5", "300", "USD", null, null, null, null, null),
                        holdingRow("BTC", "0.5", "70000", "USD", null, null, null, null, null)))
        );
    }

    // ── Property 3: Performance series ordering ──────────────────────────────

    @ParameterizedTest
    @MethodSource("seriesOrderingCases")
    void property3_performanceSeriesIsAscendingByDate(List<AnalyticsQueryRow> rows) {
        stubQuery(rows);

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);

        List<PerformancePointDto> series = result.performanceSeries();
        for (int i = 1; i < series.size(); i++) {
            assertThat(series.get(i).date()).isGreaterThan(series.get(i - 1).date());
        }
    }

    static Stream<Arguments> seriesOrderingCases() {
        // 7 history rows → real series path
        List<AnalyticsQueryRow> sevenDays = new ArrayList<>();
        sevenDays.add(holdingRow("AAPL", "10", "200", "USD", null, null, null, null, null));
        for (int i = 6; i >= 0; i--) {
            sevenDays.add(historyRow("AAPL", "USD", daysAgo(i), "19" + i + ".00"));
        }

        // 2 history rows → synthetic path
        List<AnalyticsQueryRow> twoDays = List.of(
                holdingRow("AAPL", "10", "200", "USD", null, null, null, null, null),
                historyRow("AAPL", "USD", daysAgo(1), "195.00"),
                historyRow("AAPL", "USD", daysAgo(2), "193.00"));

        return Stream.of(Arguments.of(sevenDays), Arguments.of(twoDays));
    }

    // ── Property 4: Series change consistency ────────────────────────────────

    @ParameterizedTest
    @MethodSource("seriesChangeCases")
    void property4_seriesChangeConsistency(List<AnalyticsQueryRow> rows) {
        stubQuery(rows);

        PortfolioAnalyticsDto result = service.getAnalytics(USER_ID);
        List<PerformancePointDto> series = result.performanceSeries();

        assertThat(series.getFirst().change()).isEqualByComparingTo(BigDecimal.ZERO);
        for (int i = 1; i < series.size(); i++) {
            BigDecimal expectedChange = series.get(i).value().subtract(series.get(i - 1).value());
            assertThat(series.get(i).change()).isEqualByComparingTo(expectedChange);
        }
    }

    static Stream<Arguments> seriesChangeCases() {
        List<AnalyticsQueryRow> rows = new ArrayList<>();
        rows.add(holdingRow("AAPL", "10", "200", "USD", null, null, null, null, null));
        for (int i = 6; i >= 0; i--) {
            rows.add(historyRow("AAPL", "USD", daysAgo(i), String.valueOf(190 + i)));
        }
        return Stream.of(Arguments.of(rows));
    }

    // ── Property 5: Synthetic series anchor and length ───────────────────────

    @ParameterizedTest
    @MethodSource("syntheticSeriesCases")
    void property5_syntheticSeriesAnchorAndLength(String anchorStr, int days) {
        BigDecimal anchor = new BigDecimal(anchorStr);
        List<PerformancePointDto> series = service.generateSyntheticSeries(anchor, days);

        assertThat(series).hasSize(days);
        assertThat(series.getLast().value()).isEqualByComparingTo(anchor);
        assertThat(series.getFirst().change()).isEqualByComparingTo(BigDecimal.ZERO);

        for (int i = 1; i < series.size(); i++) {
            assertThat(series.get(i).date()).isGreaterThan(series.get(i - 1).date());
        }
        for (int i = 1; i < series.size(); i++) {
            BigDecimal expectedChange = series.get(i).value().subtract(series.get(i - 1).value());
            assertThat(series.get(i).change()).isEqualByComparingTo(expectedChange);
        }
    }

    static Stream<Arguments> syntheticSeriesCases() {
        return Stream.of(
                Arguments.of("10000.00", 1),
                Arguments.of("10000.00", 7),
                Arguments.of("50000.00", 30),
                Arguments.of("0.00", 7)
        );
    }

    // ── Test helpers ─────────────────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    private void stubQuery(List<AnalyticsQueryRow> rows) {
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), any(), any())).thenReturn(rows);
    }

    /**
     * Stubs the seed registry to return a ticker with the given asset class.
     */
    private void stubSeedTicker(String ticker, String assetClass, String quoteCurrency) {
        SeedTickerRegistry.SeedTicker st = new SeedTickerRegistry.SeedTicker(
                ticker, assetClass, quoteCurrency, BigDecimal.ONE, ticker, List.of());
        when(seedTickerRegistry.find(ticker)).thenReturn(Optional.of(st));
    }

    /**
     * Constructs a HOLDING row with cost-basis and reference fields.
     *
     * @param price24h      reference price (in-window or snapshot); null = no reference
     * @param price24hRefAt observed_at of the reference; null when no reference
     * @param refLabel      "WITHIN_24H_WINDOW" | "SINCE_PREVIOUS_SNAPSHOT" | null
     * @param avgCostBasis  null = basis unavailable
     * @param costBasisCcy  null when avgCostBasis is null
     */
    private static AnalyticsQueryRow holdingRow(
            String ticker, String qty, String price, String currency,
            String price24h, Instant price24hRefAt, String refLabel,
            String avgCostBasis, String costBasisCcy) {
        return new AnalyticsQueryRow(
                "HOLDING",
                ticker,
                new BigDecimal(qty),
                price != null ? new BigDecimal(price) : null,
                currency,
                price24h != null ? new BigDecimal(price24h) : null,
                price24hRefAt,
                refLabel,
                avgCostBasis != null ? new BigDecimal(avgCostBasis) : null,
                costBasisCcy,
                null,
                null);
    }

    private static AnalyticsQueryRow historyRow(
            String ticker, String currency, String date, String price) {
        return new AnalyticsQueryRow(
                "HISTORY", ticker, null, null, currency, null, null, null, null, null,
                date, new BigDecimal(price));
    }

    private static void assertCoverage(PortfolioAnalyticsDto result,
                                       int holdingsWithChange, int countedHoldings, int totalHoldings, boolean partial) {
        assertThat(result.change24hCoverage()).isNotNull();
        assertThat(result.change24hCoverage().holdingsWithChange()).as("holdingsWithChange").isEqualTo(holdingsWithChange);
        assertThat(result.change24hCoverage().countedHoldings()).as("countedHoldings").isEqualTo(countedHoldings);
        assertThat(result.change24hCoverage().totalHoldings()).as("totalHoldings").isEqualTo(totalHoldings);
        assertThat(result.change24hCoverage().partial()).as("partial").isEqualTo(partial);
    }

    private static Map<String, HoldingAnalyticsDto> byTicker(PortfolioAnalyticsDto result) {
        Map<String, HoldingAnalyticsDto> map = new HashMap<>();
        result.holdings().forEach(h -> map.put(h.ticker(), h));
        return map;
    }

    private static String daysAgo(int days) {
        return LocalDate.now().minusDays(days).toString();
    }
}
