package net.davidharris.repair.service;

import java.util.List;
import net.davidharris.repair.domain.*;
import net.davidharris.repair.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class TicketService {
    private final TicketRepository tickets;
    private final UserRepository users;
    private final AuditLogRepository auditLogs;

    public TicketService(TicketRepository tickets, UserRepository users, AuditLogRepository auditLogs) {
        this.tickets = tickets;
        this.users = users;
        this.auditLogs = auditLogs;
    }

    /** Returns null when the customer is unknown, as legacy does. */
    public Ticket submitTicket(Integer customerId, String description) {
        Customer customer = customerId != null ? users.getCustomerById(customerId).orElse(null) : null;
        if (customer == null) return null;
        Ticket ticket = Ticket.createSubmitted(description, customer);
        tickets.save(ticket);
        auditLogs.save(AuditLog.of(customer, AuditLog.ActionType.CreateTicket, AuditLog.EntityKind.Ticket, ticket.getId()));
        return ticket;
    }

    @Transactional(readOnly = true)
    public List<Ticket> getMyTickets(Integer customerId) {
        return customerId != null ? tickets.getByCustomer(customerId) : List.of();
    }

    @Transactional(readOnly = true)
    public List<Ticket> getUnassigned() { return tickets.getUnassigned(); }

    @Transactional(readOnly = true)
    public List<Ticket> getUnassignedWithCustomer() { return tickets.getUnassignedWithCustomer(); }

    @Transactional(readOnly = true)
    public List<Ticket> getAssignedTo(Integer employeeId) {
        return employeeId != null ? tickets.getByEmployee(employeeId) : List.of();
    }

    /**
     * Legacy quirk kept (LD-03, decision D2): the "already taken" guard checks ticket.User, which
     * legacy's GetById does not load. It only held when the assignee was already tracked by the
     * context, i.e. when the assignee is the acting employee. A ticket held by another employee
     * is reassigned. Here the guard is written to match: it fires only for the same employee.
     */
    public boolean assignToMe(int ticketId, Integer employeeId) {
        Employee employee = employeeId != null ? users.getEmployeeById(employeeId).orElse(null) : null;
        Ticket ticket = tickets.findById(ticketId).orElse(null);
        if (employee == null || ticket == null) return false;
        User assignee = ticket.getUser();
        if (assignee != null && employee.getId().equals(assignee.getId())) return true;
        employee.takeTicket(ticket);
        auditLogs.save(AuditLog.of(employee, AuditLog.ActionType.AssignTicket, AuditLog.EntityKind.Ticket, ticket.getId()));
        return true;
    }

    /** Returns false when nothing was done (the API answers 404, decision D1). An unassigned or other employee's ticket is silently ignored (RULE-038). An invalid comment throws (LD-02). */
    public boolean completeTicket(int ticketId, Integer employeeId, String comment) {
        Employee employee = employeeId != null ? users.getEmployeeById(employeeId).orElse(null) : null;
        Ticket ticket = employee != null ? tickets.getByIdForEmployee(ticketId, employee.getId()).orElse(null) : null;
        if (employee == null || ticket == null) return false;
        employee.completeTicket(ticket, comment);
        auditLogs.save(AuditLog.of(employee, AuditLog.ActionType.CompleteTicket, AuditLog.EntityKind.Ticket, ticket.getId()));
        return true;
    }
}
