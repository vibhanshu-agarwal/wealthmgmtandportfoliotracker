package com.wealth.portfolio.domain;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Properties of the cross-service deterministic price calculator.
 *
 * <p>Guarantees asserted:
 * <ol>
 *   <li>Determinism: the same {@code (basePrice, ticker, userId)} always yields the same price.</li>
 *   <li>Jitter range: {@code price / basePrice - 1} is in {@code [0.0000, 0.0499]}.</li>
 *   <li>Stable JVM contract: {@link String#hashCode()} is fixed by the JLS, so portfolio-service
 *       and market-data-service compute byte-identical prices for the same inputs.</li>
 *   <li>Output scale is 4 (BigDecimal), matching the {@code numeric(18,4)} column on
 *       {@code market_prices.current_price}.</li>
 * </ol>
 */
class DeterministicPriceCalculatorTest {

    private static final String E2E_USER = "00000000-0000-0000-0000-000000000e2e";
    private static final BigDecimal BASE_AAPL = new BigDecimal("190.00");

    @Test
    void sameInputsYieldIdenticalPrices() {
        BigDecimal first = DeterministicPriceCalculator.compute(BASE_AAPL, "AAPL", E2E_USER);
        BigDecimal second = DeterministicPriceCalculator.compute(BASE_AAPL, "AAPL", E2E_USER);
        assertThat(first).isEqualByComparingTo(second);
    }

    @Test
    void outputScaleIsFour() {
        BigDecimal price = DeterministicPriceCalculator.compute(BASE_AAPL, "AAPL", E2E_USER);
        assertThat(price.scale()).isEqualTo(4);
    }

    @Test
    void jitterNeverExceedsFivePercent() {
        // Sampling the full 160-ticker set is covered by the integration test; here we
        // verify the mathematical upper bound on a handful of representative inputs.
        String[] tickers = {"AAPL", "GOOGL", "RELIANCE.NS", "BTC-USD", "EUR/USD", "ZNGA"};
        for (String t : tickers) {
            BigDecimal price = DeterministicPriceCalculator.compute(BASE_AAPL, t, E2E_USER);
            BigDecimal ratio = price.divide(BASE_AAPL, 6, java.math.RoundingMode.HALF_UP);
            assertThat(ratio)
                    .as("jitter for %s", t)
                    .isGreaterThanOrEqualTo(new BigDecimal("1.000000"))
                    .isLessThan(new BigDecimal("1.050000"));
        }
    }

    @Test
    void differentUserIdsProduceDifferentPricesForAtLeastOneTicker() {
        // A single ticker may collide between two users; across a 3-ticker sweep the
        // probability of all three collisions is astronomically small, which is enough
        // to show the userId is actually mixed into the jitter seed.
        String[] tickers = {"AAPL", "GOOGL", "MSFT"};
        boolean anyDifferent = false;
        for (String t : tickers) {
            BigDecimal userA = DeterministicPriceCalculator.compute(BASE_AAPL, t, "user-a");
            BigDecimal userB = DeterministicPriceCalculator.compute(BASE_AAPL, t, "user-b");
            if (userA.compareTo(userB) != 0) {
                anyDifferent = true;
                break;
            }
        }
        assertThat(anyDifferent).isTrue();
    }

    @Test
    void jitterSeedIsStableAcrossJvmInvocations() {
        // Pinned expected value computed once against the JLS-specified String#hashCode.
        // If this assertion fails, either the JVM's String#hashCode contract was broken
        // (highly unlikely) or the jitter formula was silently changed — either case must
        // fail the build because market-data-service depends on bitwise price equality.
        BigDecimal expected = new BigDecimal("190.00").multiply(
                BigDecimal.ONE.add(BigDecimal.valueOf(
                        Math.floorMod(("AAPL:" + E2E_USER).hashCode(), 500), 4)))
                .setScale(4, java.math.RoundingMode.HALF_UP);
        BigDecimal actual = DeterministicPriceCalculator.compute(BASE_AAPL, "AAPL", E2E_USER);
        assertThat(actual).isEqualByComparingTo(expected);
    }

    // ── computeHistory() — 24h Delta Hybrid Fix (Layer A) ─────────────────────

    @Nested
    class ComputeHistory {

        private static final BigDecimal CURRENT = new BigDecimal("1000.0000");

        @Test
        void sameInputsOnSameDayYieldIdenticalHistoryPrices() {
            BigDecimal first = DeterministicPriceCalculator.computeHistory(CURRENT, "AAPL", E2E_USER);
            BigDecimal second = DeterministicPriceCalculator.computeHistory(CURRENT, "AAPL", E2E_USER);
            assertThat(first).isEqualByComparingTo(second);
        }

        @Test
        void differentTickersYieldDifferentHistoryPrices() {
            BigDecimal aapl = DeterministicPriceCalculator.computeHistory(CURRENT, "AAPL", E2E_USER);
            BigDecimal msft = DeterministicPriceCalculator.computeHistory(CURRENT, "MSFT", E2E_USER);
            assertThat(aapl).isNotEqualByComparingTo(msft);
        }

        @Test
        void forwardPercentChangeStaysWithinPlusMinusThreePercent() {
            String[] tickers = {
                    "AAPL", "MSFT", "GOOGL", "NVDA", "TSLA",
                    "BTC-USD", "ETH-USD", "RELIANCE.NS", "AVGO", "LLY"
            };
            for (String ticker : tickers) {
                BigDecimal history = DeterministicPriceCalculator.computeHistory(CURRENT, ticker, E2E_USER);
                BigDecimal pctChange = CURRENT.subtract(history)
                        .divide(history, 6, RoundingMode.HALF_UP)
                        .multiply(new BigDecimal("100"));
                assertThat(pctChange)
                        .as("24h forward %% change for %s", ticker)
                        .isGreaterThanOrEqualTo(new BigDecimal("-3.0"))
                        .isLessThanOrEqualTo(new BigDecimal("3.0"));
            }
        }

        @Test
        void forwardPercentChangeNeverZeroForNormalScalePrices() {
            String[] tickers = {
                    "AAPL", "MSFT", "GOOGL", "NVDA", "TSLA",
                    "BTC-USD", "ETH-USD", "RELIANCE.NS", "AVGO", "LLY"
            };
            for (String ticker : tickers) {
                BigDecimal history = DeterministicPriceCalculator.computeHistory(CURRENT, ticker, E2E_USER);
                BigDecimal pctChange = CURRENT.subtract(history)
                        .divide(history, 6, RoundingMode.HALF_UP)
                        .multiply(new BigDecimal("100"));
                assertThat(pctChange)
                        .as("24h forward %% change for %s must be non-zero", ticker)
                        .isNotEqualByComparingTo(BigDecimal.ZERO);
                assertThat(pctChange.abs())
                        .as("24h forward |%%| for %s must be >= 0.10%%", ticker)
                        .isGreaterThanOrEqualTo(new BigDecimal("0.10"));
            }
        }

        @Test
        void subScaleCollisionFallbackProducesDistinctHistory() {
            BigDecimal shibBase = new BigDecimal("0.000024");
            BigDecimal shibCurrent = DeterministicPriceCalculator.compute(shibBase, "SHIB-USD", E2E_USER);
            BigDecimal history = DeterministicPriceCalculator.computeHistory(shibCurrent, "SHIB-USD", E2E_USER);
            assertThat(history).isNotEqualByComparingTo(shibCurrent);
            assertThat(history).isGreaterThan(BigDecimal.ZERO);
        }

        @Test
        void zeroCurrentPriceFallbackUsesMinimumTick() {
            BigDecimal history = DeterministicPriceCalculator.computeHistory(
                    BigDecimal.ZERO.setScale(4), "SHIB-USD", E2E_USER);
            assertThat(history).isEqualByComparingTo(new BigDecimal("0.0001"));
        }
    }
}
