package com.wealth.market.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.mongodb.client.MongoClients;
import com.wealth.market.TestContainerImages;
import java.util.List;
import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.testcontainers.mongodb.MongoDBContainer;

/** Prices saved before the package changes carry an old class name in _class and must still load. */
@Tag("integration")
class AssetPriceLegacyClassNameIT {

    @Test
    void readsPricesSavedUnderTheOldClassNames() {
        try (var mongo = new MongoDBContainer(TestContainerImages.MONGO)) {
            mongo.start();
            try (var client = MongoClients.create(mongo.getConnectionString())) {
                var template = new MongoTemplate(new SimpleMongoClientDatabaseFactory(client, "legacy"));
                for (String oldName : List.of("com.wealth.market.AssetPrice", "com.wealth.market.domain.AssetPrice")) {
                    template.getCollection("market_prices").insertOne(new Document("_id", oldName)
                            .append("currentPrice", Decimal128.parse("190.25")).append("quoteCurrency", "USD")
                            .append("_class", oldName));
                }
                assertThat(template.findAll(AssetPriceDocument.class)).hasSize(2).allSatisfy(stored -> {
                    assertThat(stored.toDomain().getCurrentPrice()).isEqualByComparingTo("190.25");
                    assertThat(stored.toDomain().getQuoteCurrency()).isEqualTo("USD");
                });
            }
        }
    }
}
