# Current demo operations and restart guidance

**Owner approval required before operational execution:** endpoint/browser traffic, account
creation or mutation, secret/cloud/database access, dispatch, deploy, repair, rollback and
cleanup need their applicable bounded approval. Documentation publication and merge also remain
separate decisions. This guide grants no new authority and revives no historical approval.

**Reconciliation date:** 2026-09-28 UTC. The restart kit is filed through #335 at `66e5064f`;
its clean-clone checks ran from `main@59af233e` (PR #336), and their independently reviewed status
is filed through `main@1aa129af` (PR #337), following the earlier operational reconciliation at
`main@d515aa5b`. This is a source/accepted-evidence guide, not a fresh cloud inventory. Start with the [runbook index](README.md); use the
[demo preparation plan](../plans/ASSET_PICKER_DEMO_PREPARATION_PLAN.md) as the status dashboard.
"Production" in resource/workflow names denotes this project's deployed **portfolio-demo
environment**, not an assumption of real customers or a commercial production SLA.

## 1. Accepted baseline and evidence limits

The dashboard records the #320 fixed build `brJCAsidY8FAIgtIzNtSo`, the final-build rehearsal,
targeted #3–#6 checks, and the post-#320 multi-user suite as distinct evidence. The suite verdict
is `PASS_WITH_EXPECTED_DEFECTS`, not clean PASS. Frontend identity was observed live; backend
identity rests on pinned deploy artifacts and the run-time GitHub later-deploy check, not a new
Azure revision read. Do not substitute an old runbook revision or `SERVICE_VERSION` label alone.

Technical evidence is complete within the accepted desktop-demo scope. No further full suite
or rehearsal is required merely to file documentation. A material new code/configuration or
deployment change requires reassessing the affected evidence before reusing acceptance.

The A4 and post-#320 temporary users were cleaned up; those roles are not reusable demo logins.
Do not invent replacement accounts or rerun old signup/cleanup scripts without new authority.
Cleanup query/count and login-proof limitations remain as recorded in the dashboard.

## 2. Demo startup and account safety

1. Use the repository [operator guide](DEMO_OPERATOR.md) and [preserved kit](../../scripts/demo/README.md),
   with its source hashes and offline checks. The helpers are unchanged; the reconciled guide
   is a not-live-rehearsed rewrite with review corrections cleared at `0ad791ae`. The kit is
   durable in `main` through #335 at `66e5064f`, and its bounded full-clone verification is
   recorded in the [handoff](PROJECT_FREEZE_HANDOFF.md). Stop if required files/checks are
   missing; do not fall back to a workstation-specific historical path.
2. Confirm the approved target/build/account and that no other session or E2E workflow uses
   the account during the walkthrough. Resolve credentials through approved private inputs;
   never copy passwords, JWTs or raw authenticated responses into published evidence.
3. Under the applicable live approval, run the reviewed warm-up. Wait for its `GO` and retain
   its default keep-alive throughout the demo (45 minutes after GO). Its readiness window is
   bounded; `NOT READY` or a build/account mismatch is a stop, not permission to raise replicas.
4. Before any edit, capture the signed-in baseline and satisfy the operator script's exact
   account/portfolio/holdings/version checks. A failed baseline stops before save. Undo the
   approved edit by the script's exact reverse operation and verify the end state; a restore
   mismatch needs a separate recovery decision, not an improvised reset.
5. Keep the known reset-control UX defect, post-logout token lifetime and chat fallback visible.
   Chat can be slow and can return a fallback or cached result. A source label without the raw
   response does not prove that a particular request called Azure OpenAI.

A prior warm-up is not perpetual readiness. The observed ~60-second cold price loads and the
2.7-second warm Edit Holdings appearance are historical comparisons, not present availability
guarantees. HTTP wakes can activate Kafka consumers/advance offsets; chat can invoke a paid
model and cache an answer. These sessions are not "read-only" merely because holdings are unchanged.

There is no arbitrary calendar deadline or fixed appointment imposed by this guide. For tests
requiring stable prices/FX, use a bounded window without overlapping data refresh. Terraform
source schedules the market Job at `0 8 * * *` (08:00 UTC); the portfolio FX cache eviction
uses `fx.refresh-cron`, explicitly set to 06:00 by the Azure profile, with no explicit annotation
timezone. Confirm runtime timezone and whether the service is running before treating it as an
observed 06:00 UTC event.
Neither schedule is proof that today's refresh succeeded. Starting a Job is an operation separate
from Terraform provisioning and requires its own approval.

## 3. Deploy versus Terraform — do not interchange them

Source contracts: [deployment dispatcher](../../.github/workflows/deploy.yml),
[dispatch validator](../../.github/workflows/scripts/validate_deploy_dispatch.py),
[Terraform workflow](../../.github/workflows/terraform-azure.yml), and
[Terraform validator](../../infrastructure/terraform/azure/scripts/validate_dispatch.py).

| Operation | Required preparation and boundary |
|---|---|
| Application deploy | Dispatch `deploy.yml` on `main` with the reviewed full `expected_main_sha` and an explicit mode. `full` accepts no services/digest; `scoped` needs the selected services; `digest` currently accepts the portfolio repository only; `frontend-only` accepts no services/digest. The dispatcher has a production approval gate. The Azure deploy files are reusable workflows, not direct dispatch entry points. |
| Structural Terraform plan | PR-triggered or `action=plan`; uses a local-backend override, still authenticates to Azure, and cannot preview the actual live-state delta. |
| Live-state Terraform preview | Separately authorized `action=remote-plan` on `main`; exact reviewed SHA, four-service `deployed_image_tags_json`, selected profile and any required portfolio digest. It reads the real backend; it does not apply. |
| Terraform apply | Separate authorized `action=apply` on `main`, same identity discipline and production Environment gate. It regenerates a plan and runs guards; it does not consume the earlier preview artifact. A merge alone does not apply infrastructure. |
| Refresh Job start | Separately authorized execution of the existing Azure Job, not a Terraform apply and not a replay of Spec A 9.10's historical controlled template. |

Prepare these inputs in the reviewed automation/packet from authorized source/artifact/cloud
reads; do not ask the owner to reconstruct old SHAs or copy one main SHA into every image tag.
`deployed_image_tags_json` must have exactly the four service keys with canonical lowercase
40-hex tags. Tags, resolved digests and live revision identity are distinct; stop if they disagree.
Never use `latest`, seed-image bootstrap, Job replacement, an arbitrary feature ref or a direct
environment overwrite to get around a failed gate. Scoped profiles require the recovery flags
false. A `standard` profile does not by itself prove a one-resource-only change.

## 4. Diagnostics, cost and repair

- Follow [observability](OBSERVABILITY.md) for bounded, authorized queries, manual allowance
  audits and kill-switch preparation. Source caps/budget are not a guaranteed bill ceiling;
  there is no automated audit here, and project inactivity does not prove zero Azure spend.
- Public source-approved health paths are `/actuator/health`, `/api/portfolio/health`,
  `/api/market/health` and `/api/insights/health`. Require the selected packet's readiness proof;
  `401`/`403`, empty query output or wake-only traces are not a successful downstream smoke test.
- Mongo repairs, Kafka offset resets, seed/reset operations, chart-history deletion, cache
  deletion and account cleanup are not routine diagnostics. Each needs a current reviewed scope,
  explicit targets, writer/consumer non-interference, preview/backup where applicable and verification.
- Preserve canonical keys/leases/archives and accepted evidence on failure. Do not reuse
  `MM.NS` repair state or historical accounts as a generic cleanup template.

### Parked price events

An event that Kafka can never accept is parked in the MongoDB collection `outbox_events`. Only the
refresh run that parks it exits 1; later runs succeed, so look for parked events after such a run.
These commands touch the live database and need approval like any other database access:

```javascript
db.outbox_events.find({ status: "PARKED" }, { key: 1, error: 1, createdAt: 1 })
// After the cause is fixed, let the next relay run send it again:
db.outbox_events.updateOne({ _id: ObjectId("<id>"), status: "PARKED" }, { $set: { status: "PENDING" }, $unset: { error: "" } })
```

### Dead letters of insight-service

An event that `insight-service` cannot process goes to the topic `market-prices.insight.DLT`, and the service
logs an error with `[INSIGHT-DLQ]`. No program reads this topic. The headers name the original topic, partition
and offset, and the error. Reading it needs approval like any other access to the live Kafka (command for the Kafka 4.2 tools or later):

```bash
kafka-console-consumer --bootstrap-server <host:port> --command-config <client.properties> \
  --topic market-prices.insight.DLT --from-beginning \
  --formatter-property print.key=true --formatter-property print.headers=true
```

There is no replay. The next daily refresh sends a new price for each ticker.

The service creates the topic when it starts. If its log then shows `Could not configure topics`, restart it once
Kafka can be reached. Without the topic, a failed event blocks the events behind it.

## 5. Rollback and future candidate reliance

Historical R-A/R-B rollback commands are not today's safe recovery instructions. The
[Task 7.11 record](B1_R_C_TASK_7_11_WRITER_CONVERGENCE_FLOOR.md) records a minimum R-B3r floor
and warns that Single mode purged an old revision. A revision name cannot be reused merely
because its digest once served. Preserve that floor and reassess later migrations, API/UI contracts,
desired state and image availability before a separately approved rollback and serving proof.

Before a new B1 source-envelope reliance or `VERSION` change, resolve the
[VERSION membership gap](../todos/backlog/b1-candidate-envelope-product-version-root/README.md),
re-attest affected inputs and obtain independent review. Old GC.5/writer proofs are cut-bound;
they are not automatic acceptance for later source or newly reachable delete/writer paths.

## 6. Freeze and later restart

Use the [Git-only freeze/restart handoff](PROJECT_FREEZE_HANDOFF.md) for the preserved artifacts,
historical serving basis, and recorded retained-resource and maintenance decisions. Before parking
the project, file the reviewed roadmap/runbook/backlog reconciliation and every required
operator/warm-up script, safe configuration template, decision and restart instruction in Git
through reviewed, owner-authorized PRs merged into `main`. **Owner direction, 2026-09-27 UTC:
restart must rely on merged Git, not loose worktree documents, unpublished branches, chat history
or agent memory.** Anything not merged is expendable and must not be a required restart
dependency. Keep secrets/raw sensitive evidence out of Git; file needed sanitized evidence
summaries and their limitations. A private-path inventory is not a substitute for filing. The
[handoff](PROJECT_FREEZE_HANDOFF.md) records the bounded clean-clone verification of the required
non-secret artifacts and links; it does not establish live readiness. The LinkedIn, resume, PPT
and video package is complete and reviewed.

This is a one-person pilot project: the project owner is the sole maintenance and cost owner.
Perform the manual observability/allowance review at intervals no greater than 31 days and retain
each microservice at `min_replicas = 0`; do not assume "frozen" suspends Jobs/resources.
No shutdown, rotation, schedule change, cleanup or recurring automation is authorized here.

On restart: read the dashboard and backlog first; refresh Git state and inspect source/workflow
drift; use the merged scripts/runbooks and re-establish credentials through approved secure
sources without assuming an old local secret file survives; obtain authority for any needed live
refresh. Classify historical acceptance versus current evidence before executing a
new packet. Do not recreate closed/superseded backlog work from old runbook prose.

Private A4 `pw-output/` retains its agreed after-demo cleanup disposition. The post-#320 run's
`pw-output/` has no deletion decision yet. Evidence/worktree cleanup requires inventory and
specific authority; neither this reconciliation nor a docs merge deletes anything.
