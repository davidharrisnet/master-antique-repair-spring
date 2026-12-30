# Rule trace: the 63 legacy rules and where each lands in the Spring/Angular app

Source of the rules: `master-antique-repair-upgrade/analysis/antique-repair/BUSINESS_RULES.md`. Status on 2026-12-27. "Spring test" means a test in `api/src/test/java/.../web/RuleTraceTest.java` named by the rule id, run against the Spring API with data committed per request. Nothing here has been compared to the .NET apps' output; these are the same rules asserted against the Spring app, not an equivalence run.

| Rules | Subject | Status |
|---|---|---|
| 024 to 028 (TKT-01..05) | submit, validation messages, own tickets newest first | **Spring test** (025 uses the page-validator message, as legacy shows) |
| 030 to 033 (CMT-01..04) | comments: completed only, saved and audited, validation, others' tickets | **Spring test** (033: 404, decision D1) |
| 034 to 040 (EMP-01..07) | take, complete, silent ignore, LD-03, LD-02, own comment | **Spring test** (038: 404 D1; 039 reproduces LD-03; 037 checks the 500 and that the ticket is unchanged, and `LiveServerStatusTest` checks the 500 over real HTTP) |
| 049, 050 (MGR-08, 09) | view employee's tickets; unassigned list shows customer | **Spring test** |
| 051 (SRCH) | ticket detail, comment search (case-insensitive, newest first), "Deleted" label, not found | **Partly tested:** comment search, detail, deleted flag, 404. Cross-link texts, "(none)", "(unassigned)" are Angular display. |
| 052 (AUD-01) | newest first, filter, 10/20 paging, View links | **Partly tested:** order, filter, view-link ticket ids. The paging clamp is in `ApiTest`. |
| 053 (MET-01) | 7-day window, series per active employee | **Partly tested:** single-day window and totals (`ServicesTest`, one `RuleTraceTest` check). Multi-day windows and ties are untested. |
| 001, 002 (SEC-01, 02) | role guards | **Re-expressed:** the role matrix in `ApiTest` (401 anonymous, 403 wrong role), with `LiveServerStatusTest` checking 401 and 403 from a real server. The 302-to-login behavior does not exist in an API. |
| 003 to 015, 016 to 023, 063 | login, lockout, throttle, sign-up, password policy, reset, cookies, hashes, request validation, anti-forgery | **Not carried over.** Security is rebuilt (Cognito, BFF, WAF). Replaced by the security tests in CLAUDE.md "Security stage", not yet written. |
| 042 to 048 (MGR-01..07) | add, edit, delete employees and customers | **Deferred** with `AccountService` (needs Cognito provisioning). 045 (LD-04) cannot be reproduced once Cognito owns passwords. |
| 029, 041 (empty-list texts), 054 to 062 (URLs, titles, navigation, browser validation, modals, charts) | presentation | **Angular.** To be asserted in the Angular repo's tests (not started). 054, 055 (`.aspx` redirects, unknown URL) are .NET URL behaviors with no REST meaning. |

Counts (63 rules): 18 fully tested (024-028, 030-040, 049, 050); 3 partly tested (051-053); 2 re-expressed (001, 002); 22 security not carried over (003-023, 063); 7 deferred (042-048); 11 Angular (029, 041, 054-062).

## Findings from writing these tests
- **A real defect in my first controller design:** a class-level `@Transactional` made every service validation error a 500 instead of a 400 (the service marks the outer transaction rollback-only). The earlier `ApiTest` hid it because that test wraps each case in a rolled-back transaction. Fixed: only read endpoints are transactional. `RuleTraceTest` is deliberately non-transactional so this class of bug shows.
- **Blank description message:** the domain says "Description is required."; the page the user saw says "Please describe the item and the repair needed." (RULE-025). The API uses the page's message for a blank description, as legacy users saw it.
- **A second defect only a real server shows (2026-12-29):** on a live server every 403, 400 and 500 (including LD-02's) reached the client as 401, because Spring Security denied the ERROR dispatch to `/error`. MockMvc hid it. Found by the live end-to-end run; fixed and guarded by `LiveServerStatusTest` (see `DECISIONS.md`).
- **The end-to-end run (Angular repo, `e2e/`)** also exercises some Angular-side rules against the seeded API: 058 (an empty description is not sent), the redirect by role after sign-in, and the legacy messages shown in the forms. The Angular rules' count above is unchanged; they are not traced one by one yet.
