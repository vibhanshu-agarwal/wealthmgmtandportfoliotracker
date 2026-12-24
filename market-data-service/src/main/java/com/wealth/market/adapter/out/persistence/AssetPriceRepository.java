package com.wealth.market.adapter.out.persistence;

import com.wealth.market.domain.AssetPrice;
import org.springframework.data.mongodb.repository.MongoRepository;
import java.util.List;

public interface AssetPriceRepository extends MongoRepository<AssetPrice, String> {

    List<AssetPrice> findByTickerIn(List<String> tickers);
}
