package com.wealth.portfolio.adapter.out.fx;

import com.wealth.portfolio.TestContainerImages;
import com.wealth.portfolio.application.port.in.GetPortfolioAnalytics;
import com.wealth.portfolio.application.port.in.GetPortfolioSummary;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.net.ServerSocket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** A rate service that accepts the call and never answers must not keep database connections busy. */
@Tag("integration")
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "fx.base-currency=USD",
        "spring.kafka.listener.auto-startup=false"
})
@ActiveProfiles("azure")
class SlowRateServiceIT {

    private static final String USER = "slow-rates";

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer(TestContainerImages.POSTGRES);

    private static ServerSocket rateService;

    @BeforeAll
    static void addAHoldingInEuro(@Autowired JdbcTemplate jdbc) {
        jdbc.update("INSERT INTO market_prices (ticker, current_price, quote_currency, updated_at)"
                + " VALUES ('EUR_TEST', 100, 'EUR', now())");
        jdbc.update("INSERT INTO portfolios (user_id) VALUES (?)", USER);
        jdbc.update("INSERT INTO asset_holdings (portfolio_id, asset_ticker, quantity)"
                + " SELECT id, 'EUR_TEST', 10 FROM portfolios WHERE user_id = ?", USER);
    }

    @AfterAll
    static void stopTheRateService() throws Exception {
        rateService.close();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        rateService = new ServerSocket(0);
        rateService.setSoTimeout(20_000);
        registry.add("fx.azure.rates-url", () -> "http://localhost:" + rateService.getLocalPort() + "/rates");
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired GetPortfolioSummary summary;
    @Autowired GetPortfolioAnalytics analytics;
    @Autowired DataSource dataSource;

    @Test
    void theSummaryHoldsNoDatabaseConnection() throws Exception {
        assertHoldsNoConnection(() -> summary.getSummary(USER));
    }

    @Test
    void theAnalyticsHoldNoDatabaseConnection() throws Exception {
        assertHoldsNoConnection(() -> analytics.getAnalytics(USER));
    }

    private void assertHoldsNoConnection(Runnable request) throws Exception {
        CompletableFuture<Void> running = CompletableFuture.runAsync(request);
        // accept() returns once the request waits for the rates. Each test costs one failed fetch, and after
        // three the circuit breaker is open and no request arrives here.
        try (var stalled = rateService.accept()) {
            assertThat(stalled.isConnected()).isTrue();
            assertThat(dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean().getActiveConnections())
                    .as("database connections in use while the rate service stalls")
                    .isZero();
        }
        running.get(20, TimeUnit.SECONDS);
    }
}
