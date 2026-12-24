package com.wealth.market.adapter.out.persistence;

import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Collection;
import java.util.List;

interface AssetPriceRepository extends MongoRepository<AssetPriceDocument, String> {

    List<AssetPriceDocument> findByTickerIn(Collection<String> tickers);
}
