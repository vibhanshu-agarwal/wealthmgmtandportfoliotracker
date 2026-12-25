# Backlog status index

**Audited:** 2026-09-26 UTC against `main@d515aa5b295e1b780169358c712ae22ac71d8490`.
**Publication rule:** this audit is filed for the project freeze only when the PR carrying it
merges into `main`; an unmerged branch copy is a candidate. Push/PR and merge each require explicit
owner approval. This document grants neither. No code fix, workflow dispatch, secret access or
live operation was performed by this documentation reconciliation.

**Independent review:** Claude reviewed audit commit `196c9d0d` on 2026-09-26 UTC and accepted its
dispositions and evidence subject to one publication-wording fix, with two minor notes.
The follow-up addresses that wording, clarifies existing closure authority and simplifies
the E2E-audit scope note; Claude's review of `196c9d0d` does not itself review the follow-up commit.
Claude subsequently reviewed `196c9d0d..fe84a444` and confirmed that `fe84a444` clears the conditional acceptance.

**Source-review follow-up — 2026-09-26 UTC:** the E2E guide review against `main@8aa4035b`
added three then-OPEN findings: [advisor authorization](portfolio-advisor-cross-user-authorization/README.md),
[public price-write authorization](public-market-price-write-authorization/README.md) and
[header-spoofing regression proof](gateway-user-header-spoofing-regression-proof/README.md).
The original 30-item audit is filed through #324 (`6f1e5700`); its independent acceptance does not
cover this later addition. Claude accepted the documentation corrections now at `77559542`
and local-remediation status now at `7ea17252`; both reviews preceded the content-preserving
rebase onto #327. Claude accepted the later merge/deploy/probe-status range
`7ea17252..2af62b29` subject to citation/wording corrections, addressed by this follow-up.
The flow/architecture bundle and these additions are filed through #328 (`598bdf17`); Claude's
final review accepted `5ffdd305` after the citation/wording corrections. Publication of later
changes remains governed by the rule above.
The advisor route removal `35779e2e` (including fix `435f61c6`) is merged through
[#329](https://github.com/vibhanshu-agarwal/wealthmgmtandportfoliotracker/pull/329) at `6a82f3da`
(2026-09-26 20:49:07 UTC). Owner-authorized scoped deploy 36285996570, attempt 1, at that merge
succeeded on insight revision `--0000082` / digest `aa1e9e3c…` on 2026-09-27 UTC. One owner-run
Gate D at approximately 02:05 UTC returned `REMOVED`, exit 0, with the limited summary smoke check
passing (158 schema-valid entries). Saved before/after bindings agree on the run, attempt and
commit. Its route-removal item is CLOSED, not waived; retained advisor-code cleanup is now
merged through #332, not deployed.
Codex verified the identical merge tree and green PR checks. Its earlier source review inspected
saved test evidence, not a new Java run or live exploit. Deployment attribution rests on saved
workflow logs, not a new Azure read. Live behavior comes from Claude's terminal transcription of
the owner-run probe, not a new Codex request. The binding cannot exclude out-of-band Azure changes;
see the item for proof limits. This closure is filed through #330 (`e03d6cc4`).
Price-write removal at `83607f5d`, merged through #327 (`9c733f6d`), is CLOSED after scoped deploy
36259687567 and the owner-run Gate D result `REMOVED`, exit 0. Its gateway test partially covers
the separate header-proof item, now CLOSED by accepted proof delivered through #331.
Historical-data audit Gate E is NOT PERFORMED, skipped by owner decision on 2026-09-27 UTC;
closure certifies no past-data cleanliness.
No original 30-item audit disposition changes. Current totals are 33 directories: 11 fixed,
2 superseded, 20 open, after price-write/advisor-route closures and header-proof delivery.

**Accepted follow-ups, now merged — 2026-09-27 UTC:** the owner approved header tests first, then
retained advisor-code cleanup; both are implemented locally and accepted by Codex after Fable's
review and Claude's fixes. Header candidate `c647b6f0` has a verified fresh capture: 328 unit,
284 integration and 4 Wave 8 passes, no skips; all 74 XML hashes match. Cleanup candidate
`3638aec2` plus `52dd6e20` has 1,421 unit passes, 7 live-only skips and 40 integration passes.
Owner-approved #331 merged `c647b6f0` at `d439d3a2` (05:57:00 UTC); #332 merged `52dd6e20`
at `bd1c325f` (05:57:25 UTC). Codex verified merged heads/times and the exact combined tree.
The header item is CLOSED within its test-proof scope; advisor cleanup is complete in source,
not deployed. These are not new live proofs. Smoke replacements, leftover settings
and seed/cache retirement remain distinct open follow-ups in the advisor item. Gate E is skipped
by owner decision based on owner-reported use only by the owner and agents; the exact dated
decision is quoted in the [demo dashboard](../../plans/ASSET_PICKER_DEMO_PREPARATION_PLAN.md).
No audit was performed or historical-data integrity established. Documentation publication
and code/doc merges require approval.

This is a restart inventory, not a new implementation plan. The original 30 item directories were checked
against current source, tests, Git history and accepted repository evidence. Their READMEs retain
the findings and historical investigation; no backlog item or evidence file was deleted.
The [dated TODO list](../TODOS_2026-04-07.md) is a separate inventory of inline follow-ups;
its current disposition section governs its historical bullets. Duplicate references are not
additional implementations to perform.

## Status rules and totals

| Status | Count | Meaning |
|---|---:|---|
| CLOSED — fixed/completed | 12 | Delivered source or accepted completion evidence; includes deployed/live-validated price-write and advisor-route removals and the test-only header-proof delivery. Closure is limited to each item's scope/cut. |
| CLOSED — superseded | 2 | The architecture/premise was retired. Do not implement the old fix plan. |
| OPEN | 19 | The original 20 residual items, less narrow-width overflow (closed 2026-12-25). Includes deferred, parked, mitigated and partially delivered items. Advisor-cleanup follow-ups are subwork, not additional directories. |
| **Total directories** | **33** | Original audit of 30 plus three source-review additions. ROUND2/ROUND3 are historical documents inside one retired item, not additional items. |

Non-blocking, accepted-for-demo, not observed, and unverified are **not** synonyms for fixed.
Missing acceptance evidence leaves an item open with that precise residual; it does not mean
the delivered mechanism should be implemented again. Current cloud state was not queried.

## Closed — fixed/completed

| Item | Closure basis and retained boundary |
|---|---|
| [API Gateway custom-domain binding](api-gateway-custom-domain-binding/README.md) | Recovery PR #194, accepted three-caller evidence #197 and owner G5 close-out. This audit records the previously reserved backlog disposition; no new reachability proof. |
| [Docs-only CI fast path](ci-docs-only-fast-path/README.md) | PRs #198/#199, current fail-closed classifier/result matrix and 22 current classifier/wiring tests. Latest six-job probe limitation remains; no fresh branch-protection read. |
| [GC.5 governance review queue](gc5-governance-review-post-asset-picker-e2e/README.md) | Published Task 6 policy/checkpoint: zero findings and unverified coverage for bound release cut `8f1e8a36`. Not a new governance PASS for current main; VERSION-root gap stays open. |
| [Responsive dashboard sidebar](responsive-dashboard-sidebar/README.md) | PR #297; current responsive icon rail, accessible labels and tooltip. Does not close page-level narrow-width overflows. |
| [Sanitizer nested-zip cleanup race](sanitizer-nested-zip-cleanup-race/README.md) | `7f421e88` is on main; recursive scan is awaited before cleanup and regression remains. Historical validation, not a newly run sanitizer suite. |
| [Total-value hydration](total-value-e2e-hydration/README.md) | `c6fd8408` repaired missing standalone assets; frontend subsequently migrated to static export. Not whole-valuation verification. |
| [Total-value skeleton E2E](total-value-skeleton-e2e/README.md) | Same fixing commit and historical incident as hydration entry. Do not reimplement the obsolete NextAuth hypotheses. |
| [Overview / Market Data page implementation](ui-polish-overview-market-data/README.md) | `71273107`, completed ledger and current components/tests. Original placeholder pages are replaced; later currency/overflow gaps remain separate. |
| [Public market-price write authorization](public-market-price-write-authorization/README.md) | #327 (`9c733f6d`), scoped deploy 36259687567 and one owner-run Gate D `REMOVED`, exit 0, with AAPL reads OK. Historical-price integrity is not certified; optional Gate E is skipped by owner decision, not performed. |
| [Portfolio advisor cross-user authorization](portfolio-advisor-cross-user-authorization/README.md) | #329 (`6a82f3da`), scoped deploy 36285996570 attempt 1 and one owner-run Gate D `REMOVED`, exit 0; summary smoke check passed. Closed by route removal, not a cross-user exploit test or broader authorization proof. Out-of-band Azure changes are not excluded. Retained advisor-code cleanup is merged through #332, not deployed; smoke/config/seed follow-ups remain open. |
| [Gateway user-header spoofing regression proof](gateway-user-header-spoofing-regression-proof/README.md) | Accepted `c647b6f0` merged through #331 (`d439d3a2`); 88 downstream-capture cases and scoped mutation proof. Test-only delivery, not a production change or exhaustive security certification. |
| [Narrow-width overflow](responsive-dashboard-narrow-width-overflow/README.md) | Range badges and holdings totals footer wrap; measured 2026-12-25 with a 320px regression test. On branch `claude/frontend-fixes-2026-12-25`, not yet merged or deployed. |

## Closed — superseded/no longer relevant

| Item | Why no new implementation is needed |
|---|---|
| [Better Auth PostgreSQL in CI](ci-better-auth-postgres/README.md) | Better Auth retired, named files removed, V16 drops its tables, and static-smoke does not authenticate or use a database. |
| [Better Auth E2E remediation](e2e-betterauth-remediation/README.md) | Gateway auth replaced Better Auth/BFF; includes historical ROUND2/ROUND3. Uncalled helper cleanup remains separately tracked in the dated TODO list. |

## Open — exact remaining work

| Item | Current state / remaining work |
|---|---|
| [Spec-reference guard zero coverage](asset-picker-spec-reference-guard-zero-coverage/README.md) | Reproduced exit 0 with `0/0`; fix nonzero/parser coverage signal and regressions, plus baseline-aware review inventory. |
| [B1 VERSION envelope root](b1-candidate-envelope-product-version-root/README.md) | Root/policy sets omit `VERSION`; version-only change leaves digests unchanged. Fix and independently re-attest before next version/envelope change. |
| [B5 image-equality assurance](b5-image-equality-assurance-claim/README.md) | Plan equality still cannot establish live image equality under lifecycle ignore. Reframe/annotate and audit sibling claims; old accepted outcome stands. |
| [CI DAG de-serialization](ci-dag-critical-path-deserialization/README.md) | **Mechanism merged in #306.** Recover/disposition complete experiment acceptance, timing and failing-unit runner-cost evidence; do not redo graph changes. |
| [Broader diff-aware CI selection](ci-diff-aware-job-selection/README.md) | **Deferred.** Frontend/backend selection is absent; reconcile DAG acceptance, re-audit dependencies and justify/design widening. |
| [Deployed image-tag validation](deployed-image-tags-json-validation/README.md) | Registry existence is not common four-service live equality. Correct implementation or stated contract; gateway-specific attestation is not a general repair. |
| [Demo portfolio/ticker integrity](demo-portfolio-and-ticker-integrity/README.md) | **Partially resolved.** Independent 159-asset demo seed, BTC/MM repair, catalog packaging and freshness delivered. Tata successor/allocation remains an open product/data decision. |
| [Full E2E coverage audit](e2e-coverage-audit-post-asset-picker/README.md) | **Follow-on audit.** Inventory exclusions/vacuity and complete cross-suite acceptance matrix; demo suite is evidence input, not this audit's closure. |
| [EventBridge warming](eventbridge-not-working/README.md) | **Parked AWS standby work.** Several old source prerequisites fixed; reactivation remains a cost/operations decision with fresh prerequisites, not an active defect claim. |
| [Kafka consumer wake/scaling](kafka-consumers-have-no-scale-rule/README.md) | No Kafka scaler; consumers explicitly scale to zero. Decide idle-liveness policy and assess retention; session warm-up is not autonomous wake. |
| [Supported market-data provider](market-data-yahoo-unofficial-api/README.md) | **Mitigated.** Yahoo cookie/crumb still used; durable provider/coverage/rate-limit and alerting work remains. Symbol repair does not remove provider risk. |
| [Mocked-chaos 429 E2E](mocked-chaos-429-batch-assertion-redesign/README.md) | Still skipped; deliver controlled-fixture exact batching/no-extra-request and graceful-degradation coverage. |
| [Required deploy-workflow contract](required-deploy-workflow-contract/README.md) | Job remains advisory/unbounded fetch. Reviewed promotion, synchronized inventories and unskipped aggregate proof remain required. |
| [SERVICE_VERSION / image drift](service-version-image-drift/README.md) | Owners still differ. Define label invariant, reconcile and guard; old concrete tag pairs are historical, not current inventory. |
| [Wake-preflight hardening](task-8-9-wake-preflight-hardening/README.md) | Five retained source/comment findings plus unproven stub edge. Task 8.9 itself is accepted GO; do not reopen its serving gate. |
| [Windows az.cmd KQL transport](task-8-9-windows-az-cmd-multiline-query/README.md) | Multiline shim/type/outcome defects remain despite accepted evidence replay. Harden source and Windows regressions; immutable historical NON-GO stays. |
| [Merged-but-unapplied Terraform visibility](terraform-apply-not-automatic-on-merge/README.md) | Old incident repaired; manual apply intentional. Handoff callouts mitigate, but automated reminder/drift signal or explicit residual decision remains absent. No current unapplied delta asserted. |
| [Terraform config authority/use audit](terraform-config-audit/README.md) | Root scan is not full consumer audit. Trace HCL/backend/workflow use; two AWS names are candidates, not proven dead config. |
| [Actuator exposure follow-ups](unauthenticated-actuator-exposure/README.md) | Gateway source hardening **deployed**; locate/collect accepted live-negative proof, assess other services and disposition static guard. No current public-exposure assertion. |

## Demo limitations and freeze handoff

The [demo preparation plan](../../plans/ASSET_PICKER_DEMO_PREPARATION_PLAN.md) remains the
owner's status dashboard. Its expected reset-control defect, post-logout token behavior,
empty-portfolio UX copy, valuation/cache findings, FTM limitation, non-USD evidence gaps and
unverified chat/FX/fallback edges are not closed by this inventory. Accepted cost-driven cold
starts and the unexplained earlier console anomaly also retain their qualified dispositions.
They are tracked there rather than inflated into duplicate directories here.

The roadmap/runbook reconciliation and media brainstorming/package remain separate freeze work.
No evidence/worktree/password-file cleanup is authorized or performed by this audit.
