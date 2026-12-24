package com.wealth.insight.adapter.out.redis;

import com.wealth.insight.application.port.out.AnalysisCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;

import static com.wealth.insight.adapter.out.redis.CacheConfig.PORTFOLIO_ANALYSIS_CACHE;

@Component
public class RedisAnalysisCache implements AnalysisCache {

    private static final Logger log = LoggerFactory.getLogger(RedisAnalysisCache.class);

    private final CacheManager cacheManager;

    public RedisAnalysisCache(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    @Override
    public boolean evict(String portfolioId) {
        Cache cache = cacheManager.getCache(PORTFOLIO_ANALYSIS_CACHE);
        if (cache == null) {
            log.warn("Cache '{}' not present in CacheManager \u2014 nothing to evict", PORTFOLIO_ANALYSIS_CACHE);
            return false;
        }
        cache.evict(portfolioId);
        log.info("Evicted {}::{} from cache", PORTFOLIO_ANALYSIS_CACHE, portfolioId);
        return true;
    }
}
