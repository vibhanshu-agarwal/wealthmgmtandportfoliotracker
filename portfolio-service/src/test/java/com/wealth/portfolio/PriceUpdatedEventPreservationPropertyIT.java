package com.wealth.portfolio;

import com.wealth.market.events.PriceUpdatedEvent;
import com.wealth.portfolio.application.service.MarketPriceProjectionService;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Property 2 (integration surface): idempotent projection/history preservation (Req 3.5).
 *
 * <p>Exercises {@code observedAt} values near millisecond boundaries to validate truncation-based
 * dedup in {@link MarketPriceProjectionService}.
 */
@Tag("integration")
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("local")
// This suite tests projection/history idempotency with synthetic, non-catalog tickers — catalog
// membership isn't the concern here (see SupportedAssetValidatorTest /
// MarketPriceProjectionCurrencyTest for that). Explicitly hold the pre-cutover-checkpoint-9.8
// permissive default so these synthetic tickers keep passing through regardless of the packaged
// artifact default (.kiro/specs/supported-asset-integrity/tasks.md Task 9).
@TestPropertySource(
        properties = {
            "app.catalog.reject-unsupported-events=false",
            "app.catalog.enforce-holding-invariant=false"
        })
class PriceUpdatedEventPreservationPropertyIT {

    @Container
    static final PostgreSQLContainer postgres =
            new PostgreSQLContainer(TestContainerImages.POSTGRES)
                    .withDatabaseName("portfolio_db")
                    .withUsername("wealth_user")
                    .withPassword("wealth_pass");

    @DynamicPropertySource
    static void overrideProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.kafka.listener.auto-startup", () -> "false");
    }

    @Autowired MarketPriceProjectionService projectionService;

    @Autowired JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanRows() {
        jdbcTemplate.update("DELETE FROM market_price_history WHERE ticker LIKE 'PRES_%'");
        jdbcTemplate.update("DELETE FROM market_prices WHERE ticker LIKE 'PRES_%'");
    }

    @Test
    void p2_duplicateDelivery_nearMillisecondBoundary_isIdempotent() throws Exception {
        for (int subMillisOffsetNanos : new int[] {0, 1, 999_999, 500_000}) {
            String ticker = "PRES_MS_" + subMillisOffsetNanos;
            Instant observedAt =
                    Instant.parse("2026-06-08T10:15:30.123Z").plusNanos(subMillisOffsetNanos);
            Instant expectedKey = observedAt.truncatedTo(ChronoUnit.MILLIS);

            PriceUpdatedEvent event =
                    new PriceUpdatedEvent(ticker, new BigDecimal("123.45"), "USD", observedAt, null, null);

            projectionService.upsertLatestPrice(event);
            Thread.sleep(200);
            projectionService.upsertLatestPrice(event);
            Thread.sleep(200);

            Integer historyCount =
                    jdbcTemplate.queryForObject(
                            """
                            SELECT COUNT(*)
                            FROM market_price_history
                            WHERE ticker = ?
                              AND observed_at = ?
                            """,
                            Integer.class,
                            ticker,
                            // observed_at holds UTC wall-clock time.
                            LocalDateTime.ofInstant(expectedKey, ZoneOffset.UTC));

            assertThat(historyCount)
                    .as("Duplicate delivery for %s at offset %d ns", ticker, subMillisOffsetNanos)
                    .isEqualTo(1);
        }
    }
}
