# Responsive dashboard: Portfolio and Overview horizontal overflow at narrow widths

**Status:** Closed — fixed on 2026-12-25. Previously accepted for the desktop-only demo on 2026-09-20.
**Priority:** Medium
**Implementation owner:** Claude.
**Origin:** Phase 2 of the [demo preparation plan](../../../plans/ASSET_PICKER_DEMO_PREPARATION_PLAN.md),
observed during the Phase 2.1 responsive-shell proof (PR #297, merge commit `4f288c4a`).

## Resolution

Both recorded attributions were confirmed by measurement. The dashboard shell is `overflow-clip`, so
`document.scrollingElement` never overflows; `<main>` is the page scroller, and it is what was
measured (`scrollWidth` / `clientWidth` in px, headless Chromium, local static export, mocked API,
five holdings, picker flag on). The demo account, which also sees the reset button, measures the same at
320px after the fix.

| Page | Width | Before | After |
|---|---|---|---|
| Overview | 320 | 287 / 256 | 256 / 256 |
| Overview | 375, 768, 1280 | no overflow | no overflow |
| Portfolio | 320 | 413 / 256 | 256 / 256 |
| Portfolio | 375 | 413 / 311 | 311 / 311 |
| Portfolio | 768, 1280 | no overflow | no overflow |
| Market Data, AI Insights | 320, 375, 768, 1280 | no overflow | no overflow |

`document.scrollingElement` read equal to the viewport width in every case, before and after.

Causes: the range badges in the `PerformanceChart.tsx` header (Overview and Portfolio at 320px), and
the holdings totals footer in `HoldingsTable.tsx` (Portfolio at 320px and 375px). Both now wrap. The
holdings table still scrolls inside its own container. Overview and Portfolio at 1280px looked the
same before and after. A 320px regression test for both pages is in
`frontend/tests/e2e/unpriced-holding.spec.ts`; it failed before the fix and passes after it.

Not covered: dark theme, Firefox, Safari, real touch devices and Production. Large totals can still be
tight inside a summary card at 320px; this is not page-level overflow.

The sections below are the entry as it stood while open.

## Accepted, not fixed

**Backlog audit (2026-09-26 UTC, `main@d515aa5b`):** retain OPEN. The current
[demo preparation plan](../../../plans/ASSET_PICKER_DEMO_PREPARATION_PLAN.md) still records
this deferred debt. The desktop suite is not a 320px/375px reproduction or repair proof;
this audit made no fresh browser measurement. Desktop-demo acceptance does not close it.

These two defects are **not repaired**. The owner narrowed the demonstration contract to desktop
viewports, which takes them off the demo-critical path. That changes their priority, not their
status: the pages still overflow at these widths, and nothing in the product Semantic Versioning
slice changed the components involved.

Any future decision to support mobile or tablet widths **reactivates both items**, and they must be
closed before that support is released.

## The defects, as recorded

| Page | Width | Recorded attribution | Source file |
|---|---|---|---|
| Portfolio | 320px and 375px | the holdings action row | `frontend/src/components/portfolio/HoldingsTable.tsx` |
| Overview | 320px | the performance range badges | `frontend/src/components/charts/PerformanceChart.tsx` |

Both are **page-level** horizontal overflow: the page itself gains a horizontal scroll, as opposed
to a component that scrolls inside its own container.

## Evidence provenance — read before starting

- The attribution above is the one recorded by the Phase 2.1 proof. That proof's browser harness
  and screenshots were not tracked in the repository, so no line-level root cause is on record and
  none is claimed here. Confirm the offending element by measurement before changing anything.
- Neither defect was re-measured when this entry was written.
- Reproduce with representative holdings data. The totals footer renders only when holdings are
  present, so an empty session cannot exercise every candidate element — which of them causes the
  overflow is exactly what is not yet known. The mocked Playwright fixtures under
  `frontend/tests/e2e/` are a starting point.

## Acceptance criteria when picked up

- No page-level horizontal overflow on Portfolio at 320px and 375px, or on Overview at 320px.
- Intentional component-level scrolling is preserved. The holdings table may still scroll
  horizontally inside its own container; only page and shell overflow is the defect.
- Verified against a real rendered page with the widths and measurements recorded — for example
  `document.scrollingElement.scrollWidth` against `clientWidth` — not by a screenshot alone.
  Headless Chromium hides scrollbars, so a clean-looking capture is not evidence of no overflow.
- When measuring after a viewport change, let a frame paint first, or disable transitions. A
  transition can sit at its starting value until the first paint and report a transient layout
  that is not the settled one.
- No regression to the desktop layout at the agreed demo viewport(s), and the Phase 2.1
  shared-shell behaviour is unchanged.

## Related

- [`responsive-dashboard-sidebar`](../responsive-dashboard-sidebar/README.md) — the earlier
  narrow-screen navigation item, closed by Phase 2.1. Its closure note explicitly excludes these
  two overflows; neither item is fixed by the other.
