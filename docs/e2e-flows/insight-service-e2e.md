# Insight Service End-to-End Flow

**Source audit:** 2026-09-26 UTC against `main@8aa4035b`. This is source reconciliation, not
a fresh Azure OpenAI call, cache read or endpoint test. The
[demo dashboard](../plans/ASSET_PICKER_DEMO_PREPARATION_PLAN.md) retains accepted evidence and
unverified edges, including natural-language resolution and broader model-text reliability.

**Merged/deployed security-remediation follow-up:** commits `435f61c6` and `35779e2e` remove the unused
advisor endpoint through [#329](https://github.com/vibhanshu-agarwal/wealthmgmtandportfoliotracker/pull/329)
at `6a82f3da` (2026-09-26 20:49:07 UTC). The merge tree equals the reviewed head. Scoped deploy
36285996570, attempt 1, succeeded at that commit on 2026-09-27 UTC; saved workflow artifacts bind
insight revision `--0000082` / digest `aa1e9e3c…`. One owner-run Gate D returned `REMOVED`, exit 0,
with summary smoke check passing and matching before/after deploy bindings. The route-removal item
is CLOSED, based on saved workflow logs and Claude's terminal transcription, not a fresh Azure read
or live request by this audit. The baseline path below is finding context,
not a route present in current main.

**Current-source follow-up — 2026-09-27 UTC:** #332 (`bd1c325f`) removes the unused advisor
implementation/adapters/tests; #331 (`d439d3a2`) delivers header regression proof. This guide is
reconciled against merged source at `bd1c325f`. The cleanup has not been deployed by a recorded
GitHub workflow; the previous route-removal deployment remains the operational evidence basis.

## 1. Browser entry and distinct requests

The AI Insights page combines `MarketSummaryGrid` and `ChatInterface`.
[useInsights](../../frontend/src/lib/hooks/useInsights.ts) and
[insights.ts](../../frontend/src/lib/api/insights.ts) call the static frontend's configured gateway
origin. There is no Next.js server proxy. The gateway routes `/api/insights/**` and `/api/chat/**`
to `INSIGHT_SERVICE_URL`: base localhost:8083, Compose `insight-service:8083`, or Azure internal
`http://insight-service` (ingress forwards to port 8080). JWT and rate-limit rules are in the
[gateway flow](api-gateway-service-e2e.md).

[InsightController](../../insight-service/src/main/java/com/wealth/insight/adapter/in/web/InsightController.java)
and [ChatController](../../insight-service/src/main/java/com/wealth/insight/adapter/in/web/ChatController.java)
serve different pipelines:

| Method / path | Behavior |
|---|---|
| `GET /api/insights/market-summary` | Redis-backed bulk price/trend map with catalog quote currency; **no per-ticker AI sentiment calls** |
| `GET /api/insights/market-summary/{ticker}` | One stored ticker summary plus sentiment from the active adapter; no price yields 404; adapter unavailability leaves sentiment absent |
| `POST /api/chat` | Stateless asset-resolution turn, then stored facts and optional sentiment |
| `GET /api/insights/{userId}/analyze` | Audited-baseline advisor path; removed through #329, with no alias; scoped-deployed and own-ID probe `REMOVED`; source/regression support route-wide absence |
| `GET /api/insights/health` | Public service-UP handler, not a successful model or Redis acceptance test |

The bulk cards' “Sentiment Unavailable” is expected when that endpoint supplies no sentiment;
it is not, by itself, evidence that Azure OpenAI failed.

## 2. Redis market projection, not live Yahoo fetch

[InsightEventListener](../../insight-service/src/main/java/com/wealth/insight/adapter/in/messaging/InsightEventListener.java)
consumes Kafka `market-prices`.
[RedisPriceWindowStore](../../insight-service/src/main/java/com/wealth/insight/adapter/out/redis/RedisPriceWindowStore.java)
maintains:

| Redis key | Purpose |
|---|---|
| `market:latest:{ticker}` | Price of the newest observation |
| `market:obs:{ticker}` | Sorted set of observation timestamp identities, capped at 10 |
| `market:obs:price:{ticker}` | Hash mapping those timestamps to price strings |
| `market:tracked-tickers` | Sorted set scored by the time of the newest **observation**, used for bulk inclusion |
| `market:history:{ticker}` | Legacy last-10-price list retained for compatibility |

Observation identity is the ticker plus millisecond-truncated `observedAt`, not the price.
A new timestamp at the same price is distinct. Kafka may deliver an event twice or late, so
[record-price.lua](../../insight-service/src/main/resources/redis/record-price.lua) writes all keys in
one step: a repeated event changes nothing, and a late one fills the window without replacing a newer
price. An undated event counts only while the ticker has no dated observation. An event dated in the
future by mistake stays the newest until that time has passed.

An event that cannot be processed does not stop the others
([InsightKafkaConfig](../../insight-service/src/main/java/com/wealth/insight/adapter/in/messaging/InsightKafkaConfig.java)):

- An unreadable event, or one without a ticker or a positive price, goes to the dead-letter topic
  `market-prices.insight.DLT` at once.
- After any other error there are three more tries, 1, 2 and 4 seconds apart. Then the event goes to the same topic.
- If Redis does not answer, the event itself is fine. It waits, with the events behind it in the same partition,
  and is tried again until Redis is back. The pause between two tries grows to 30 seconds.
- If Redis answers with an error, for example because a request limit is used up, that counts as "any other error".

Trend requires at least two distinct observations and usable prices. It is first-to-last change
over the stored window (at most 10 prices), **not a 24-hour return**. Legacy-only history has no
distinct-observation guarantee and yields null trend. The cards label the actual window.

Bulk summaries leave out tickers whose newest observation is older than 50 hours, the portfolio's
rule for stale prices; old entries are also pruned on writes. A direct
single-ticker read is not subject to the same bulk inclusion filter. Separate Mongo/PostgreSQL/
Redis views can lag each other; no browser request refreshes Yahoo data.

## 3. Stateless chat resolution and response building

The request is `{message, ticker?}`; the response is
`{response, sentimentSource}`.
[ChatResolutionService](../../insight-service/src/main/java/com/wealth/insight/application/service/ChatResolutionService.java)
uses:

1. Optional explicit ticker normalization and catalog validation.
2. Deterministic token normalization, comparison guard and discovery shortcuts.
3. When needed, an `AssetResolutionClient` model call; proposed symbols are checked against
   the catalog. Invented symbols are not accepted as facts.
4. On resolution-model failure, deterministic exact/catalog-derived forms only; arbitrary
   names do not become guessed tickers. Ambiguity leads to clarification.
5. [ChatResponseBuilder](../../insight-service/src/main/java/com/wealth/insight/application/service/ChatResponseBuilder.java)
   handles resolved/no-data, clarification, discovery, comparison redirect and greeting outcomes.

A resolved turn gets numeric price/trend facts from Redis. Currency comes from the catalog;
FOREX is presented with pair context, not an indiscriminate dollar prefix. The model contributes
sentiment prose, not the structured numeric fact fields. The service remains one-asset-at-a-time;
comparison requests redirect rather than performing comparative FA/TA.

The pipeline can make a resolution call **and** a separate sentiment call; deterministic resolution
or cached sentiment can avoid those calls. Browser transcript display does not mean the backend
has conversation memory, portfolio context or a multi-turn reasoning session.

## 4. Adapter attribution, caching and failures

The sentiment adapters and asset resolver do **not** have identical profile coverage:

| Profile selection | Sentiment | Asset-resolution client |
|---|---|---|
| Neither `bedrock` nor `azure-ai` | Deterministic local/CI adapters, no cloud LLM | Mock resolver returning `UNKNOWN` |
| `azure-ai` | Azure OpenAI adapters, Managed Identity/Entra configured in the demo stack | Azure OpenAI resolver |
| `bedrock`, without `azure-ai` | Retained AWS Bedrock adapters | Mock resolver returning `UNKNOWN`, not a Bedrock resolver |

[MockAssetResolutionClient](../../insight-service/src/main/java/com/wealth/insight/adapter/out/ai/MockAssetResolutionClient.java)
is selected by `!azure-ai`. Deterministic ticker/catalog preflight still works in local/Bedrock
profiles; name questions needing the model resolver end in clarification rather than guessed
tickers. Enabling or changing provider profiles is not part of this audit.

[AzureOpenAiInsightService](../../insight-service/src/main/java/com/wealth/insight/adapter/out/ai/AzureOpenAiInsightService.java)
caches sentiment under a provider-qualified key such as `AZURE_OPENAI:{ticker}`.
[CacheConfig](../../insight-service/src/main/java/com/wealth/insight/adapter/out/redis/CacheConfig.java)
sets sentiment TTL to 60 minutes. The former portfolio-analysis cache retains a 30-minute TTL
only for the internal seeder's eviction contract; the advisor writer is removed in current source.
Its retirement and dependent E2E setup are separate open work. Cache-abstraction
errors are treated as misses; this does not make the underlying Redis market-data reads immune
to failure. A miss can incur model latency and cost.

[SentimentSource](../../insight-service/src/main/java/com/wealth/insight/domain/SentimentSource.java)
declares `AZURE_OPENAI`, `BEDROCK` or `RULE_BASED`; responses without sentiment have null source.
The UI renders source wording from this field rather than guessing from prose. It attributes
the sentiment implementation, **not** the asset resolver. An Azure-labelled response may be
cached; it does not prove this request invoked the model or that its prose is correct.

Resolution fallback and sentiment unavailability are distinct: in the Azure sentiment adapter,
provider failure raises `AdvisorUnavailableException`; the response builder keeps stored facts
and adds an unavailable note. It does not silently switch the Azure adapter to the rule-based
profile. Rule-based source denotes the deterministic adapter.

A call to Azure OpenAI may take 10 seconds, and there is no second attempt. Fetching the token of the managed
identity is not part of the 10 seconds. The resolver and the sentiment adapter share one
[circuit breaker](../../insight-service/src/main/java/com/wealth/insight/adapter/out/ai/AzureOpenAiCircuitBreaker.java):
when half of the last ten calls failed (it starts to count at five calls), the service makes no call for
60 seconds and answers as after any failed call. Timeouts, connection errors, status 429 and server errors count as
failures. The Bedrock adapters have neither the limit nor the breaker.

## 5. Separate portfolio advisor path and limits

At the audited baseline, the former `InsightService` (deleted by #332) called
`GET /api/portfolio` at its configured portfolio-service URL, setting `X-User-Id` from the
`/{userId}/analyze` path argument, and delegated the first returned portfolio to `InsightAdvisor`.
It did not feed that result into `POST /api/chat`.

This was a source-confirmed **cross-user authorization flaw (IDOR)**: the gateway required a valid
login, including the restricted showcase login, but this path never compared its target ID with
the gateway-authenticated subject. A caller knowing another user's ID could request that user's
derived risk score, concentration warnings and rebalancing suggestions when dependencies worked;
the response/error path could also disclose portfolio existence. Random UUIDs are not authorization.
The [finding](../todos/backlog/portfolio-advisor-cross-user-authorization/README.md) is CLOSED by
the later route-removal merge/deploy/probe evidence, not by the earlier portfolio-isolation suite
or a decision to accept the flaw as harmless.

Historical reachability was environment-dependent: Azure source omitted `PORTFOLIO_SERVICE_URL`,
while the old application default was `http://localhost:8081`; failure was expected absent an
override, not live-verified or an authorization control. Compose and parked AWS still carry inert
URL settings, but #332 deletes the consuming application property and advisor client. Removing
those settings is separate open cleanup. Any future advisor must derive the authenticated subject.
No live exploit or configuration change was performed by this documentation audit.

The #329 removal deleted the controller route and its `InsightService` injection, initially
retaining analysis code; #332 subsequently deletes that implementation and its adapters. The recording
portfolio-stub regression is RED before removal and GREEN on `35779e2e`; four re-exposure mutants
are reported caught. Codex inspected source and saved evidence, without rerunning Java tests.
See the linked backlog for counts, proof limits and delivery gates. Publication, merge and scoped
deployment and one owner-run live probe are complete. The item is CLOSED within route-removal scope.
The probe named only its own ID; route-wide absence also relies on the reviewed mapping removal and
regression. The saved bindings cannot exclude out-of-band Azure changes. Advisor cleanup is
complete in source, not deployed; its redesigned `AdvisorAnalyzeRemovalIT` checks HTTP mappings
and declared-client fields under the recorded structural limits, not the old portfolio-stub trace.
Header proof is CLOSED through #331. Active-path cloud-smoke replacements and the settings/cache
follow-ups remain OPEN; no chat/model reliability proof follows.

Formal per-user Sharpe/Sortino metrics, richer FA/TA conversation and exploratory analysis are
[deferred v5 requests](../../roadmap_enhancements_v5.md). The removed advisor was not acceptance
of those capabilities; the name resolver is not proof of all natural-language/model edges.

## 6. Request and event flow

```mermaid
flowchart TD
    B[AI Insights browser] --> G[Gateway]
    G --> S[Bulk summary: no AI calls]
    G --> C[Chat resolution]
    G --> T[Single ticker summary]
    S --> R[(Redis market facts)]
    C --> V[Catalog validation and response builder]
    V --> R
    V --> A[Optional sentiment adapter / cache]
    T --> R
    T --> A
    C -.-> L[Optional asset-resolution model call]
    A -.-> O[Azure OpenAI or retained Bedrock adapter]
    K[Kafka market-prices] --> E[Insight event listener]
    E --> R
    G -. historical only .-> P[Historical advisor endpoint - removed, deployed, own-ID probe REMOVED]
    P -. historical only .-> H[Portfolio-service holdings then InsightAdvisor]
```

## 7. Deployment and evidence boundary

Azure profiles are `prod,azure,azure-ai`, with internal ingress and scale-to-zero. Terraform
configures Azure OpenAI access for the managed identity plus Aiven Kafka and Upstash Redis.
Internal ACA reachability is not limited to the gateway alone: authorized peer services and Jobs
share the environment. The retained Lambda/Bedrock path is not newly cloud-verified.

Use [current operations](../runbooks/CURRENT_OPERATIONS.md) for bounded warm-up and cold-start
handling. Warming does not eliminate model latency. Live chat tests can call billable providers
and populate caches; none were run or authorized by this docs audit. In the accepted targeted
check the raw response was not captured, so recorded label/number observations do not establish
a fresh model invocation.
