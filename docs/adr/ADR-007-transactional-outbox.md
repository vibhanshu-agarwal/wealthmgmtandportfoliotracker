# ADR 007: Transactional outbox for price events

**Status:** Accepted  
**Date:** 2026-12-24  
**Decider:** Vibhanshu Agarwal (Principal Architect)

## 1. Context

`market-data-service` saved a price in MongoDB and then sent a `PriceUpdatedEvent` to Kafka. These are two systems, so one step could succeed without the other. If Kafka was down, or the process died between the two steps, the price was stored but `portfolio-service` and `insight-service` never heard of it. Nothing kept the event, and nothing sent it again.

## 2. Decision

The price and its event are saved in **one MongoDB transaction**. A separate step, the relay, then sends the saved events to Kafka.

```mermaid
flowchart LR
    W[PriceWriter] -->|one transaction| P[(market_prices)]
    W -->|one transaction| O[(outbox_events)]
    O --> R[PriceEventRelay]
    R --> K[Kafka market-prices]
    R -->|mark as sent| O
```

An event is `PENDING`, `SENT` or `PARKED`:

- `PriceWriter` adds it as `PENDING`. It is the only class that adds events, and the outbox refuses to work outside a transaction.
- `PriceEventRelay` sends it and marks it `SENT` only after Kafka has confirmed it. MongoDB deletes sent events after 7 days.
- If Kafka cannot be reached, the relay stops and the event stays `PENDING`.
- If Kafka will never accept the event, because it is too large or cannot be serialized, it becomes `PARKED` at the first try: a second try would end the same way. Every other error counts as an outage, so nothing else is ever parked. The other events are still sent.

The relay runs at the end of each price refresh, after seeding, and once a minute while the web app is awake. The daily refresh job ends with exit code 1 if events are still waiting or were parked, so a failure shows up in the job history. The next run sends what is left.

A parked event is never sent again by itself, and it fails only the run that parked it. The [runbook](../runbooks/CURRENT_OPERATIONS.md#parked-price-events) has the commands to find it and to try again.

## 3. Why

**Why does the relay run inside the refresh job?** In Azure the web app sleeps when nobody uses it. A relay that only ran there could wait for hours.

**Why one relay at a time?** Each consumer should see the events of a ticker in the order they happened. Two relays working side by side could mix them up. A lease in MongoDB lets one work and makes the other wait. The lease ends by itself after two minutes, so a crashed relay does not block the next one for long.

**What are the limits of the lease?** It is renewed between waves, and each machine compares it with its own clock. If one wave takes longer than two minutes, or two clocks differ by more than about 50 seconds, a second relay can start. An event can then be sent twice or arrive late, but none is lost, and the consumers accept both.

**Why waves?** Sending the events one by one would be slow, and sending all at once could reorder a ticker if one send fails. The relay therefore sends the oldest waiting event of *each* ticker at the same time, waits for the answers, and starts the next wave.

**Why can an event arrive twice?** If the relay dies after Kafka accepted an event but before it is marked as sent, the next relay sends it again. This is "at least once" delivery. Avoiding it would need a transaction across MongoDB and Kafka, which does not exist. The consumers have to accept repeated events instead.

**What if two writers change the same price at the same moment?** MongoDB rejects one of the two transactions. That ticker then counts as failed for this run, and the next refresh writes it again. Seeding saves all its prices in one transaction, so there a conflict on one ticker stops the whole seeding. A retry would add code for a case that needs two refreshes at once.

## 4. Consequences

- A stored price always has its event. After an outage the next relay run sends it: within a minute while the web app is awake, otherwise at the end of the next daily refresh.
- MongoDB must run as a replica set, because a standalone server has no transactions. MongoDB Atlas always does. Docker Compose and the tests now start a replica set with one node.
- `PriceOutboxIT` proves the behaviour with a real MongoDB and Kafka: a failed event leaves no price, an outage loses nothing, a crash leads to a repeat, and two relays do not get in each other's way.

## 5. Options considered

| Option | Why not |
|---|---|
| Keep "save, then send" and retry the send | The retry is lost when the process dies |
| Store the waiting event inside the price document | It needs no transaction, but one document would then have two jobs, and a reader would not recognise the pattern |
| Kafka Connect with Debezium, reading MongoDB's change stream | The usual choice for a large system. It is one more service to run, for about 160 events a day |
| Spring Modulith's event publication registry | It publishes after the commit and can repeat what failed, but does not keep the order of a ticker |
| Store the events in PostgreSQL | The prices are in MongoDB, so there would again be two systems and no common transaction |
