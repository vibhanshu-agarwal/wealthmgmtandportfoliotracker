package com.wealth.portfolio.application.service;

import com.wealth.portfolio.application.port.out.PriceProjectionStore;

import com.wealth.catalog.SupportedCatalog;
import com.wealth.market.events.PriceUpdatedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

@ExtendWith(MockitoExtension.class)
class MarketPriceProjectionServiceFailureTest {

    @Mock
    private PriceProjectionStore prices;

    private MarketPriceProjectionService projectionService;

    @BeforeEach
    void setUp() {
        projectionService =
                new MarketPriceProjectionService(
                        prices, SupportedCatalog.load(), false, new PriceProjectionSignals());
    }

    @Test
    void databaseFailurePropagatesSynchronously() {
        doThrow(new DataAccessResourceFailureException("db down"))
                .when(prices)
                .upsertLatest(any(), any(), any(), any());

        assertThatThrownBy(
                        () ->
                                projectionService.upsertLatestPrice(
                                        new PriceUpdatedEvent("AAPL", new BigDecimal("1.00"), "USD", null, null, null)))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }
}
