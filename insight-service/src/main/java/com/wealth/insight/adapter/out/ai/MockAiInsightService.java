package com.wealth.insight.adapter.out.ai;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import com.wealth.insight.application.port.out.AiInsightService;
import com.wealth.insight.domain.SentimentSource;
import com.wealth.insight.domain.TickerSummary;

/**
 * Default mock adapter — active whenever neither the {@code bedrock} nor the
 * {@code azure-ai} profile is enabled.
 * Returns deterministic, hardcoded Neutral sentiment with zero latency and no
 * network calls. Used for local development, CI, and any environment where the
 * real Bedrock or Azure OpenAI adapter is not wired.
 */
@Service
@Profile("!bedrock & !azure-ai")
public class MockAiInsightService implements AiInsightService {

    @Override
    public String getSentiment(String ticker, TickerSummary summary) {
        return "%s is showing Neutral sentiment. No significant price movement detected.".formatted(ticker);
    }

    @Override
    public SentimentSource sentimentSource() {
        return SentimentSource.RULE_BASED;
    }
}
