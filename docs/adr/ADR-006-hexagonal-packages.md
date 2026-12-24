# ADR 006: Hexagonal packages in the backend services

**Status:** Accepted  
**Date:** 2026-12-24  
**Decider:** Vibhanshu Agarwal (Principal Architect)

## 1. Context

Each service kept its controllers, Kafka listeners, repositories and business rules in one large package and a few feature sub-packages. Nothing showed which class was a rule and which was a detail, and nothing stopped a rule from calling a database class directly.

## 2. Decision

`portfolio-service`, `market-data-service` and `insight-service` use this layout:

```
com.wealth.<service>
├── domain                 business rules and values, plain Java
├── application
│   ├── port.in            what the service offers
│   ├── port.out           what the service needs from outside
│   └── service            the use cases, which implement port.in
├── adapter
│   ├── in                 web, messaging, job: they call port.in
│   └── out                persistence, kafka, redis, yahoo, ai, fx: they implement port.out
└── config                 wires the parts together
```

`HexagonalArchitectureTest`, an ArchUnit test, fails the build when a layer uses something it must not. `market-data-service` has all its ports and that test. `insight-service` and `portfolio-service` get theirs in one pull request each. Until then their layout is only a convention: they have a few outbound ports (`AiInsightService`, `AssetResolutionClient`, `FxRateProvider`), but no inbound ones, and several use cases still call database and Redis classes directly.

## 3. Why

**Why hexagonal?** The rules can be read and tested without Spring, a database or Kafka. A provider can change without touching them: `insight-service` already switches between Azure OpenAI, Bedrock and a mock behind one port.

**Why is `api-gateway` different?** It has no business domain. It authenticates, limits, filters and routes. It is grouped by feature (`auth`, `security`, `ratelimit`, `presence`, `demo`), because empty `domain` and `port` packages would explain nothing.

**Why do JPA entities stay in `adapter.out.persistence`?** Their shape follows the tables, and Hibernate needs them mutable. The ports will hand plain records to the application layer, so no lazy loading or accidental update can leak into a rule. The cost is some mapping code.

**Why may `application` use `@Service` and `@Transactional`?** A use case decides what belongs in one transaction. Hiding that behind a home-made interface would add code and make it harder to see. The ArchUnit test allows only a short list of Spring packages. Web, data, Kafka and Redis classes are not on it.

**Why do ports use the shared `PriceUpdatedEvent`?** It is the published contract between the services, it lives in `common-dto`, and it is plain Java. A private copy in each service would be mapped field by field for no benefit. A shared class does tie the services to one version of it, so contract tests pin the message format: `PriceUpdatedEventProducerWireContractTest` and `PriceUpdatedEventBackCompatTest`.

**Why is the repair job exempt?** `MarketDataRepairJobRunner` is a one-off, manually started job that fixes one stored ticker. It calls the MongoDB repair class directly, because its safety checks are MongoDB operations. The ArchUnit test names it as the single exception, so another class cannot use the same shortcut.

## 4. Consequences

- A reader can find the business rules, the use cases and the technology by package name.
- There are more, smaller files, and some mapping between entities and records.
- `AssetPrice` documents saved before the move carry the old class name. `AssetPriceLegacyClassNameIT` proves they still load.

## 5. Options considered

| Option | Why not |
|---|---|
| Keep flat packages | The structure stays invisible and nothing enforces it |
| Layers by type (`controller`, `service`, `repository`) | Shows the technology, but still lets a rule depend on the database |
| One Gradle module per layer | The compiler would enforce it, but with three times as many modules for services of this size. ArchUnit gives similar protection, at test time |
