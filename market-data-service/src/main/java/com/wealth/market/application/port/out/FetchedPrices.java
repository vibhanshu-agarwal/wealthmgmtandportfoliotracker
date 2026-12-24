package com.wealth.market.application.port.out;

import java.math.BigDecimal;
import java.util.Map;

/**
 * What the provider delivered.
 *
 * @param prices        the prices of the batches that worked. A symbol that the provider does not know is missing
 * @param failedBatches how many batches failed for good
 */
public record FetchedPrices(Map<String, BigDecimal> prices, int failedBatches) {
}
