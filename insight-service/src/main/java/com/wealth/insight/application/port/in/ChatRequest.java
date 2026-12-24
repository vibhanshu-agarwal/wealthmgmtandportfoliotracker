package com.wealth.insight.application.port.in;

/**
 * Request payload for the chat endpoint.
 *
 * @param message the user's natural language question (required)
 * @param ticker  explicit ticker symbol (optional — overrides extraction from message)
 */
public record ChatRequest(String message, String ticker) {}
