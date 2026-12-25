# Git-only project freeze and restart handoff

**Completed publication scope — historical:** on 2026-09-27 UTC the owner authorized publishing
this restart package and merging with a merge commit once all applicable CI checks are green:
"Publish the restart-kit bundle and merge with a merge commit once all applicable CI checks
are green. No deployment or live operations." The restart kit subsequently merged through #335
at `66e5064f`. This historical approval is not authority for live access, credentials, cloud
reads, dispatch, deployment, rotation, shutdown or cleanup.

**Current checked source:** 2026-09-28 UTC, `main@1aa129af5d9e3090052038d904b40688e58b7f65`
(PR #337). The clean-clone checks themselves ran against `main@59af233e` (PR #336); #337 filed
their independently reviewed status. This task inspects local source and retained sanitized status;
it makes no fresh endpoint, Azure, database, secret or billing read. The owner requires restart from merged Git: no loose worktree
documents, unpublished branches, chat history or agent memory may be necessary dependencies.

## 1. What is accepted, and what is not

The desktop demo's accepted verdict is **PASS_WITH_EXPECTED_DEFECTS**. Final-build rehearsal,
targeted checks, multi-user suite and temporary-account cleanup have distinct evidence/limits
in the [demo preparation plan](../plans/ASSET_PICKER_DEMO_PREPARATION_PLAN.md) and
[sanitized A4 record](../evidence/phase3-a4/A4_VERDICT_RECORD_runs-1-3.md).
The source audit records 33 backlog items: **11 fixed, 2 superseded, 20 open** at this cut.
Use [each backlog disposition](../todos/backlog/README.md), not historical pending prose,
when choosing work later.

Both public price-write and advisor IDOR routes were removed, deployed and own-scope
live-checked. This is not exhaustive security certification or proof that historical prices
were never changed. Gate E was skipped by the owner, not performed. Header regression proof
is merged test-only delivery. The advisor code cleanup was not deployed at that cut; it is live since 24 December 2026.

Still-open advisor follow-ups are the active-sentiment replacements for deleted live smoke
tests, inert portfolio-URL configuration in Compose/parked AWS, and a separate decision on
the retained seed route/cache and dependent E2E setup. See the
[advisor disposition](../todos/backlog/portfolio-advisor-cross-user-authorization/README.md).
They do not reopen the closed IDOR or silently become required demo fixes.

**Live versions, read in Azure on 25 December 2026:**

| Component | Source and deploy run | Revision, digest prefix |
|---|---|---|
| Insight | `main@c936735e` (#352); run [51748040995](https://github.com/vibhanshu-agarwal/wealthmgmtandportfoliotracker/actions/runs/51748040995) | `--0000084`, `c7fd0f91` |
| Portfolio | `main@c936735e` (#352); run [51748040995](https://github.com/vibhanshu-agarwal/wealthmgmtandportfoliotracker/actions/runs/51748040995) | `--0000100`, `17f6f9ed` |
| Market-data and refresh Job | `main@6b8e01d3` (#350); run [51667518555](https://github.com/vibhanshu-agarwal/wealthmgmtandportfoliotracker/actions/runs/51667518555) | `--0000083`, `59de341e` |
| Gateway, frontend | Unchanged, as in the table below | Gateway `--0000081`, `090ad3ba` |

These deployments brought the hexagonal packages, the outbox, dead letters and retries (#339 to #350)
and three fixes (#351, #352) live. With all of them in place, a price run started by hand on
25 December saved 156 prices and sent all 156 events. Yahoo returned no price for three tickers.

Historical serving basis of 28 September 2026:

| Component | Accepted recorded basis | Limits |
|---|---|---|
| Frontend | #320 build `brJCAsidY8FAIgtIzNtSo` | Observed during the accepted demo checks; not re-probed by this task. |
| Gateway / portfolio | #320 deploy records; gateway revision `--0000081`, portfolio `--0000098` | Later scoped deploy comparisons reported these unchanged; selected-field snapshots are not full configuration attestation. |
| Market-data and refresh Job | #327 merge `9c733f6d`; deploy run [36259687567](https://github.com/vibhanshu-agarwal/wealthmgmtandportfoliotracker/actions/runs/36259687567); app `--0000082`, digest prefix `48a649c0` | One non-numeric POST returned 404; a price read succeeded. No retrospective price audit. |
| Insight | #329 merge `6a82f3da`; deploy run [36285996570](https://github.com/vibhanshu-agarwal/wealthmgmtandportfoliotracker/actions/runs/36285996570), attempt 1; `--0000082`, digest prefix `aa1e9e3c` | One own-ID analyze request returned 404 and 158 summaries were well-formed. GitHub binding cannot exclude out-of-band Azure changes. |
| Advisor cleanup | #332 merge `bd1c325f` | Source only at that cut; live since 24 December 2026. |
| Header proof | #331 merge `d439d3a2` | Regression/mutation tests, not a runtime change or universal security proof. |

Prefixes above are navigation aids, not executable digest pins. For a future release obtain
the full current SHA/digest and a fresh reviewed packet. No historical hash or revision is
a safe rollback command.

## 2. Required artifacts now in merged Git

- [Operator guide](DEMO_OPERATOR.md): secure sign-in, warm-up, baseline hard stop, edit/reverse
  and exact restore. Independent review cleared the corrections at `0ad791ae`; the kit is filed
  through #335 at `66e5064f`. The guide has not been re-rehearsed.
- [Preserved kit and hashes](../../scripts/demo/README.md): warm-up, its localhost test/mock,
  signed-in snapshot reader and verifier. Helpers are unchanged; no app implementation.
- Configuration examples already tracked: [.env.example](../../.env.example) and
  [.env.secrets.example](../../.env.secrets.example). They describe inputs, not valid credentials.
- [Current operations](CURRENT_OPERATIONS.md), [observability](OBSERVABILITY.md),
  [architecture](../architecture/README.md), [E2E guides](../e2e-flows/),
  [roadmap](../../ROADMAP.md) and [restart priority matrix](../../roadmap_enhancements_v5.md).
- Accepted sanitized verdict/disposition summaries in the dashboard/backlog, with their
  recorded provenance and limitations. Needed restart facts are not left only in chat.

Raw Playwright traces/screenshots, credential files, authenticated responses and private
snapshots are not included or certified secret-free. Historical evidence hashes identify past
records but do not promise those raw files will survive. A future reader can recover recorded
decisions from Git, not rerun every historical proof from these summaries. No raw private
record must be required to operate the kit; new live verification needs fresh authorization.

## 3. Maintenance decisions before parking the project

**Resource-retention decision recorded — 2026-09-28:** retain the deployed resources during the
indefinite freeze; do not shut them down. Keep every microservice at `min_replicas = 0`.
This is the owner's retained-resource policy, not a fresh Azure configuration read or approval to
apply infrastructure changes.

**Maintenance/cost ownership recorded - 2026-09-28:** this is a one-person pilot project. The
project owner is the sole maintainer and cost owner during the freeze. That responsibility covers
the manual allowance audit, decisions about residual retained-resource costs, secure credential/access
recovery, and domain/provider continuity. It does not create a recurring automation or authorize an
infrastructure, cloud, credential, or schedule change.

| Decision | Recorded policy or responsibility |
|---|---|
| Resource retention | **Resolved:** retain deployed resources; do not shut them down. Keep every microservice at `min_replicas = 0`. Scale-to-zero is not zero spend: Jobs, storage, logging and external services can continue. |
| Manual allowance audit owner/cadence | **Resolved:** project owner; [Observability](OBSERVABILITY.md) requires a manual audit at intervals no greater than 31 days. No monitor or automation is created here. Actual billing/cap reads need the applicable approval. |
| Credentials, identities and access recovery | **Owner responsibility:** maintain a secure source for renewed application/cloud credentials and access; do not depend on an old local secrets file. Rotation or export remains separately authorized. |
| Domain/TLS and provider/model continuity | **Owner responsibility:** review expiry, model availability, provider symbols and stored data as needed. No current expiry or provider-health claim is made here. |
| Private evidence/worktree cleanup | **Owner decision:** retain the identified private agent-memory artifact untouched in place. This handoff authorizes no read, commit, move, backup, or deletion; any future disposition needs target-specific approval. |

Source schedules at this cut: the market refresh Job is `0 8 * * *` (08:00 UTC); Azure-profile
FX cache refresh is 06:00 with no explicit scheduled-method timezone. FX also depends on the
service being active. Neither schedule proves a particular run succeeded.
Current workflow monitoring is manual-dispatch, not an assumed nightly demo assurance service.

## 4. Restart from Git only

1. Clone the repository from its approved remote and check out merged main. Record the exact
   commit; read the dashboard, this handoff and the backlog before choosing work.
2. Resolve the links/artifacts above from that checkout. Run the kit's offline verification
   commands. No private worktree path, credential or live target is needed for those tests.
3. Treat prior acceptance as historical. Compare source/workflow changes; identify intended
   deployed identity and any source-only changes. Obtain scope/approval for current GitHub,
   endpoint/cloud/configuration reads when needed; do not silently equate main with serving code.
4. Re-establish credentials through approved secure inputs. Under a newly approved session,
   warm up and verify the seeded account's full baseline before any edit. A changed baseline
   means revise/review the protocol, not auto-seed or recreate deleted users.
5. Pick genuine open work from the matrix/backlog. R1 (Sharpe/Sortino) includes charts,
   explanations and AI guidance; deferred features have no implementation commitment now.
6. Build a fresh bounded packet for any deploy/repair/cleanup. Do not replay old seed/reset,
   Mongo repair, offset reset, rollback or account-cleanup commands.

**Initial candidate clean-checkout verification — 2026-09-27 UTC:** a fresh, shallow local clone of
`5b1fad269f5a892cededbe98a71774b566306349` (tree
`3bffb298cc14ebf4e3e238962ef99723f6046dab`) contained only tracked checkout files and remained
clean after checks. It required no old private kit, credential or live target.

| Offline check | Recorded result |
|---|---|
| Preserved helper SHA-256 / LF checkout | 5/5 source hashes matched; all script/fixture files retained LF |
| Relative links in the six changed Markdown files | 117 checked, zero missing targets; this was a path check, not an anchor or remote-URL check |
| Tracked configuration examples | Both `.env.example` and `.env.secrets.example` present; no actual secret file read |
| Warm-up localhost suite | 54/54 checks, zero failures, exit 0; 08:10:47–08:13:52 UTC |
| JavaScript syntax | Reader and mock passed `node --check`; reader not executed in a browser |
| Snapshot CLI smoke | Invented two-holding copy VERIFIED; same-copy diff IDENTICAL/exit 0; changed quantity rejected/exit 1 |
| Master-plan status propagation tests (`scripts/tests/test_master_plan_status_propagation.py`) | 33/33 passed; rerun: `python -B -m unittest discover -s scripts/tests -p test_master_plan_status_propagation.py` |

Those tests cover `scripts/check_master_plan_status_propagation.py`, not the separate
`scripts/classify_changed_paths.py` CI path classifier. This documentation-only follow-up
retains all five tested helper hashes; it restores the owner-sign-in protocol, presentation
fallbacks and desktop/data-upgrade guidance without authorizing any live execution.
Independent review of `1fecc1f8` held publication for two Important and six Minor findings;
the reviewer cleared all eight at `0ad791ae` on 2026-09-27 UTC, reporting a fresh full-clone
33/33 test pass. An earlier partial-extract run failed because workflow files were absent;
that was not reported as a branch defect. The sign-in rule
is scoped to this browser walkthrough, not a blanket claim about agent capabilities or
separately approved credential automation.

Runtime versions were Windows PowerShell 5.1.26100.9549, Node 26.5.0 and Python 3.14.4.
These are the observed test runtimes, not new minimum-version commitments. The subsequent
recording changes only documentation, not these tested helpers/fixtures. The full application
suite and live browser flow were not run by this task; future CI does not automatically run the
new warm-up suite. Review clearance is recorded. No live readiness is implied by these results.

**Merged-main clean-clone verification — 2026-09-28 UTC:** a separate full clone of
`main@59af233ee0fcea7c07a95b528418ed665401e69b` was clean before and after the checks. It used
only tracked files, the Codex workspace-dependency Python runtime, Windows PowerShell, Node, a
localhost mock and synthetic fixtures. That Python runtime is supplied by Codex tooling rather
than this repository. It did not read an actual secret file or contact a live/cloud target.

| Offline check | Result |
|---|---|
| Preserved helper SHA-256 and checkout attributes | 5/5 hashes matched the preserved-kit table; the five helpers and two fixtures checked out as LF |
| Restart-document relative paths | 121 local Markdown paths in the six restart documents resolved; zero missing targets. This checks paths only, not anchors or external URLs. |
| Tracked configuration examples | `.env.example` and `.env.secrets.example` present; `.env.secrets` absent from tracked files and not read |
| Warm-up localhost suite | 54/54 checks passed; exit 0; `ALL DEMO-WARMUP TESTS PASSED` |
| JavaScript syntax | Mock and reader passed `node --check`; the reader was not run in a browser |
| Snapshot CLI smoke | Same fixture: `IDENTICAL`, exit 0. Changed fixture: `CHANGED AAPL: 1.000 -> 1.001`, exit 1 as deliberately rejected. |
| Master-plan status propagation suite | 33/33 passed; `Ran 33 tests`, `OK` |

Windows PowerShell was `5.1.26100.9549`, Node was `v26.5.0`, and the Codex workspace-dependency
Python runtime was `3.12.14`. Independent review also reproduced the checks with Python `3.14.4`.
The full application suite and a live browser flow were not run. A reviewed carrying merge makes
this documentation a durable restart record. No live readiness is implied.

**Windows restart-path note:** the longest tracked repository-relative path is 120 characters.
Clone into a short path on Windows. If a deep checkout reports a missing target that Git tracks,
enable `core.longpaths=true` for that clone and rerun the check before classifying the document
link as broken.

## 5. Remaining freeze sequence

1. The kit was filed through #335 at `66e5064f`; #336 at `59af233e` records the completed media
   package. The merged-main verification record is durable through #337 (`1aa129af`).
2. The full clean-clone offline checks above passed; retain their bounded, non-live scope.
3. The project owner maintains the retained resources under the stated manual-review boundary.
4. The LinkedIn, resume, PPT and video package is complete and reviewed; its agreed audience,
   duration, narrative and live-versus-recorded form are recorded in the demo preparation plan.
5. Leave the identified private agent-memory artifact untouched. Other private evidence retains its
   existing documented handling status. Any future cleanup or other disposition needs a
   target-specific owner decision; preserve a final accurate Git status handoff before the long
   pause.

The existing app's technical demo gates are not reopened just by this preservation task.
The documentation closeout is content-complete and becomes durable when its independently reviewed
carrying change merges into `main`. The identified private agent-memory artifact is deliberately
retained untouched; other private evidence retains its existing documented handling status. The
preceding verification record is durable in merged `main` through #337 (`1aa129af`).
