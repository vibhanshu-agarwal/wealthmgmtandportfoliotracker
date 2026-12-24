package com.wealth.portfolio.application.port.out;

import java.util.List;

/** Reads a user's holdings together with the market prices they are valued with. */
public interface ValuationStore {

    List<HoldingValuationRow> holdingRows(String userId);

    /** One row per holding, then one row per ticker and day for the last {@code periodDays} days. */
    List<AnalyticsQueryRow> analyticsRows(String userId, int periodDays);
}
