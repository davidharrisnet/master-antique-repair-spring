# Decisions log (Spring/Angular conversion)

Each entry: what, who, when, why. The owner delegated these five on 2026-12-22 ("go with your recommendations") after reading `REST-ENDPOINT-MAP.md`.

| Id | Decision | Why |
|---|---|---|
| D1 | Another user's ticket on comment/complete returns **404** from the API. Labeled deviation from legacy (silent 200). The `SpringDriver` maps a 404 on these calls to "no effect", so the locked scenarios RULE-033 and RULE-038 are unchanged and still assert no data change. | The security design requires 404 for others' records; REST clients need a signal and it doesn't reveal the ticket exists. |
| D2 | **Reproduce** LD-03: Take on a ticket another employee holds reassigns it. Document as a legacy defect; any fix is a separate labeled step. | Project rule: translate literally, never mix improvements into a translation. |
| D3 | **Reproduce** LD-02: an invalid completion comment is an unhandled error, HTTP 500. Fix (400) is a separate labeled step. | Same rule; the locked test RULE_EMP_04 expects 500. |
| D4 | Write a `SpringDriver` for the existing acceptance suite (scenarios unchanged, only the driver is new). | Keeps "the same tests run against every app". |
| D5 | Replace the HTML snapshot comparison with a **data comparison**: compare the data each page shows (tickets, comments, counts, audit rows) between the upgraded app and Spring. The 78 locked HTML cases stay as they are for the two .NET apps. Needs a per-page data extraction rule; to be written and reviewed before use. | JSON can't be compared as HTML; comparing data keeps the oracle. |

## Environment
- JDK 21 (Temurin 21.0.13.1) installed per-user at `C:\Users\Bilbo\tools\jdk-21.0.13.1+2`, not on PATH. Set `JAVA_HOME` to it for builds. Maven 3.8.6 is installed; check Spring Boot 4's minimum Maven.

## Service translation notes (2026-12-26)
- **AccountService is deferred to the security stage.** Its add/edit/delete code is mostly ASP.NET Identity calls (`CreateAsync`, `AddPasswordAsync`, `RemovePasswordAsync`, duplicate-name handling via SQL error numbers). Those mechanisms do not carry over; account creation will go through Cognito. The manager-only user-record logic (soft delete, audit rows, "no longer exists" messages) will be translated then. Nothing is faked in the meantime.
- **LD-04 (a rejected new password leaves no password)** can't be reproduced once Cognito owns passwords. It will be reported as not reproducible rather than silently dropped.
- **Ordering and matching:** string OrderBy uses an en-US Collator (the .NET default is culture-sensitive); Contains uses `locate(lower, lower)` (case-insensitive, wildcards literal). Not yet compared against SQL Server collation on real data.
- **`searchComments(null)`** is treated as "" (legacy would throw). To confirm the pages never pass null.

## REST controllers (2026-12-27): differences from the draft endpoint map
- `take` and `complete` return **204** (no body), not 200; 404 when the ticket isn't the caller's (D1). `take` on a ticket another employee holds still succeeds (D2).
- **401 vs 403.** Legacy redirected both anonymous and wrong-role users to the login page. The API answers 401 (not signed in) and 403 (wrong role). This is forced by REST; the role matrix is tested for both.
- **Not built yet:** manager add/edit/delete of employees and customers (waits for the security stage with AccountService); the equivalent of ViewEmployee/EditEmployeeSelect is `GET /api/employees/{id}` and `/{id}/tickets`.
- **Temporary identity.** `TestIdentityFilter` (profile `test-identity`) reads `X-Test-User-Id` and `X-Test-Role`. It exists only so the endpoints can be tested before Cognito; anyone can send those headers, so it must never be active in a deployed app. Without that profile no security chain is configured, which is not a deployable state either; the OIDC/BFF stage replaces both.
- The read endpoints are `@Transactional(readOnly = true)` because DTOs read lazy associations after the service call (open-in-view is off). The first version made whole controllers transactional, which turned validation 400s into 500s; see `RULE-TRACE.md` findings.

## D4 revised (2026-12-27): rule-keyed REST tests instead of a `SpringDriver`
Reading the acceptance suite showed D4 cannot work as written. `IAppDriver` returns parsed HTML pages; scenarios assert on page text (`r.Shows("...")`), on selectors such as the "Assign to Me" button, and on rows read straight from the SQL Server database, and its sign-up, login and reset flows don't exist in a Cognito-based app. A driver that fakes those pages from JSON would be a shim that tests the shim. Instead: the same rules, by the same RULE ids, asserted against the Spring API (`RuleTraceTest`), with `docs/RULE-TRACE.md` recording what each rule maps to and what is not covered. The locked .NET suite is untouched. This keeps the oracle (the rules recorded from legacy) but is **weaker than D4's promise** that identical scenarios run against every app; a cross-app data comparison (D5) is still needed to close that gap, and it remains to be built.

