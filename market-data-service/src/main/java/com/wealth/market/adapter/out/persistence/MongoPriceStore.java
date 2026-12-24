package com.wealth.market.adapter.out.persistence;

import com.mongodb.bulk.BulkWriteResult;
import com.wealth.market.application.port.out.PriceStore;
import com.wealth.market.domain.AssetPrice;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Component
class MongoPriceStore implements PriceStore {

    private static final String COLLECTION = "market_prices";

    private final AssetPriceRepository repository;
    private final MongoTemplate mongoTemplate;

    MongoPriceStore(AssetPriceRepository repository, MongoTemplate mongoTemplate) {
        this.repository = repository;
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public Optional<AssetPrice> find(String ticker) {
        return repository.findById(ticker).map(AssetPriceDocument::toDomain);
    }

    @Override
    public List<AssetPrice> findAll() {
        return repository.findAll().stream().map(AssetPriceDocument::toDomain).toList();
    }

    @Override
    public List<AssetPrice> findAll(Collection<String> tickers) {
        return repository.findByTickerIn(tickers).stream().map(AssetPriceDocument::toDomain).toList();
    }

    @Override
    public void save(AssetPrice price) {
        repository.save(AssetPriceDocument.from(price));
    }

    @Override
    public SeedOutcome seed(List<SeededPrice> prices) {
        BulkOperations bulk = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, COLLECTION);
        for (SeededPrice price : prices) {
            bulk.upsert(new Query(Criteria.where("_id").is(price.ticker())), new Update()
                    .set("currentPrice", price.price())
                    .set("quoteCurrency", price.quoteCurrency())
                    .set("updatedAt", price.updatedAt()));
        }
        BulkWriteResult result = bulk.execute();
        return new SeedOutcome(result.getUpserts().size(), result.getModifiedCount(), result.getMatchedCount());
    }
}
