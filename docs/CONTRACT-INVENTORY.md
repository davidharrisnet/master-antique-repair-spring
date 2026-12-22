# Controller contract inventory (Spring/Angular conversion, step 0)

Source: the upgraded ASP.NET Core MVC app in `master-antique-repair-upgrade/modernized/antique-repair/app/src/MasterAntiqueRepair.Web/Controllers` (read 2026-12-22). Every row below is read from the controllers; nothing is inferred from the legacy README. Rows marked **to confirm** need a check against the services or the recorded tests before they become requirements.

This is the inventory the REST design and the role-by-permission matrix work from. It lists today's behavior only. It does not propose the Spring API.

## Roles
Guard: `[RequireRole(role)]` on the controller class (`Infrastructure/Security.cs`). An anonymous user or one lacking the role gets 302 to `/Account/Login` with no ReturnUrl, for GET and POST. Anonymous routes have no guard. Roles are exact (confirmed 2026-12-22): the guard is `IsInRole(role)` with no hierarchy, so a Manager is redirected from Customer and Employee routes, and the reverse.

## Routes

| # | Method | Path | Role | Inputs | Result today |
|---|---|---|---|---|---|
| 1 | GET | `/`, `/Default` | anonymous | none | Home page, role-based links |
| 2 | GET | `/Account/Login` | anonymous | `returnUrl` | login form |
| 3 | POST | `/Account/Login` | anonymous | `userName`, `password`, `ReturnUrl` (query) | sign in; ReturnUrl followed only if local; lockout and IP throttle apply |
| 4 | GET | `/Account/CustomerSignUp` | anonymous | none | form |
| 5 | POST | `/Account/CustomerSignUp` | anonymous | `userName`, `password`, `confirmPassword` | creates a Customer and signs in |
| 6 | GET | `/Account/ForgotPassword` | anonymous | none | form |
| 7 | POST | `/Account/ForgotPassword` | anonymous | `userName` | shows a reset link on the page (no email) |
| 8 | GET | `/Account/ResetPassword` | anonymous | `userId`, `code` | form, or "invalid or expired" |
| 9 | POST | `/Account/ResetPassword` | anonymous | `userIdHidden`, `codeHidden`, `newPassword`, `confirmPassword` | resets password |
| 10 | POST | `/Account/LogOff` | none (confirmed: no guard; an anonymous POST just signs out nothing and redirects) | none | 302 to `/` |
| 11 | GET | `/CustomerView` | Customer | none | own tickets only (`GetMyTickets`) |
| 12 | POST | `/CustomerView` | Customer | `commentTicketId`, `newCommentText` | adds a comment; on another customer's ticket it is silently ignored (RULE-033) |
| 13 | GET | `/SubmitRepair` | Customer | none | form |
| 14 | POST | `/SubmitRepair` | Customer | `description` | creates a ticket (SUBMITTED) |
| 15 | GET | `/EmployeeView` | Employee | none | unassigned and own tickets |
| 16 | POST | `/EmployeeView/Take` | Employee | `ticketId` | assign to me |
| 17 | POST | `/EmployeeView/Complete` | Employee | `completeTicketId`, `modalCommentBox` | complete; another employee's ticket is silently ignored (RULE-038); invalid comment is HTTP 500 (legacy defect LD-02) |
| 18 | POST | `/EmployeeView/Comment` | Employee | `addCommentTicketId`, `newCommentText` | adds a comment |
| 19 | GET | `/ManagerView` | Manager | none | employee and customer admin page |
| 20 | POST | `/ManagerView` | Manager | `cmd` plus form fields | one of: AddEmployee, EditEmployeeSelect, SaveEmployee, DeleteEmployee, ViewEmployee, AddCustomer, EditCustomerSelect, SaveCustomer, DeleteCustomer |
| 21 | GET | `/TicketDetailView` | Manager | `id`, `customerId`, `employeeId`, `ticketSearch`, `customerSearch`, `employeeSearch`, `commentSearch`, `q` | ticket, customer, employee and comment search |
| 22 | GET | `/AuditLogView` | Manager | `entityId`, `page`=1, `size`=10, `clear` | paged audit log |
| 23 | GET | `/Metrics` | Manager | none | chart data embedded as `metricsChartData` |

Not part of the contract: the template `HomeController` (Index, Privacy, Error), which SF-UI-08 says is excluded from the build.

## Role-by-permission matrix (draft; the security test target)

| Capability | Anonymous | Customer | Employee | Manager |
|---|---|---|---|---|
| Sign up, log in, forgot/reset password | yes | yes | yes | yes |
| Submit a repair, view own tickets | no | yes | no | no |
| Comment on own ticket | no | yes, **completed tickets only** (else `IllegalState`: "Comments can only be added to completed tickets.") | no | no |
| Employee comments on a ticket | no | no | only a ticket assigned to them; any other ticket is silently ignored | no |
| Comment on another customer's ticket | no | no effect (silent) | n/a | n/a |
| View unassigned and own tickets | no | no | yes | no |
| Take an unassigned ticket | no | no | yes | no |
| Take a ticket another employee holds | no | no | **succeeds, reassigns it** (legacy defect LD-03, kept) | no |
| Complete or comment on own assigned ticket | no | no | yes | no |
| Complete another employee's ticket | no | no | no effect (silent) | no |
| Add, edit, delete, view employees and customers | no | no | no | yes |
| Search tickets, comments, customers, employees | no | no | no | yes |
| Audit log, metrics | no | no | no | yes |

Confirmed 2026-12-22 against `Infrastructure/Security.cs`, `Services.cs` and `Repositories` (read, not yet re-run as tests):
- Customer ownership is enforced in the repository: `GetByIdForCustomer` matches ticket id and customer id, else null, so the comment is dropped.
- Employee view shows all unassigned tickets plus those assigned to them; they cannot see other employees' tickets in the list. Complete and Comment use `GetByIdForEmployee` (assigned to me), else silently ignored.
- `AssignToMe` guard checks `ticket.User != null` on an unloaded navigation, so it only blocks when the assignee is the acting employee. Another employee's ticket is reassigned. This is LD-03; the matrix records the behavior as it is, and the owner decides whether Spring reproduces it.
- Added 2026-12-22 while translating `User.AddComment`: a comment is allowed only on a COMPLETED ticket, for customers and employees alike. In MVC this error is caught and shown in the modal (400 with the same message in REST).
- Manager actions have no ownership rule; the manager id is only used for the audit entry.

## What this means for the design (decisions still open)
1. The acceptance suite drives server-rendered HTML through `IAppDriver`. A Spring REST API plus Angular has no such pages, so the suite needs either a third driver that maps each scenario to REST calls, or a recorded contract that both apps satisfy. Locked tests must not be edited, so this is a decision to make before any Spring code.
2. Rules that are "silently ignored" in HTML (RULE-033, RULE-038) have no obvious REST status code. The security design says 404 for others' records; that would change observable behavior and has to be a recorded decision.
3. Java 21 is not installed on this machine (JDK 11 only), so nothing can be built yet.
