package com.wealth.insight.application.port.in;

/** Forgets the cached analysis of a portfolio. */
public interface EvictAnalysis {

    EvictResult evict(String portfolioId);

    record EvictResult(int cacheKeysEvicted) {}
}
