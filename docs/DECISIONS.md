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
- Controllers are `@Transactional` because DTOs read lazy associations after the service call (open-in-view is off).

## D4 revised (2026-12-27): rule-keyed REST tests instead of a `SpringDriver`
Reading the acceptance suite showed D4 cannot work as written. `IAppDriver` returns parsed HTML pages; scenarios assert on page text (`r.Shows("...")`), on selectors such as the "Assign to Me" button, and on rows read straight from the SQL Server database, and its sign-up, login and reset flows don't exist in a Cognito-based app. A driver that fakes those pages from JSON would be a shim that tests the shim. Instead: the same rules, by the same RULE ids, asserted against the Spring API (`RuleTraceTest`), with `docs/RULE-TRACE.md` recording what each rule maps to and what is not covered. The locked .NET suite is untouched. This keeps the oracle (the rules recorded from legacy) but is **weaker than D4's promise** that identical scenarios run against every app; a cross-app data comparison (D5) is still needed to close that gap, and it remains to be built.
