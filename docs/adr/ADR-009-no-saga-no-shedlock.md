# ADR 009: No saga and no ShedLock

**Status:** Accepted  
**Date:** 2026-12-24  
**Decider:** Vibhanshu Agarwal (Principal Architect)

## 1. Context

Two patterns are often expected in a system with several services: a **saga**, which undoes earlier steps when a later one fails, and a **distributed lock** such as ShedLock, which lets only one instance run a scheduled task. This record explains why neither is here, and when that would change.

## 2. Decision

- **No saga.** No use case needs one.
- **No ShedLock.** The one task that must not run twice at a time has its own lease.

## 3. Why no saga?

A saga is needed when one user action changes data in several services and a later step can fail for good. Nothing here works like that:

| Use case | What it changes | What keeps it correct |
|---|---|---|
| Sign up | User, password hash and empty portfolio | One PostgreSQL transaction |
| Edit holdings | One portfolio | One PostgreSQL transaction and a version check |
| Price refresh | Prices in MongoDB, then copies in PostgreSQL and Redis | The outbox ([ADR-007](ADR-007-transactional-outbox.md)) and consumers that accept repeated events |

Sign-up stays simple because the gateway writes to the same PostgreSQL database as `portfolio-service`. That ties the two services together. With a database for each service, sign-up would need another solution, and a saga would be one of the candidates.

The price refresh does cross services, but it only goes forward. A published price is a fact. If a consumer cannot take it now, the right answer is to deliver it later, not to take it back.

**When would this change?** With real orders: reserve money, place the order at a broker, then book the holding. If the broker refuses, the reservation must be undone. That is a saga.

## 4. Why no ShedLock?

| Task | What happens if two run at once |
|---|---|
| Daily price refresh | In Azure it is one job with one instance, not a timer in every web app. If two did overlap, both would write the same prices. MongoDB rejects one of two simultaneous writes of a price, that run reports a failure, and consumers skip repeated events |
| Sending waiting events, every minute in each web app | The order of events could break, so only one may work at a time. `MongoRelayLease` makes sure of it |

**Why not use ShedLock for the relay?** ShedLock skips a run when the lock is taken. The daily job must not skip: it has to wait, because it is the last chance to send events before the services go to sleep. The lease is one small class and one document in a database that the relay needs anyway.

**What is the weak point of any such lock?** It expires. A relay that is very slow can lose its lease without noticing. Order and "exactly once" can therefore not rest on the lock alone, and the consumers have to accept repeated and late events. ShedLock would have the same limit.

**When would this change?** With several tasks that must run once and may be skipped, ShedLock would be the better choice than more leases of our own.

## 5. Consequences

- There is less code to run and explain. What is missing is written down here.
- [`PriceOutboxIT`](../../market-data-service/src/test/java/com/wealth/market/PriceOutboxIT.java) starts two relays at once and checks that each event is sent once and in order. It also checks that the lease of a dead relay expires.
