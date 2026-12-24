package com.wealth.market.adapter.out.persistence;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.time.Duration;
import java.time.Instant;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import com.wealth.market.application.port.out.RelayLease;

/** One document says who may relay and until when. */
@Component
class MongoRelayLease implements RelayLease {

    private static final String COLLECTION = "outbox_relay_lease";
    private static final String ID = "price-events";

    private final MongoTemplate mongoTemplate;

    MongoRelayLease(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public boolean acquire(String owner, Duration length) {
        Instant now = Instant.now();
        var mineOrExpired = query(where("_id").is(ID)
                .orOperator(where("owner").is(owner), where("expiresAt").lt(now)));
        try {
            mongoTemplate.upsert(mineOrExpired,
                    Update.update("owner", owner).set("expiresAt", now.plus(length)), COLLECTION);
            return true;
        } catch (DuplicateKeyException heldByAnother) {
            // Nothing matched, so MongoDB tried to insert a second lease with the same id.
            return false;
        }
    }

    @Override
    public void release(String owner) {
        mongoTemplate.remove(query(where("_id").is(ID).and("owner").is(owner)), COLLECTION);
    }
}
