package com.wealth.market.adapter.out.persistence;

import static org.springframework.data.mongodb.core.aggregation.Aggregation.group;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.match;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.newAggregation;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.replaceRoot;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.sort;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wealth.market.adapter.out.persistence.OutboxEventDocument.Status;
import com.wealth.market.application.port.out.PriceEventOutbox;
import com.wealth.market.events.PriceUpdatedEvent;

@Component
class MongoPriceEventOutbox implements PriceEventOutbox {

    /** The id decides between events of the same millisecond; the ids of one process only rise. */
    private static final Sort OLDEST_FIRST = Sort.by("createdAt", "_id");

    private final MongoTemplate mongoTemplate;

    MongoPriceEventOutbox(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void add(List<PriceUpdatedEvent> events) {
        Instant now = Instant.now();
        mongoTemplate.insertAll(events.stream().map(event -> OutboxEventDocument.waiting(event, now)).toList());
    }

    @Override
    public List<PendingEvent> nextWave() {
        Aggregation oldestOfEachTicker = newAggregation(OutboxEventDocument.class,
                match(isWaiting()),
                sort(OLDEST_FIRST),
                group("key").first(Aggregation.ROOT).as("oldest"),
                replaceRoot("oldest"),
                sort(OLDEST_FIRST));
        return mongoTemplate.aggregate(oldestOfEachTicker, OutboxEventDocument.class, OutboxEventDocument.class)
                .getMappedResults().stream()
                .map(document -> new PendingEvent(document.id(), document.event()))
                .toList();
    }

    @Override
    public void markSent(Collection<String> ids) {
        mongoTemplate.updateMulti(query(where("id").in(ids)),
                Update.update("status", Status.SENT).set("sentAt", Instant.now()), OutboxEventDocument.class);
    }

    @Override
    public void park(String id, String reason) {
        mongoTemplate.updateFirst(query(where("id").is(id)),
                Update.update("status", Status.PARKED).set("error", reason), OutboxEventDocument.class);
    }

    @Override
    public long waiting() {
        return mongoTemplate.count(query(isWaiting()), OutboxEventDocument.class);
    }

    private static Criteria isWaiting() {
        return where("status").is(Status.PENDING);
    }
}
