# REST endpoint map (DRAFT for owner review)

Derived from `CONTRACT-INVENTORY.md` (routes 1 to 23). This is a proposal, not a spec: it maps each MVC route to a Spring endpoint and states the status code. **No code is written from it until the decisions at the end are made.** Rows marked **D#** depend on a decision below.

Conventions (from the security design, applied here): JSON bodies, one origin, a BFF session cookie, deny by default, Bean Validation on DTOs, and a JSON 401 for API calls. Authentication endpoints (login, sign-up, reset) are replaced by Cognito and are listed at the bottom, not mapped one to one.

## Customer (role `CUSTOMER`)

| MVC route | REST | Success | Notes |
|---|---|---|---|
| 11 GET `/CustomerView` | `GET /api/tickets/mine` | 200, list with comments | own tickets only |
| 13/14 POST `/SubmitRepair` | `POST /api/tickets` `{description}` | 201 + ticket | legacy validation messages are kept (**to confirm** from `Ticket.CreateSubmitted`) |
| 12 POST `/CustomerView` | `POST /api/tickets/{id}/comments` `{text}` | 201 + comment | another customer's ticket: **D1**. Validation error: 400 with the legacy message |

## Employee (role `EMPLOYEE`)

| MVC route | REST | Success | Notes |
|---|---|---|---|
| 15 GET `/EmployeeView` | `GET /api/tickets/unassigned` and `GET /api/tickets/assigned-to-me` | 200 | two lists, as the page binds two |
| 16 POST `/EmployeeView/Take` | `POST /api/tickets/{id}/take` | 200 | ticket held by another employee: **D2** (legacy reassigns it) |
| 17 POST `/EmployeeView/Complete` | `POST /api/tickets/{id}/complete` `{comment}` | 200 | not my ticket: **D1**. Invalid comment: legacy is HTTP 500 (LD-02), **D3** |
| 18 POST `/EmployeeView/Comment` | `POST /api/tickets/{id}/comments` `{text}` | 201 | same path as the customer; the role decides which ownership rule applies. Not my ticket: **D1** |

## Manager (role `MANAGER`)

| MVC route | REST | Success |
|---|---|---|
| 19 GET `/ManagerView` | `GET /api/employees`, `GET /api/customers` | 200 |
| 20 AddEmployee | `POST /api/employees` `{userName, password, confirmPassword}` | 201 |
| 20 ViewEmployee | `GET /api/employees/{id}` (with their tickets) | 200 |
| 20 EditEmployeeSelect | `GET /api/employees/{id}` | 200 (the same call as View) |
| 20 SaveEmployee | `PUT /api/employees/{id}` `{userName, newPassword?, confirmPassword?}` | 200 |
| 20 DeleteEmployee | `DELETE /api/employees/{id}` | 204 (soft delete, as legacy) |
| 20 Add/Edit/Delete customer | the same under `/api/customers` | 201 / 200 / 204 |
| 21 GET `/TicketDetailView` | `GET /api/tickets/{id}`, `GET /api/tickets?customerId=&employeeId=`, `GET /api/comments?q=` | 200 |
| 22 GET `/AuditLogView` | `GET /api/audit-log?entityId=&page=&size=` | 200 (paged) |
| 23 GET `/Metrics` | `GET /api/metrics` | 200 (JSON; legacy embeds it in the page) |

Legacy "not found" messages on edit and delete (`EntityNotFoundException`) map to 404 with the legacy message. Validation messages map to 400 with the legacy message text.

## Authentication (replaced, not translated)

Cognito hosted sign-in replaces routes 2 to 9 (login, sign-up, forgot and reset password). The BFF exposes `GET /api/session` (200 with the user and role, or JSON 401), `POST /logout` (route 10) and the OIDC callback. Roles come from the role-by-permission matrix, never from the certificate. Staff also need a client certificate (see CLAUDE.md, "Security stage").

## Decisions needed before any Spring code

- **D1, silent ignore.** Legacy drops a comment or completion on a ticket the user doesn't own, with a normal page and no message (RULE-033, RULE-038). Options: (a) 404, as the security design says, which differs observably from legacy; (b) 200/204 with no effect, which is faithful but reveals nothing and hides failure from a client. Recommendation: (a), recorded as a labeled, owner-approved deviation, since REST clients need a signal and 404 avoids revealing that the ticket exists.
- **D2, Take reassigns (LD-03).** Legacy lets an employee take a ticket another employee holds. Reproduce it or fix it? The project rule says legacy defects are never fixed in a translation, so the default is to reproduce, as a documented defect, and fix as a separate labeled step.
- **D3, invalid completion comment (LD-02).** Legacy returns HTTP 500. A REST API returning 500 for bad input is poor; 400 is the natural answer. Same rule as D2: reproduce by default, or approve a deviation.
- **D4, test driver.** The locked acceptance suite is HTML based. Either write a `SpringDriver` that maps each scenario to the calls above (the scenarios stay unchanged; only the driver is new), or record the contract and test it separately. Recommendation: a driver, since it keeps "the same tests run against every app".
- **D5, the equivalence cases** (78 page snapshots) compare HTML structure and cannot apply to JSON. They need an agreed substitute, such as comparing the data each page shows.
