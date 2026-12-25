# Market Data Service End-to-End Flow

**Source audit:** 2026-09-26 UTC against `main@8aa4035b`. These are source/configuration facts,
not fresh provider, database or cloud verification. Accepted live evidence and unresolved
limitations are in the [demo dashboard](../plans/ASSET_PICKER_DEMO_PREPARATION_PLAN.md).

## 1. Browser reads stored prices

The Portfolio and Market Data views use
[portfolio.ts](../../frontend/src/lib/api/portfolio.ts); Edit Holdings uses
[useDraftPrices](../../frontend/src/lib/hooks/useDraftPrices.ts) for tickers in the draft.
`usePortfolio` combines the caller's portfolio with stored market-price reads; it does not ask
Yahoo for a fresh quote on page load.

`loadMarketPrices` deduplicates and splits requested tickers into **25-ticker batches**, fetches
them concurrently and merges successful responses. A failed batch degrades to unavailable
prices without logging the user out. This frontend batch size is not the server's request cap.

[apiPath](../../frontend/src/lib/config/api.ts) supplies the configured gateway origin.
Static export has no Next.js proxy. Azure uses the `api.` domain; local configuration targets
port 8080. The gateway routes `/api/market/**` to `MARKET_DATA_SERVICE_URL`: base JVM default
`http://localhost:8082`, Compose `http://market-data-service:8082`, Azure internal
`http://market-data-service`. See the [gateway flow](api-gateway-service-e2e.md) for auth,
identity, public health exceptions and the read-only-account write rules.

## 2. HTTP contract

[MarketPriceController](../../market-data-service/src/main/java/com/wealth/market/adapter/in/web/MarketPriceController.java)
reads stored prices through the `GetPrices` port.

| Method / path | Current behavior |
|---|---|
| `GET /api/market/prices?tickers=...` | Up to 200 distinct, trimmed tickers; more returns 400. Each requested ticker gets a row, including explicit unavailable rows for missing data. |
| `GET /api/market/prices` (no filter) | Returns at most 100 stored documents; it is not a complete-catalog listing. |
| `POST /api/market/prices/{ticker}` | Present at audited baseline `8aa4035b`, removed through #327 (`9c733f6d`) with no replacement, deployed in run 36259687567. One owner-run Gate D probe returned 404/`REMOVED`, exit 0, with AAPL reads OK. The old handler persisted a JSON decimal and submitted an asynchronous Kafka send; a 200 did not prove broker acknowledgment. |
| `GET /api/market/health` | Public service-UP handler; not a Yahoo-price or Kafka-delivery acceptance test. |

**Audited-baseline authorization defect:** the public price POST had no operator role or internal-key check.
Ordinary signed-in accounts, including self-signups, are permitted; the gateway's read-only
filter blocks `ro=true` accounts only. The service's key filter covers `/api/internal/**`, not
this path. It altered shared data; no frontend page calls it. The now-CLOSED
[price-write finding](../todos/backlog/public-market-price-write-authorization/README.md) records
the source-wired Azure route, untested historical exploitability and separate removal/deploy/probe closure. Describing a historical manual write
here is not a claim that an application approval gate protects it.

**Merged, deployed and live-validated remediation:** independently reviewed commit `83607f5d`
removes that POST with no alias or replacement. Real Mongo/Kafka tests record refusal with unchanged
data/events, with a required control write and failing restored-endpoint mutant. It merged through
#327 (`9c733f6d`), scoped deploy 36259687567 and one owner-run Gate D `REMOVED`, exit 0. See the
finding for the saved-artifact evidence basis and limits. Optional historical-price audit Gate E
is skipped by owner decision on 2026-09-27 UTC, not performed; removal does not undo prior writes
or certify historical data. The rest of
this source audit retains its `8aa4035b` baseline.

[MarketPriceDto](../../market-data-service/src/main/java/com/wealth/market/adapter/in/web/MarketPriceDto.java)
includes nullable `currentPrice`, `quoteCurrency`, observation/reference timestamps
and nullable change fields. Missing requested tickers have null data fields, not a fabricated zero
price or a fabricated observation time. The change uses a stored previous reference;
`WITHIN_24H_WINDOW` versus `SINCE_PREVIOUS_SNAPSHOT` qualifies its age (18–36 hour window).
A previous snapshot is not necessarily an exact 24-hour market return.

