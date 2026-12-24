package com.wealth.insight.application.port.in;

import com.wealth.market.events.PriceUpdatedEvent;

/** Takes a new market price into the recent price window. */
public interface RecordPriceUpdate {

    void processUpdate(PriceUpdatedEvent event);
}
