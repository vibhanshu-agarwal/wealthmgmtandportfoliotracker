package com.wealth.insight.application.port.out;

import com.wealth.insight.domain.TickerSummary;
import com.wealth.insight.domain.AdvisorUnavailableException;
import com.wealth.insight.domain.SentimentSource;

/**
 * Domain port for AI-powered market sentiment analysis.
 *
 * <p>Returns a 2-sentence plain-text sentiment summary for a given ticker.
 * Profile-scoped adapters provide the concrete implementation:
 * mock (default / local / CI), Bedrock ({@code bedrock} profile — AWS cloud) or Azure OpenAI
 * ({@code azure-ai} profile).
 */
public interface AiInsightService {

    /**
     * Returns a 2-sentence sentiment analysis for the given ticker.
     *
     * @param ticker the ticker symbol (e.g., "AAPL")
     * @param summary the prices and trend to base the sentiment on
     * @return plain-text sentiment summary
     * @throws AdvisorUnavailableException if the LLM is unreachable or returns an empty response
     */
    String getSentiment(String ticker, TickerSummary summary);

    /**
     * The implementation that produces {@link #getSentiment} text. Fixed per implementation, and
     * part of every sentiment cache key, so a cached text is never attributed to a different
     * implementation than the one that wrote it.
     */
    SentimentSource sentimentSource();
}
