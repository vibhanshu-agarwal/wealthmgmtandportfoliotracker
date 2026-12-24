package com.wealth.insight.adapter.in.web;

import com.wealth.insight.application.port.in.GetMarketSummary;
import com.wealth.insight.domain.TickerSummary;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


/**
 * REST controller for market summaries and per-ticker AI sentiment.
 *
 * <p>It deliberately has no portfolio-analysis route. The removed
 * {@code GET /api/insights/{userId}/analyze} took its target user from the path and forwarded it to
 * portfolio-service, so any signed-in caller could read another user's analysis.
 * The service behind it has been deleted too. {@code AdvisorAnalyzeRemovalIT} pins that the route
 * is gone, that no insights handler has a path variable naming a user, and that no insight-service
 * bean holds an outbound HTTP client that could forward a caller-chosen user to portfolio-service.
 */
@RestController
@RequestMapping("/api/insights")
public class InsightController {

    private static final Logger log = LoggerFactory.getLogger(InsightController.class);

    private final GetMarketSummary marketSummary;

    public InsightController(GetMarketSummary marketSummary) {
        this.marketSummary = marketSummary;
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of("status", "UP", "service", "insight-service"));
    }

    /**
     * Returns a map of all tracked tickers with price/trend data.
     *
     * <p>AI sentiment is intentionally <em>not</em> included here. With 50+ baseline tickers,
     * issuing one sequential Bedrock call per ticker would consume 30–100 s and reliably exceed
     * both the Lambda 60 s timeout and the CloudFront 30 s origin timeout, causing 502s.
     *
     * <p>Callers that need AI sentiment for a specific ticker should use the per-ticker endpoint:
     * {@code GET /api/insights/market-summary/{ticker}}, which calls Bedrock for a single ticker
     * and caches the result in Redis for 60 minutes.
     */
    @GetMapping("/market-summary")
    public ResponseEntity<Map<String, TickerSummary>> getMarketSummary() {
        try {
            return ResponseEntity.ok(marketSummary.all());
        } catch (Exception e) {
            log.error("market-summary endpoint failed", e);
            return ResponseEntity.internalServerError().build();
        }
    }

    /**
     * Returns a single ticker's summary enriched with AI sentiment, or 404 if no data exists.
     *
     * <p>This is the only endpoint that calls Bedrock. The result is cached in Redis for 60 minutes
     * (see {@code BedrockAiInsightService}), so repeated lookups for the same ticker are fast.
     */
    @GetMapping("/market-summary/{ticker}")
    public ResponseEntity<?> getTickerSummary(@PathVariable String ticker) {
        try {
            Optional<TickerSummary> summary = marketSummary.byTicker(ticker);
            if (summary.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "Ticker not found"));
            }
            return ResponseEntity.ok(summary.get());
        } catch (Exception e) {
            log.error("per-ticker summary failed for {}", ticker, e);
            return ResponseEntity.internalServerError().build();
        }
    }
}
