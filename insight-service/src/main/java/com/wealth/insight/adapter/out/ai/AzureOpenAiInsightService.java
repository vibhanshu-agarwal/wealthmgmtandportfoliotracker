package com.wealth.insight.adapter.out.ai;

import com.wealth.insight.application.port.out.AiInsightService;
import com.wealth.insight.domain.SentimentSource;
import com.wealth.insight.application.service.MarketDataService;
import com.wealth.insight.domain.AdvisorUnavailableException;
import com.wealth.insight.domain.TickerSummary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.stream.Collectors;

import static com.wealth.insight.adapter.out.redis.CacheConfig.SENTIMENT_CACHE;

/**
 * Azure OpenAI (GPT-4o-mini) market sentiment adapter — active when the {@code azure-ai}
 * Spring profile is enabled (i.e. {@code SPRING_PROFILES_ACTIVE=prod,azure,azure-ai} on
 * Azure Container Apps).
 *
 * <p>Uses Spring AI {@link ChatClient} backed by the Azure OpenAI service. Production
 * authentication is intended to be passwordless (Managed Identity / Entra ID) when
 * {@code spring.ai.openai.api-key} is unset; verify via {@code AzureOpenAiLiveSmokeTest}
 * before cutover. The Container App's system-assigned identity is granted the
 * {@code Cognitive Services OpenAI User} role on the Azure OpenAI resource via Terraform.
 *
 * <p>Responses are cached in Redis ({@code sentiment} cache, 60-minute TTL) to avoid
 * redundant Azure OpenAI API calls for repeated ticker lookups. Cache misses (including
 * Redis unavailability) fall through to Azure OpenAI transparently via
 * {@code CacheConfig.errorHandler()}.
 *
 * <p>Requirements: 3.3, 4.5
 */
@Service
@Profile("azure-ai")
public class AzureOpenAiInsightService implements AiInsightService {

    private static final Logger log = LoggerFactory.getLogger(AzureOpenAiInsightService.class);

    private static final String SYSTEM_PROMPT = """
            You are a market analyst. Given a ticker symbol, its recent price history, \
            and trend percentage, provide exactly 2 sentences: first categorize the sentiment \
            as Bullish, Bearish, or Neutral, then briefly explain why based on the data. \
            Base the assessment only on the prices and change given; do not describe \
            investor behaviour, confidence, or anything the data does not show. \
            Respond in plain text only.""";

    private final ChatClient chatClient;
    private final MarketDataService marketDataService;

    public AzureOpenAiInsightService(ChatClient.Builder chatClientBuilder,
                                     MarketDataService marketDataService) {
        this.chatClient = chatClientBuilder.build();
        this.marketDataService = marketDataService;
    }

    /**
     * Returns a 2-sentence sentiment analysis for the given ticker.
     * Result is cached in Redis for 60 minutes (see {@code CacheConfig}).
     */
    @Override
    // The source is part of the key, so a cached text is only ever read back under the
    // implementation that produced it (rehearsal defect #5).
    @Cacheable(value = SENTIMENT_CACHE, key = "'AZURE_OPENAI:' + #ticker")
    public String getSentiment(String ticker) {
        TickerSummary summary = marketDataService.getTickerSummary(ticker);
        String userPrompt = buildPrompt(ticker, summary);

        try {
            String response = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(userPrompt)
                    .call()
                    .content();

            if (response == null || response.isBlank()) {
                throw new AdvisorUnavailableException("Azure OpenAI returned empty response for " + ticker);
            }
            return response;
        } catch (AdvisorUnavailableException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Azure OpenAI sentiment analysis failed for {}: {}", ticker, e.getMessage(), e);
            throw new AdvisorUnavailableException("Azure OpenAI unavailable for " + ticker, e);
        }
    }

    @Override
    public SentimentSource sentimentSource() {
        return SentimentSource.AZURE_OPENAI;
    }

    String buildPrompt(String ticker, TickerSummary summary) {
        String prices = "no data";
        if (summary.priceHistory() != null && !summary.priceHistory().isEmpty()) {
            prices = summary.priceHistory().stream()
                    .map(BigDecimal::toPlainString)
                    .collect(Collectors.joining(", "));
        }

        String trend = summary.trendPercent() != null
                ? summary.trendPercent().toPlainString() + "%"
                : "N/A";

        return "Ticker: %s\nRecent prices (newest first): [%s]\nTrend: %s".formatted(ticker, prices, trend);
    }
}
