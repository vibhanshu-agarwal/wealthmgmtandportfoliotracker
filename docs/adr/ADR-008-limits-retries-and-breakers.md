# ADR 008: Time limits, retries and circuit breakers

**Status:** Accepted  
**Date:** 2026-12-24  
**Decider:** Vibhanshu Agarwal (Principal Architect)

## 1. Context

Three services outside this system can be slow or down: Yahoo Finance (prices), open.er-api.com (exchange rates) and Azure OpenAI (answers and sentiment). The calls had different gaps:

- The retry for Yahoo was configured but never ran, and one failed batch threw away all others.
- The exchange-rate call had no limit for the answer and ran inside a database transaction. A slow rate service could therefore use up the database connections.
- The OpenAI client used its defaults: 60 seconds for each try, and up to three more tries. The gateway gives up after 55 seconds.

## 2. Decision

Each call gets the protection that fits who is waiting for it.

| Call | Who waits | Time limit | Tries | Circuit breaker | If it fails |
|---|---|---|---|---|---|
| Yahoo, one batch of 50 tickers | Nobody: a daily job | 5 s to connect, 5 s without data | 3, after 5 and 10 s | No | The stored prices stay. The other batches are saved, and the job reports the failure |
| Exchange rates | A user | 2 s to connect, 3 s for the whole answer | 1 | Opens after 3 failures in a row, for 60 s | Rates up to 24 hours old. Without any, totals are marked as partial |
| Azure OpenAI | A user | 10 s | 1 | Opens when half of the recent calls failed, for 60 s. It looks at the last 10 and starts to judge after 5 | An answer without the model |
| Kafka, sending a price event | Nobody: the relay | 10 s to reach Kafka (up to 40 s for the first event of a run), 30 s for delivery | Next relay run | No | The event stays in the outbox ([ADR-007](ADR-007-transactional-outbox.md)) |

The Yahoo retry and both breakers use [Resilience4j](https://resilience4j.readme.io/), called from code and not through annotations. The time limits are settings of each client.

## 3. Why

**Why does a user never wait for a second try?** Two tries double the longest wait, and there is something useful to show at once: older rates, or an answer without the model. The next request tries again anyway.

**Why does Yahoo have no breaker?** A breaker protects many callers from a service that is known to be down. In Azure, Yahoo is called once a day by one job, so there is nobody to protect. A retry is the better tool: the job may take ten minutes, so it can wait for a short failure to pass.

**Which errors are retried or counted?** For Yahoo and OpenAI, only those that can pass: no connection, no answer in time, too many requests (429) and server errors (5xx). A "bad request" would fail again in the same way, and it says nothing about the health of the service. The exchange-rate breaker counts every failed fetch. It always sends the same request, so any failure means that there are no rates.

**Why do the two breakers have different rules?** Several questions can reach OpenAI within a minute, and a single failure is normal, so the share of failed calls is what counts. Exchange rates are fetched about once an hour while the service works. In a window of ten calls, successes from hours ago would keep the breaker closed for five failed fetches. Three failures in a row show an outage sooner.

**Why retry a batch and not the whole refresh?** Yahoo limits how often it is asked. Repeating only what failed keeps the number of requests low.

**Why are there no annotations?** `@Retry` works only through a Spring proxy with AspectJ, and nothing warns when that is missing. This is how the old retry could do nothing without anyone noticing. A call in code cannot be skipped in this way.

**Why are exchange rates fetched before the transaction?** While a transaction is open it holds one of a few database connections. No call to another service may happen in that time.

## 4. Consequences

- After a cold start the first request has no saved rates yet and waits up to 3 seconds for them. In Azure this happens often, because the services sleep when nobody uses them.
- The rate service publishes once a day, so in the worst case a rate is nearly two days old.
- An OpenAI answer that would take longer than 10 seconds is lost, and the user gets the answer without the model.
- The breakers count per instance. Each new instance has to find out by itself that a service is down.
- The token for Azure OpenAI comes from Microsoft Entra ID. That call is not covered by the 10 seconds.
- The Bedrock adapters of the parked AWS path have neither the 10 seconds nor the breaker.

These tests start a service that stalls or fails, and prove the limits:
[`YahooRetryTest`](../../market-data-service/src/test/java/com/wealth/market/adapter/out/yahoo/YahooRetryTest.java),
[`SlowRateServiceIT`](../../portfolio-service/src/test/java/com/wealth/portfolio/adapter/out/fx/SlowRateServiceIT.java) and
[`AzureOpenAiFailureIT`](../../insight-service/src/test/java/com/wealth/insight/adapter/out/ai/AzureOpenAiFailureIT.java).

## 5. Options considered

| Option | Why not |
|---|---|
| The same policy for every call | Simple to explain, but wrong for either the user or the job |
| Add AspectJ and keep `@Retry` | It would work, but it can silently stop working again |
| Spring Framework's own `@Retryable` | It has no circuit breaker, so the project would use two libraries for one topic |
| A service mesh | It could add limits outside the code, but not the fallbacks. It is a large system to run for four services |
