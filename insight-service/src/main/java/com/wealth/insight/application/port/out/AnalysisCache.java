package com.wealth.insight.application.port.out;

/** Holds cached portfolio analyses. */
public interface AnalysisCache {

    /** Returns false when there is no such cache. */
    boolean evict(String portfolioId);
}
