package com.wealth.insight.application.service;

import com.wealth.insight.application.port.in.EvictAnalysis;
import com.wealth.insight.application.port.out.AnalysisCache;
import org.springframework.stereotype.Service;

/**
 * Evicts the {@code portfolio-analysis::<portfolioId>} entry from the Redis cache so the
 * next Bedrock analysis reflects the freshly-seeded golden-state portfolio (design doc
 * \u00a7 6 / Requirement 5.2). The {@code sentiment} cache is deliberately left intact.
 */
@Service
public class InsightSeedService implements EvictAnalysis {

    private final AnalysisCache analysisCache;

    public InsightSeedService(AnalysisCache analysisCache) {
        this.analysisCache = analysisCache;
    }

    @Override
    public EvictResult evict(String portfolioId) {
        return new EvictResult(analysisCache.evict(portfolioId) ? 1 : 0);
    }
}
