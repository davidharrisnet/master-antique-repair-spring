package net.davidharris.repair.web;

import java.util.List;
import net.davidharris.repair.domain.*;
import net.davidharris.repair.service.*;
import net.davidharris.repair.web.Dtos.*;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * Manager read endpoints. Adding, editing and deleting employees and customers wait for the security stage
 * (AccountService, see docs/DECISIONS.md).
 */
@RestController
@RequestMapping("/api")
@Transactional(readOnly = true)
public class ManagerController {
    private final SearchService search;
    private final AuditLogService audit;
    private final MetricsService metrics;

    public ManagerController(SearchService search, AuditLogService audit, MetricsService metrics) {
        this.search = search;
        this.audit = audit;
        this.metrics = metrics;
    }

    /** All by id (the search page's list), or with active=true the non-deleted ones by name (the manager page's list). */
    @GetMapping("/employees")
    public List<UserRef> employees(@RequestParam(defaultValue = "false") boolean active) {
        return (active ? search.getActiveEmployees() : search.getEmployeeDropdownList()).stream().map(UserRef::of).toList();
    }

    @GetMapping("/customers")
    public List<UserRef> customers(@RequestParam(defaultValue = "false") boolean active) {
        return (active ? search.getActiveCustomers() : search.getCustomerDropdownList()).stream().map(UserRef::of).toList();
    }

    @GetMapping("/employees/{id}")
    public ResponseEntity<PersonDto> employee(@PathVariable int id) {
        Employee e = search.getEmployeeById(id);
        return e == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(PersonDto.of(e));
    }

    @GetMapping("/customers/{id}")
    public ResponseEntity<PersonDto> customer(@PathVariable int id) {
        Customer c = search.getCustomerById(id);
        return c == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(PersonDto.of(c));
    }

    @GetMapping("/employees/{id}/tickets")
    public ResponseEntity<List<TicketDto>> employeeTickets(@PathVariable int id) {
        if (search.getEmployeeById(id) == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(search.getTicketsForEmployee(id).stream().map(t -> TicketDto.of(t, true)).toList());
    }

    @GetMapping("/customers/{id}/tickets")
    public ResponseEntity<List<TicketDto>> customerTickets(@PathVariable int id) {
        if (search.getCustomerById(id) == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(search.getTicketsForCustomer(id).stream().map(t -> TicketDto.of(t, true)).toList());
    }

    @GetMapping("/tickets")
    public List<TicketDto> allTickets() { return search.getTicketDropdownList().stream().map(t -> TicketDto.of(t, false)).toList(); }

    @GetMapping("/tickets/{id}")
    public ResponseEntity<TicketDto> ticket(@PathVariable int id) {
        Ticket t = search.getTicketDetail(id);
        return t == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(TicketDto.of(t, true));
    }

    /** Legacy: the text is trimmed; empty gives "Enter some text to search for.". */
    @GetMapping("/comments")
    public ResponseEntity<?> searchComments(@RequestParam(required = false) String q) {
        String text = q == null ? "" : q.trim();
        if (text.isEmpty()) return ResponseEntity.badRequest().body(new ErrorBody("Enter some text to search for."));
        return ResponseEntity.ok(search.searchComments(text));
    }

    /** Legacy AuditLogView: page size 10 or 20 (else 10); the page is clamped into range. */
    @GetMapping("/audit-log")
    public AuditPage auditLog(@RequestParam(required = false) Integer entityId,
                              @RequestParam(defaultValue = "1") int page,
                              @RequestParam(defaultValue = "10") int size) {
        if (size != 10 && size != 20) size = 10;
        List<AuditLog> logs = audit.getLogs(entityId);
        int pageCount = (logs.size() + size - 1) / size;
        int index = Math.max(0, Math.min(page - 1, Math.max(0, pageCount - 1)));
        List<AuditRow> rows = logs.stream().skip((long) index * size).limit(size).map(l -> new AuditRow(
            l.getId(), l.getTimestamp(), UserRef.of(l.getUser()), l.getAction(), l.getEntityType(), l.getEntityId(),
            l.getEntityType() == AuditLog.EntityKind.Ticket ? (Integer) l.getEntityId()
                : l.getEntityType() == AuditLog.EntityKind.Comment ? audit.getTicketIdForComment(l.getEntityId()) : null)).toList();
        return new AuditPage(rows, index + 1, size, pageCount, logs.size());
    }

    @GetMapping("/metrics")
    public MetricsSummary metrics() { return metrics.getSummary(); }
}
