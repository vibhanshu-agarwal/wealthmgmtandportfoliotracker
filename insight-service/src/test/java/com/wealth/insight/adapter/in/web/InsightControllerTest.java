package com.wealth.insight.adapter.in.web;

import com.wealth.insight.application.service.MarketSummaryService;
import com.wealth.catalog.SupportedCatalog;
import com.wealth.insight.application.port.out.AiInsightService;
import com.wealth.insight.application.service.MarketDataService;
import com.wealth.insight.application.service.TickerCatalogService;
import com.wealth.insight.domain.AdvisorUnavailableException;
import com.wealth.insight.domain.SentimentSource;
import com.wealth.insight.domain.TickerSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class InsightControllerTest {

    private MockMvc mockMvc;

    @Mock private MarketDataService marketDataService;
    @Mock private AiInsightService aiInsightService;

    @BeforeEach
    void setUp() {
        InsightController controller = new InsightController(new MarketSummaryService(
                marketDataService, aiInsightService,
                new TickerCatalogService(SupportedCatalog.load())));
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void health_returnsServiceStatus() throws Exception {
        mockMvc.perform(get("/api/insights/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.service").value("insight-service"));
    }

    // --- Per-ticker endpoint tests (Task 11.1) ---

    @Test
    void getTickerSummary_knownTicker_returns200WithCorrectJson() throws Exception {
        TickerSummary summary = new TickerSummary("AAPL",
                new BigDecimal("178.50"),
                List.of(new BigDecimal("178.50"), new BigDecimal("177.20")),
                new BigDecimal("0.73"), null);
        when(marketDataService.getTickerSummary("AAPL")).thenReturn(summary);
        when(aiInsightService.getSentiment(eq("AAPL"), eq(summary))).thenReturn("AAPL is Bullish. Prices are rising.");

        mockMvc.perform(get("/api/insights/market-summary/AAPL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticker").value("AAPL"))
                .andExpect(jsonPath("$.latestPrice").value(178.50))
                .andExpect(jsonPath("$.priceHistory", hasSize(2)))
                .andExpect(jsonPath("$.trendPercent").value(0.73))
                .andExpect(jsonPath("$.aiSummary").value("AAPL is Bullish. Prices are rising."));
    }

    @Test
    void getTickerSummary_unknownTicker_returns404() throws Exception {
        TickerSummary empty = new TickerSummary("ZZZZ", null, Collections.emptyList(), null, null);
        when(marketDataService.getTickerSummary("ZZZZ")).thenReturn(empty);

        mockMvc.perform(get("/api/insights/market-summary/ZZZZ"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("Ticker not found"));
    }

    // --- Market-summary list endpoint tests ---
    // The list endpoint returns raw price/trend data only (no Bedrock calls).
    // AI sentiment is only added on the per-ticker endpoint to prevent unbounded fan-out.

    @Test
    void getMarketSummary_returnsPriceDataWithoutAiSummary() throws Exception {
        Map<String, TickerSummary> raw = new LinkedHashMap<>();
        raw.put("AAPL", new TickerSummary("AAPL", new BigDecimal("178.50"),
                List.of(new BigDecimal("178.50")), null, null));
        when(marketDataService.getMarketSummary()).thenReturn(raw);

        mockMvc.perform(get("/api/insights/market-summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.AAPL.ticker").value("AAPL"))
                .andExpect(jsonPath("$.AAPL.latestPrice").value(178.50))
                .andExpect(jsonPath("$.AAPL.aiSummary").doesNotExist());
    }

    @Test
    void getMarketSummary_multipleTickers_returnsAllWithoutAi() throws Exception {
        Map<String, TickerSummary> raw = new LinkedHashMap<>();
        raw.put("MSFT", new TickerSummary("MSFT", new BigDecimal("420.00"),
                List.of(new BigDecimal("420.00"), new BigDecimal("418.00")),
                new BigDecimal("0.48"), null));
        raw.put("AAPL", new TickerSummary("AAPL", new BigDecimal("178.50"),
                List.of(new BigDecimal("178.50")), null, null));
        when(marketDataService.getMarketSummary()).thenReturn(raw);

        mockMvc.perform(get("/api/insights/market-summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.MSFT.ticker").value("MSFT"))
                .andExpect(jsonPath("$.MSFT.latestPrice").value(420.00))
                .andExpect(jsonPath("$.MSFT.priceHistory", hasSize(2)))
                .andExpect(jsonPath("$.MSFT.trendPercent").value(0.48))
                .andExpect(jsonPath("$.MSFT.aiSummary").doesNotExist())
                .andExpect(jsonPath("$.AAPL.ticker").value("AAPL"))
                .andExpect(jsonPath("$.AAPL.aiSummary").doesNotExist());
    }

    // --- Rehearsal defect #3: each summary carries its catalog quote currency ---

    @Test
    void getMarketSummary_carriesCatalogQuoteCurrency_andNullOutsideCatalog() throws Exception {
        Map<String, TickerSummary> raw = new LinkedHashMap<>();
        raw.put("AAPL", new TickerSummary("AAPL", new BigDecimal("178.50"), List.of(), null, null));
        raw.put("HDFCBANK.NS", new TickerSummary("HDFCBANK.NS", new BigDecimal("730.05"), List.of(), null, null));
        raw.put("ZZZZ", new TickerSummary("ZZZZ", new BigDecimal("1.00"), List.of(), null, null));
        when(marketDataService.getMarketSummary()).thenReturn(raw);

        mockMvc.perform(get("/api/insights/market-summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.AAPL.quoteCurrency").value("USD"))
                .andExpect(jsonPath("$['HDFCBANK.NS'].quoteCurrency").value("INR"))
                .andExpect(jsonPath("$.ZZZZ.quoteCurrency").doesNotExist());
    }

    // --- Rehearsal defect #5: the sentiment's declared source travels with it ---

    @Test
    void getTickerSummary_copiesTheDeclaredSentimentSource() throws Exception {
        when(marketDataService.getTickerSummary("AAPL")).thenReturn(new TickerSummary(
                "AAPL", new BigDecimal("178.50"), List.of(new BigDecimal("178.50")), null, null));
        when(aiInsightService.getSentiment(eq("AAPL"), any())).thenReturn("Neutral.");
        when(aiInsightService.sentimentSource()).thenReturn(SentimentSource.RULE_BASED);

        mockMvc.perform(get("/api/insights/market-summary/AAPL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiSummary").value("Neutral."))
                .andExpect(jsonPath("$.aiSummarySource").value("RULE_BASED"));
    }

    @Test
    void getTickerSummary_claimsNoSource_whenTheAdvisorIsUnavailable() throws Exception {
        when(marketDataService.getTickerSummary("AAPL")).thenReturn(new TickerSummary(
                "AAPL", new BigDecimal("178.50"), List.of(new BigDecimal("178.50")), null, null));
        when(aiInsightService.getSentiment(eq("AAPL"), any())).thenThrow(new AdvisorUnavailableException("down"));

        mockMvc.perform(get("/api/insights/market-summary/AAPL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiSummary").doesNotExist())
                .andExpect(jsonPath("$.aiSummarySource").doesNotExist());
    }

    @Test
    void getTickerSummary_claimsNoSource_whenTheAdapterReturnsNoText() throws Exception {
        when(marketDataService.getTickerSummary("AAPL")).thenReturn(new TickerSummary(
                "AAPL", new BigDecimal("178.50"), List.of(new BigDecimal("178.50")), null, null));
        when(aiInsightService.getSentiment(eq("AAPL"), any())).thenReturn(null);
        // Stubbed so a source wrongly attached to missing text would show up in the response.
        org.mockito.Mockito.lenient().when(aiInsightService.sentimentSource()).thenReturn(SentimentSource.BEDROCK);

        mockMvc.perform(get("/api/insights/market-summary/AAPL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiSummary").doesNotExist())
                .andExpect(jsonPath("$.aiSummarySource").doesNotExist());
    }

    @Test
    void getMarketSummary_neverClaimsASentimentSource() throws Exception {
        Map<String, TickerSummary> raw = new LinkedHashMap<>();
        raw.put("AAPL", new TickerSummary("AAPL", new BigDecimal("178.50"), List.of(), null, null));
        when(marketDataService.getMarketSummary()).thenReturn(raw);

        mockMvc.perform(get("/api/insights/market-summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.AAPL.aiSummarySource").doesNotExist());
    }

    @Test
    void getTickerSummary_carriesCatalogQuoteCurrency() throws Exception {
        when(marketDataService.getTickerSummary("HDFCBANK.NS")).thenReturn(new TickerSummary(
                "HDFCBANK.NS", new BigDecimal("730.05"), List.of(new BigDecimal("730.05")), null, null));
        when(aiInsightService.getSentiment(eq("HDFCBANK.NS"), any())).thenReturn("Neutral.");

        mockMvc.perform(get("/api/insights/market-summary/HDFCBANK.NS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quoteCurrency").value("INR"));
    }

    @Test
    void getTickerSummary_withAiFailure_returnsNullAiSummaryAndPriceDataIntact() throws Exception {
        TickerSummary summary = new TickerSummary("GOOG",
                new BigDecimal("175.00"),
                List.of(new BigDecimal("175.00")), null, null);
        when(marketDataService.getTickerSummary("GOOG")).thenReturn(summary);
        when(aiInsightService.getSentiment(eq("GOOG"), eq(summary)))
                .thenThrow(new AdvisorUnavailableException("timeout"));

        mockMvc.perform(get("/api/insights/market-summary/GOOG"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticker").value("GOOG"))
                .andExpect(jsonPath("$.latestPrice").value(175.00))
                .andExpect(jsonPath("$.aiSummary").doesNotExist());
    }
}