## Regression seed and live end-to-end run (2026-12-29)
- **Seed.** `seed.RegressionSeed` (test sources) translates the legacy seed program (`MasterAntiqueRepair/MasterAntiqueRepairSeed/Program.cs`): 1 manager, 3 employees, 8 customers and 24 tickets through the real services, then every timestamp patched from a fixed-seed `System.Random`. It stays out of the production jar because the legacy seed is a separate console project. Its deviations (no passwords or roles; the `CreateUser` audit rows written by the seed itself because `AccountService` waits for the security stage; timestamps patched by JPQL updates because the domain has no setters for them and must not get any) are listed in its class comment.
- **`System.Random` ported.** The golden numbers depend on .NET's exact sequence (for example the follow-up comment counts), and `java.util.Random` gives a different one. `DotNetRandom` ports the framework class; `DotNetRandomTest` checks it against values taken from .NET Framework 4.x itself (Windows PowerShell 5.1).
- **Golden numbers match.** `RegressionSeedTest` checks the legacy README's "Regression seed data" table: AuditLog 77 (CreateUser 11, CreateTicket 24, AssignTicket 16, CompleteTicket 8, AddComment 18), Comments 26, tickets 8 SUBMITTED / 8 INPROGRESS / 8 COMPLETED, employee tickets 6/6/4. All match. This compares against the numbers legacy's README publishes, not a fresh legacy run (the legacy instance is down). Exact timestamps are not compared: as in legacy, two "not in the future" clamps make them depend on the time of day the seed runs. Reproduced as is: legacy does not clamp an INPROGRESS ticket's assigned time, so a seed run early in the morning can leave one slightly in the future.
- **Run it:** `mvn spring-boot:test-run -Dspring-boot.run.profiles=test-identity,seed` (in-memory H2; `TestRepairApiApplication` puts the test classes on the classpath). `spring-boot:run -Dspring-boot.run.useTestClasspath=true` does not work for this: it adds test dependencies only, and the seed silently did not run.
- **Live end-to-end run.** The Angular repo's `e2e/` (Playwright, driving the installed Edge) starts this API with the seed and the Angular dev server on their own ports (8081, 4300; 8080 was taken by an unrelated process on this machine), then drives the customer, employee and manager screens through the dev-server proxy. 4 tests pass, twice from fresh servers.
- **Finding (fixed): a live server answered 401 for every 403, 400 and 500.** Spring Security denied the servlet container's ERROR dispatch to `/error`, on which the temporary identity filter does not run, so any status sent with `sendError` became 401: a wrong role, malformed JSON, a non-numeric id, and LD-02's deliberate 500. MockMvc never dispatches to `/error`, so all 116 tests passed. Fixed in `SecurityConfig` by permitting only the ERROR dispatch (a request for `/error` itself is still denied). `LiveServerStatusTest` checks the statuses over real HTTP; run without the fix, it fails 4 of its 6 tests.
- **For the security stage:** the OIDC/BFF security chain must also permit the ERROR dispatch, and `LiveServerStatusTest` must pass against it.

## Data comparison with the .NET app (D5, 2026-12-29)
- **Built:** `equivalence/compare_data.py`, rule in `equivalence/EXTRACTION-RULE.md`. The owner (David Harris) accepted the rule on 2026-12-29, after the runs below.
- **First complete run** (`equivalence/runs/02-first-complete`): 251 of 540 cases the same. Comment search, audit log, metrics and the search lists all matched. Four causes for the rest, all omissions in the API:
  1. comment authors had no role, so employee and customer comments could not be listed apart;
  2. employee and customer details had no created date;
  3. no list of active accounts in name order (the manager page's lists);
  4. the manager page's unassigned list was only available to employees.
- **Fixed:** `role` on user references, `createdAt` on `GET /api/employees/{id}` and `/customers/{id}`, `?active=true` on both lists, and comments sorted by date as the pages do. For the fourth, **no permission was added**: managers already read every ticket, so the client keeps those with no assignee.
- **After the fixes** (`runs/03-after-fixes`): 544 of 544 the same. The four extra cases are the active-customers list and three more audit pages, which come from the logins.
- **Planted fault** (`runs/04-planted-fault`, reversed customer ticket order in a scratch copy): 19 cases differ, as they should.
- **Not covered:** writes, the Angular display, and SQL Server's own text matching and sorting, because Spring runs on H2 here (the Java driver cannot reach LocalDB).
