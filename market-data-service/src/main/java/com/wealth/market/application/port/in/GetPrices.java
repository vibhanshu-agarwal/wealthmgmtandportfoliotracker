package com.wealth.market.application.port.in;

import com.wealth.market.domain.AssetPrice;

import java.util.List;

/** Reads the stored prices. */
public interface GetPrices {

    List<AssetPrice> all();

    /** Tickers without a stored price are left out. */
    List<AssetPrice> byTickers(List<String> tickers);
}