## 3. Writes and propagation

[AssetPrice](../../market-data-service/src/main/java/com/wealth/market/domain/AssetPrice.java) is stored in
MongoDB's `market_prices` collection, keyed by ticker. It holds current price, quote currency,
update/observation time, and the prior reference price/time.

The use cases reach MongoDB through
[MongoPriceStore](../../market-data-service/src/main/java/com/wealth/market/adapter/out/persistence/MongoPriceStore.java)
and Kafka through
[KafkaPriceEventPublisher](../../market-data-service/src/main/java/com/wealth/market/adapter/out/kafka/KafkaPriceEventPublisher.java).
The one exception is the manually started repair job, which works on MongoDB directly.

Every price goes through
[PriceWriter](../../market-data-service/src/main/java/com/wealth/market/application/service/PriceWriter.java):
the refresh, the internal seeding and `MarketPriceService`. It rolls the prior observation into the
reference fields and saves the price together with
`PriceUpdatedEvent(ticker, newPrice, quoteCurrency, observedAt, previousReferencePrice,
previousReferenceAt)` in **one MongoDB transaction**. The event waits in the collection `outbox_events`.
A new observation can have the same price as the previous one and still gets an event.

[PriceEventRelay](../../market-data-service/src/main/java/com/wealth/market/application/service/PriceEventRelay.java)
sends the waiting events to Kafka topic `market-prices`, keyed by ticker and in their order, and marks
them as sent once Kafka has confirmed them. It runs at the end of each refresh, after seeding, and once
a minute in the web app. An outage leaves the events waiting for the next run. Delivery is
**at least once**, so a consumer can receive an event twice.
[ADR-007](../adr/ADR-007-transactional-outbox.md) explains the design.

Consumers maintain separate views:

- Portfolio-service projects latest prices/history into PostgreSQL for valuation.
- Insight-service writes Redis latest prices and observation windows for summaries/chat.

Propagation is asynchronous. MongoDB, PostgreSQL and Redis can disagree transiently; a successful
Mongo read alone does not prove downstream convergence. See the
[portfolio flow](portfolio-service-e2e.md) and [insight flow](insight-service-e2e.md).

## 4. Refresh: active catalog and provider-symbol mapping

[MarketDataRefreshService](../../market-data-service/src/main/java/com/wealth/market/application/service/MarketDataRefreshService.java)
takes the tracked set from the shared catalog's **ACTIVE** entries, not every MongoDB document.
The current catalog has 158 ACTIVE entries and two DEPRECATED entries. Catalog/provider symbols
may differ: the Yahoo lookup uses the configured `providerSymbol`, then maps results back to
the application's canonical ticker. Renaming a provider symbol does not rename a holding.

The [Yahoo client](../../market-data-service/src/main/java/com/wealth/market/adapter/out/yahoo/YahooFinanceExternalMarketDataClient.java)
fetches the prices in batches of 50, one after the other. A batch that fails for a
[temporary reason](../../market-data-service/src/main/java/com/wealth/market/adapter/out/yahoo/TemporaryYahooFailure.java)
(status 429 or 5xx, no connection, no complete answer in time) is tried up to three times, with waits of 5
and 10 seconds. If it still fails, its tickers keep their stored prices, and **the other batches are saved
and sent as usual**.

After the Mongo writes, the refresh relays all waiting events, including those of earlier runs and
also when Yahoo failed. The Job runner exits 1 if one of these is true:

- a batch failed at Yahoo,
- a price could not be saved,
- no price was updated at all,
- an event is still waiting or was parked.

What was saved stays saved, and the next run sends the rest. A ticker for which Yahoo has no price keeps its
old price; it is logged and counted, but does not fail the run. So exit 0 does not prove that every ticker
has a new price, or that the consumers have caught up. Azure's Job sets `replica_retry_limit=0` (no
Job-level retry).

For a previously absent ticker the refresh constructs `AssetPrice(ticker, null)` and does not
assign a quote currency. Its new Mongo document/event therefore has null `quoteCurrency`;
existing documents retain their currency. Catalog-derived currency in downstream views is not
evidence that the refresh populated this Mongo field.

