# Data comparison rule: .NET app pages against the Spring API (decision D5)

**Status: accepted by David Harris (owner), 2026-12-29,** after runs 01 to 04 were made with it. A change to this rule needs a new approval and a new run.

`compare_data.py` applies this rule. It asks: *for the same rows, does the API return the data each .NET page shows?* It does not test the Angular screens, writes, or security.

## Same data
1. A new database is copied from the legacy one, which is only read.
2. Every date in the copy moves forward by the same whole number of days, so the newest row is from today. Otherwise the 7-day metrics window would be empty.
3. All .NET logins happen first, because each writes an audit row. The rows are then exported and loaded into Spring's in-memory H2 with the same ids.

## What is compared

| Page | API | Fields |
|---|---|---|
| Customer page, 8 customers | `/api/tickets/mine` | id, description, state, submitted, employee comments, customer comments |
| Employee page, 3 employees | `/unassigned`, `/assigned-to-me` | the above plus assigned and completed |
| Manager page | `/api/tickets` (those with no assignee), `/api/employees?active=true`, `/api/customers?active=true` | unassigned tickets with customer; active accounts by name |
| Search: lists | `/api/tickets`, `/customers`, `/employees` | ids, names, deleted flag |
| Search: every ticket, customer and employee, plus 4 ids that don't exist | `/{id}`, `/{id}/tickets` | every field shown, or "not found" |
| Search: 13 comment searches | `/api/comments` | type, text, author, posted, ticket |
| Audit log: 5 filters, page sizes 10 and 20, every page and one past the end | `/api/audit-log` | every column and the View link's ticket |
| Metrics | `/api/metrics` | every figure and all the chart data |

**Order counts.** Lists must match in order.

## What is made equal before comparing
- Whitespace runs become one space, on both sides. .NET puts a narrow no-break space before AM/PM.
- API times are formatted as the page shows them (`12/13/2026 9:05 AM`), so a difference in seconds is not seen.
- API averages are rounded as the page rounds them (one decimal; the ratio two).

Nothing else is masked. If the page shows something the API does not return, that is a difference (`<not in API>`).

## Not covered
- Manager account forms, sign-in pages, writes, and the Angular display.
- SQL Server's own text matching and sorting: Spring runs on H2 here, because the Java SQL Server driver cannot connect to LocalDB.

## Approval
The script never approves a difference. A person records an accepted difference in `docs/DECISIONS.md`, with their name.
