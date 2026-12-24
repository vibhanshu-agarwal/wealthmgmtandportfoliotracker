package com.wealth.market.config;

import com.wealth.market.application.port.out.PriceEventPublisher;
import com.wealth.market.application.port.out.PriceStore;
import com.wealth.market.application.service.MarketDataSeedService;
import com.wealth.market.application.service.SeedTickerRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MarketDataSeedConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "market-data.seed", name = "enabled", havingValue = "true", matchIfMissing = true)
    MarketDataSeedService marketDataSeedService(PriceStore priceStore, SeedTickerRegistry registry,
                                                PriceEventPublisher eventPublisher) {
        return new MarketDataSeedService(priceStore, registry, eventPublisher);
    }
}
