package com.wealth.insight.application.port.in;

/** Answers one question about an asset. */
public interface AnswerChat {

    ChatResponse handle(ChatRequest request);
}
