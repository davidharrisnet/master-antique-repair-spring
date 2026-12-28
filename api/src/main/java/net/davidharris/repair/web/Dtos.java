package net.davidharris.repair.web;

import java.time.LocalDateTime;
import java.util.List;
import net.davidharris.repair.domain.*;

/** JSON shapes. Entities are never returned directly (lazy associations, and the security design forbids it). */
public final class Dtos {
    private Dtos() {}

    /** deleted drives the legacy "Deleted" label (RULE-SRCH). */
    public record UserRef(Integer id, String userName, boolean deleted) {
        static UserRef of(User u) { return u == null ? null : new UserRef(u.getId(), u.getUserName(), u.isDeleted()); }
    }

    public record CommentDto(Integer id, UserRef author, String text, LocalDateTime createdAt) {
        static CommentDto of(Comment c) { return new CommentDto(c.getId(), UserRef.of(c.getUser()), c.getText(), c.getCreatedAt()); }
    }

    public record TicketDto(Integer id, RepairState state, String description, UserRef customer, UserRef assignee,
                            LocalDateTime submittedDate, LocalDateTime assignedDate, LocalDateTime completedDate,
                            List<CommentDto> comments) {
        /** Comments are included only when the caller fetched them (the repositories do for list and detail views). */
        static TicketDto of(Ticket t, boolean withComments) {
            return new TicketDto(t.getId(), t.getState(), t.getDescription(), UserRef.of(t.getCustomer()), UserRef.of(t.getUser()),
                t.getSubmittedDate(), t.getAssignedDate(), t.getCompletedDate(),
                withComments ? t.getComments().stream().map(CommentDto::of).toList() : null);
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