### Azure: separate Container Apps Job

[Azure Terraform](../../infrastructure/terraform/azure/main.tf) defines
`market-data-refresh-job` with a **five-field `0 8 * * *` schedule (08:00 UTC)**.
It runs the market image with `prod,azure`, no web application, and
`MARKET_DATA_JOB_RUNNER_ENABLED=true`.
[MarketDataRefreshJobRunner](../../market-data-service/src/main/java/com/wealth/market/adapter/in/job/MarketDataRefreshJobRunner.java)
invokes one refresh, flushes available tracing, then exits.

The API Container App's [Azure profile](../../market-data-service/src/main/resources/application-azure.yml)
sets `market-data.refresh.enabled=false`; its retained Spring cron text is **inactive**.
The Job, not an in-app daily timer in a scale-to-zero API replica, is the Azure refresh path.

### Local / retained AWS

[MarketDataRefreshJob](../../market-data-service/src/main/java/com/wealth/market/adapter/in/job/MarketDataRefreshJob.java)
is the conditional Spring `@Scheduled` adapter, with hourly default cron when enabled.
The AWS overlay disables this adapter. Retaining AWS configuration does not establish a working
scheduled AWS refresh or authorize reactivation.

## 5. Seeding and startup: separate from real market observations

The separate manual-only Azure `market-data-repair-job` selects
[MarketDataRepairJobRunner](../../market-data-service/src/main/java/com/wealth/market/adapter/in/job/MarketDataRepairJobRunner.java)
for the fenced legacy `MM.NS` to `M&M.NS` Mongo repair. It enables repair, omits the refresh-runner
property, has one replica/completion, a 300-second timeout and no Job retry. It does not implement
automatic cold-start repair or grant authority to run it; source wiring is not a new repair result.

- [LocalMarketDataSeeder](../../market-data-service/src/main/java/com/wealth/market/adapter/in/job/LocalMarketDataSeeder.java)
  is `@Profile("local")` and checks `market.seed.enabled`; it reads the local fixture and
  backfills missing tickers through the price-write service.
- [MarketDataSeedService](../../market-data-service/src/main/java/com/wealth/market/application/service/MarketDataSeedService.java)
  is a conditional internal golden-state operation. It writes deterministic active-catalog
  prices and sends synthetic prior/current observations. These are **test data**, not Yahoo
  market history. The Azure overlay disables `market-data.seed.enabled`.
- The earlier guides named `BaselineSeeder` and `StartupHydrationService`. Neither class exists
  in this source tree; leftover configuration/comments do not implement automatic cold-start
  republishing. Do not rely on an API wake to rehydrate all projections.

Seed, manual override, repair and refresh dispatch are operational writes. This guide authorizes
none of them; use the separately reviewed [operations guidance](../runbooks/CURRENT_OPERATIONS.md).

## 6. Data-flow split

```mermaid
flowchart LR
    B[Browser] --> G[Gateway]
    G --> Q[Price controller: stored-data GET]
    Q --> M[(MongoDB market_prices, outbox_events)]
    J[Azure daily Job] --> F[Refresh: active catalog and provider symbols]
    Y[Yahoo provider] --> F
    F -->|price and event| M
    W[Local/internal write paths] -->|price and event| M
    M -->|outbox relay| K[Kafka market-prices]
    K --> P[Portfolio PostgreSQL projection]
    K --> I[Insight Redis projection]
```

## 7. Deployment and freshness boundary

Azure API profiles are `prod,azure`, with internal ingress and scale-to-zero; managed dependencies
are MongoDB Atlas and Aiven Kafka. A cold API replica delays reads; it does not trigger a fresh
provider price or establish consumer catch-up. The Mongo health configuration uses a database
ping, not complete business-flow verification.

Portfolio freshness uses its own configurable 50-hour default and observation time; the Redis bulk
summary uses the same 50 hours and the observation time too. Neither promises prices will
never exceed 24 hours old. The operator warm-up keeps services awake for a bounded demo session,
not indefinitely, and does not replace scheduled refresh.
