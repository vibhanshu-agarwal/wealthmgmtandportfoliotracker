package com.wealth.market.adapter.in.job;

import com.wealth.market.application.port.in.RefreshPrices;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class MarketDataRefreshJobTest {

    @Test
    void refreshAllTrackedTickersDelegatesToRefreshService() {
        RefreshPrices refreshPrices = mock(RefreshPrices.class);
        MarketDataRefreshJob job = new MarketDataRefreshJob(refreshPrices);

        job.refreshAllTrackedTickers();

        verify(refreshPrices).refresh();
        verifyNoMoreInteractions(refreshPrices);
    }
}
