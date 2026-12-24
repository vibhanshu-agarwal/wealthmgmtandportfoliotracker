package com.wealth.market.application.service;

import com.wealth.market.application.port.in.GetPrices;
import com.wealth.market.application.port.in.UpdatePrice;
import com.wealth.market.application.port.out.PriceStore;
import com.wealth.market.domain.AssetPrice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/** Reads stored market prices and records new ones. */
@Service
public class MarketPriceService implements UpdatePrice, GetPrices {

    private static final Logger log = LoggerFactory.getLogger(MarketPriceService.class);

    private final PriceStore priceStore;
    private final PriceWriter priceWriter;

    public MarketPriceService(PriceStore priceStore, PriceWriter priceWriter) {
        this.priceStore = priceStore;
        this.priceWriter = priceWriter;
    }

    @Override
    public List<AssetPrice> all() {
        return priceStore.findAll();
    }

    @Override
    public List<AssetPrice> byTickers(List<String> tickers) {
        return priceStore.findAll(tickers);
    }

    /**
     * Stores the new price together with the event about it. {@link PriceEventRelay} sends the event.
     *
     * @param ticker        asset ticker symbol
     * @param newPrice      new price in {@code quoteCurrency}
     * @param quoteCurrency ISO currency code for the price; null is tolerated for legacy callers
     */
    @Override
    public void updatePrice(String ticker, BigDecimal newPrice, String quoteCurrency) {
        log.info("Updating price for ticker: {} to {} ({})", ticker, newPrice, quoteCurrency);
        priceWriter.record(ticker, newPrice, quoteCurrency);
    }

    /**
     * Legacy overload retained for call sites that do not supply a currency.
     * Delegates with a null currency so the enrichment fields are best-effort.
     */
    public void updatePrice(String ticker, BigDecimal newPrice) {
        updatePrice(ticker, newPrice, null);
    }
}
