package net.davidharris.repair.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** Legacy AuditLog: append-only. Enums are stored as ordinals (int), as legacy. */
@Entity
@Table(name = "AuditLogs")
public class AuditLog {
    public enum ActionType {
        CreateUser, Login, CreateTicket, AssignTicket, CompleteTicket, AddComment, EditComment,
        DeleteComment, RequestPasswordReset, ResetPassword, EditUser, DeleteUser
    }

    public enum EntityKind { User, Ticket, Comment }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "Id")
    private Integer id;

    @Column(name = "Timestamp")
    private LocalDateTime timestamp;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "UserId")
    private User user;

    @Column(name = "Action")
    private ActionType action;

    @Column(name = "EntityType")
    private EntityKind entityType;

    @Column(name = "EntityId")
    private int entityId;

    /** Legacy AuditLogger.Log: builds the row; the caller persists it. */
    public static AuditLog of(User actor, ActionType action, EntityKind entityType, int entityId) {
        AuditLog a = new AuditLog();
        a.timestamp = LocalDateTime.now();
        a.user = actor;
        a.action = action;
        a.entityType = entityType;
        a.entityId = entityId;
        return a;
    }

    public Integer getId() { return id; }
    public LocalDateTime getTimestamp() { return timestamp; }
    public User getUser() { return user; }
    public ActionType getAction() { return action; }
    public EntityKind getEntityType() { return entityType; }
    public int getEntityId() { return entityId; }
}
