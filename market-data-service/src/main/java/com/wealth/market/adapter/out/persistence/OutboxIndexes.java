package com.wealth.market.adapter.out.persistence;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.stereotype.Component;

/** Creates the outbox indexes before the first price is written, because production does not create them itself. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class OutboxIndexes implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OutboxIndexes.class);
    private static final Duration KEEP_SENT_EVENTS = Duration.ofDays(7);

    private final MongoTemplate mongoTemplate;

    OutboxIndexes(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            IndexOperations indexes = mongoTemplate.indexOps(OutboxEventDocument.class);
            indexes.createIndex(new Index()
                    .on("status", Direction.ASC).on("createdAt", Direction.ASC).on("_id", Direction.ASC)
                    .named("waiting_oldest_first"));
            indexes.createIndex(new Index("sentAt", Direction.ASC).expire(KEEP_SENT_EVENTS).named("sent_expiry"));
        } catch (RuntimeException e) {
            // They make the relay fast and clean up. The outbox is correct without them.
            log.error("Could not create the outbox indexes", e);
        }
    }
}
