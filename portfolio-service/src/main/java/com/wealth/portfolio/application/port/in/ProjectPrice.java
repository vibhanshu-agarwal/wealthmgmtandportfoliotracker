package com.wealth.portfolio.application.port.in;

import com.wealth.market.events.PriceUpdatedEvent;

/** Takes a market price into this service's own copy of the prices. */
public interface ProjectPrice {

    /** Returns the number of latest-price rows written: 0 when a newer price is already saved. */
    int upsertLatestPrice(PriceUpdatedEvent event);
}
