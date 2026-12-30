package net.davidharris.repair.web;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import net.davidharris.repair.domain.*;
import org.hibernate.Hibernate;

/** JSON shapes. Entities are never returned directly (lazy associations, and the security design forbids it). */
public final class Dtos {
    private Dtos() {}

    /** deleted drives the legacy "Deleted" label (RULE-SRCH). */
    public record UserRef(Integer id, String userName, boolean deleted, String role) {
        static UserRef of(User u) { return u == null ? null : new UserRef(u.getId(), u.getUserName(), u.isDeleted(), roleOf(u)); }
    }

    /** The pages list employee and customer comments apart, so clients must know which kind of user wrote one. */
    private static String roleOf(User u) {
        return switch (Hibernate.unproxy(u)) { // a lazy proxy hides the subclass
            case Customer c -> "CUSTOMER";
            case Employee e -> "EMPLOYEE";
            case Manager m -> "MANAGER";
            default -> null;
        };
    }

    /** The manager's customer and employee panels, which also show when the account was created. */
    public record PersonDto(Integer id, String userName, boolean deleted, LocalDateTime createdAt) {
        static PersonDto of(User u) { return new PersonDto(u.getId(), u.getUserName(), u.isDeleted(), u.getCreatedAt()); }
    }

    public record CommentDto(Integer id, UserRef author, String text, LocalDateTime createdAt) {
        static CommentDto of(Comment c) { return new CommentDto(c.getId(), UserRef.of(c.getUser()), c.getText(), c.getCreatedAt()); }
    }

    public record TicketDto(Integer id, RepairState state, String description, UserRef customer, UserRef assignee,
                            LocalDateTime submittedDate, LocalDateTime assignedDate, LocalDateTime completedDate,
                            List<CommentDto> comments) {
        /** Comments are included only when the caller fetched them (the repositories do for list and detail views), oldest first as the pages show them. */
        static TicketDto of(Ticket t, boolean withComments) {
            return new TicketDto(t.getId(), t.getState(), t.getDescription(), UserRef.of(t.getCustomer()), UserRef.of(t.getUser()),
                t.getSubmittedDate(), t.getAssignedDate(), t.getCompletedDate(),
                withComments ? t.getComments().stream()
                    .sorted(Comparator.comparing(Comment::getCreatedAt)).map(CommentDto::of).toList() : null);
        }
    }

    public record NewTicket(@jakarta.validation.constraints.Size(max = 100000) String description) {}
    public record NewComment(@jakarta.validation.constraints.Size(max = 100000) String text) {}
    public record Completion(@jakarta.validation.constraints.Size(max = 100000) String comment) {}
    public record ErrorBody(String message) {}

    public record AuditRow(Integer id, LocalDateTime timestamp, UserRef user, AuditLog.ActionType action,
                           AuditLog.EntityKind entityType, int entityId, Integer ticketId) {}
    public record AuditPage(List<AuditRow> items, int page, int size, int pageCount, int total) {}
}
