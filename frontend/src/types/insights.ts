/**
 * Shared TypeScript interfaces mirroring insight-service backend DTOs.
 * Keep in sync with: insight-service/src/main/java/com/wealth/insight/ (domain and adapter/in/web)
 *
 * Backend BigDecimal fields are serialised as JSON numbers by Jackson.
 */

// ── Market Summary ───────────────────────────────────────────────────────────

/**
 * Mirrors {@code com.wealth.insight.domain.TickerSummary}.
 *
 * @field ticker       asset ticker symbol (e.g. "AAPL")
 * @field latestPrice  most recent price (BigDecimal → number); null when the ticker has no data
 * @field priceHistory last N price points, newest first (List<BigDecimal> → number[])
 * @field trendPercent percentage change oldest→newest, null when < 2 data points
 * @field aiSummary    2-sentence AI sentiment, null when AI unavailable
 * @field quoteCurrency ISO 4217 code latestPrice/priceHistory are quoted in, from the insight
 *                      catalog; null when the ticker is not in the catalog (never assume USD)
 */
export interface TickerSummary {
  ticker: string;
  latestPrice: number | null;
  quoteCurrency?: string | null;
  /** Which implementation wrote aiSummary; null/absent → make no provenance claim. */
  aiSummarySource?: SentimentSource | null;
  priceHistory: number[];
  trendPercent: number | null;
  aiSummary: string | null;
}

/**
 * Response shape for GET /api/insights/market-summary.
 * The backend returns a Map<String, TickerSummary> which Jackson serialises
 * as a JSON object keyed by ticker symbol.
 */
export type MarketSummaryResponse = Record<string, TickerSummary>;

// ── Chat ─────────────────────────────────────────────────────────────────────

/**
 * Mirrors {@code com.wealth.insight.application.port.in.ChatRequest}.
 *
 * @field message user's natural-language question (required)
 * @field ticker  explicit ticker symbol (optional — overrides extraction from message)
 */
export interface ChatRequest {
  message: string;
  ticker?: string;
}

/**
 * Mirrors {@code com.wealth.insight.application.port.in.ChatResponse}.
 *
 * @field response conversational plain-text wrapping the insight data
 */
export interface ChatResponse {
  response: string;
  /** Which implementation wrote the sentiment part of `response`; null when it has none. */
  sentimentSource?: SentimentSource | null;
}

/** Mirrors {@code com.wealth.insight.domain.SentimentSource}: declared by the implementation, never inferred. */
export type SentimentSource = "AZURE_OPENAI" | "BEDROCK" | "RULE_BASED";

// ── Client-side chat message (not a backend DTO) ─────────────────────────────

/**
 * Represents a single message in the chat conversation history.
 * Used by ChatInterface to track the local message list.
 */
export interface ChatMessage {
  id: string;
  role: "user" | "assistant";
  content: string;
  timestamp: Date;
  /** Assistant messages only: provenance of the sentiment text, when the backend declared it. */
  sentimentSource?: SentimentSource | null;
}
