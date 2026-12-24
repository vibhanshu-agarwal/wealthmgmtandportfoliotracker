package com.wealth.market.adapter.out.persistence;

import com.wealth.market.domain.AssetPrice;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.Instant;

/** How an {@link AssetPrice} is stored. The field names are the stored names, so do not rename them. */
@Document(collection = "market_prices")
class AssetPriceDocument {

    @Id
    private String ticker;
    private BigDecimal currentPrice;
    private String quoteCurrency;
    /** A stored price without a time loads with the current time, as it always has. */
    private Instant updatedAt = Instant.now();
    private BigDecimal previousReferencePrice;
    private Instant previousReferenceAt;

    static AssetPriceDocument from(AssetPrice price) {
        AssetPriceDocument document = new AssetPriceDocument();
        document.ticker = price.getTicker();
        document.currentPrice = price.getCurrentPrice();
        document.quoteCurrency = price.getQuoteCurrency();
        document.updatedAt = price.getUpdatedAt();
        document.previousReferencePrice = price.getPreviousReferencePrice();
        document.previousReferenceAt = price.getPreviousReferenceAt();
        return document;
    }

    AssetPrice toDomain() {
        return AssetPrice.restore(ticker, currentPrice, quoteCurrency, updatedAt,
                previousReferencePrice, previousReferenceAt);
    }
}
