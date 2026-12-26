package net.davidharris.repair.service;

import net.davidharris.repair.domain.*;
import net.davidharris.repair.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Both methods return null when the user does not own the ticket (RULE-033); the API turns that into 404 (decision D1). */
@Service
@Transactional
public class CommentService {
    private final TicketRepository tickets;
    private final UserRepository users;
    private final CommentRepository comments;
    private final AuditLogRepository auditLogs;

    public CommentService(TicketRepository tickets, UserRepository users, CommentRepository comments, AuditLogRepository auditLogs) {
        this.tickets = tickets;
        this.users = users;
        this.comments = comments;
        this.auditLogs = auditLogs;
    }

    public Comment addCustomerComment(Integer customerId, int ticketId, String text) {
        Customer customer = customerId != null ? users.getCustomerById(customerId).orElse(null) : null;
        Ticket ticket = customer != null ? tickets.getByIdForCustomer(ticketId, customer.getId()).orElse(null) : null;
        if (customer == null || ticket == null) return null;
        return save(customer, customer.addComment(ticket, text));
    }

    public Comment addEmployeeComment(Integer employeeId, int ticketId, String text) {
        Employee employee = employeeId != null ? users.getEmployeeById(employeeId).orElse(null) : null;
        Ticket ticket = employee != null ? tickets.getByIdForEmployee(ticketId, employee.getId()).orElse(null) : null;
        if (employee == null || ticket == null) return null;
        return save(employee, employee.addComment(ticket, text));
    }

    private Comment save(User author, Comment comment) {
        comments.save(comment);
        auditLogs.save(AuditLog.of(author, AuditLog.ActionType.AddComment, AuditLog.EntityKind.Comment, comment.getId()));
        return comment;
    }
}
