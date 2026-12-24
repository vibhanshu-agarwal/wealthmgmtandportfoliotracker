package com.wealth.market.adapter.in.job;

import com.wealth.market.application.port.in.RefreshPrices;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "market-data.refresh", name = "enabled", havingValue = "true", matchIfMissing = true)
public class MarketDataRefreshJob {

    private final RefreshPrices refreshPrices;

    MarketDataRefreshJob(RefreshPrices refreshPrices) {
        this.refreshPrices = refreshPrices;
    }

    @Scheduled(cron = "${market-data.refresh.cron:0 0 */1 * * *}")
    void refreshAllTrackedTickers() {
        refreshPrices.refresh();
    }
}
