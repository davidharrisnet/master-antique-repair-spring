package net.davidharris.repair.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Legacy User, table-per-hierarchy in table Users with a Discriminator column.
 * Not carried over (security is rebuilt, see CLAUDE.md "Security stage"): password hash,
 * security stamp, lockout and the other Identity columns. Not ported, as in the .NET port:
 * EditComment/DeleteComment (no callers).
 */
@Entity
@Table(name = "Users")
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "Discriminator", length = 128)
@DiscriminatorValue("User")
public class User {
    private static final int MAX_COMMENT_LENGTH = 2000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "Id")
    private Integer id;

    @Column(name = "Name", nullable = false, length = 256)
    private String userName;

    @Column(name = "CreatedAt")
    private LocalDateTime createdAt;

    @Column(name = "DeletedAt")
    private LocalDateTime deletedAt;

    @OneToMany(mappedBy = "user")
    private List<Ticket> tickets = new ArrayList<>();

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getDeletedAt() { return deletedAt; }
    public List<Ticket> getTickets() { return tickets; }

    public boolean isDeleted() { return deletedAt != null; }

    public void delete() { deletedAt = LocalDateTime.now(); }

    private static String validateCommentText(String text) {
        if (CSharpText.isNullOrWhiteSpace(text)) {
            throw new IllegalArgumentException("Comment text is required.");
        }
        String trimmed = CSharpText.trim(text);
        if (trimmed.length() > MAX_COMMENT_LENGTH) {
            throw new IllegalArgumentException("Comment cannot exceed " + MAX_COMMENT_LENGTH + " characters.");
        }
        if (CSharpText.hasDisallowedControl(trimmed)) {
            throw new IllegalArgumentException("Comment contains invalid characters.");
        }
        return trimmed;
    }

    /** Legacy AddComment. IllegalStateException stands for InvalidOperationException. */
    public Comment addComment(Ticket ticket, String text) {
        if (ticket.getState() != RepairState.COMPLETED) {
            throw new IllegalStateException("Comments can only be added to completed tickets.");
        }
        Comment comment = new Comment();
        comment.setUser(this);
        comment.setTicket(ticket);
        comment.setText(validateCommentText(text));
        comment.setCreatedAt(LocalDateTime.now());
        ticket.getComments().add(comment);
        return comment;
    }
}
