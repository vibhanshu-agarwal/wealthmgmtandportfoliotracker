# Backlog: Unauthenticated Production Actuator Exposure Guard

**Status:** CLOSED — fixed, deployed and checked on the live site on 2026-12-25.
**Owner:** unassigned
**Tracked in:** Task 3.7 production pre-checks, 2026-09-11

---

## What was observed

The Azure-serving `api-gateway` exposed management endpoints publicly because
`management.endpoints.web.exposure.include` was `*` and `/actuator/**` was `permitAll()`.
Fourteen endpoints were readable without authentication. The exposed surface included `heapdump`,
which can contain application secrets, and endpoints including `loggers`, `refresh`, and
`gateway/routes` that accept POST requests.

The application fix merged in PR #254 at `006aa9e6`. The published
[deployment completion record](../../../evidence/b2-task-8-9/deployment-completion-20260911.json)
binds that source to run `34588465283`, gateway revision `0000081` and 100% traffic;
the old "deployment pending" statement is superseded. Current `SecurityConfig` allows public
health and denies other management routes, and `ActuatorExposureSecurityTest` covers sensitive
GET/POST denial.

## Closure (2026-12-25)

1. **Live site:** unauthenticated GET requests to `https://api.vibhanshu-ai-portfolio.dev` answered
   401 for `/actuator` and its `env`, `beans`, `configprops`, `loggers`, `metrics`, `mappings`,
   `threaddump`, `gateway/routes`, `refresh` and `prometheus` pages. Only `/actuator/health` is public.
2. **Other services:** no change needed. They expose `health` and `info` only (market-data-service
   also `metrics`), have `external_ingress = false`, and the gateway routes only `/api/**`.
3. **Static guard:** not added. `ActuatorExposureSecurityTest` runs in CI and fails when a management
   page becomes public.

## Non-claims

- `heapdump` and POST requests were not sent to the live site; the test covers them.
