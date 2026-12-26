package net.davidharris.repair.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "Tickets")
public class Ticket {
    private static final int MAX_DESCRIPTION_LENGTH = 2000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "Id")
    private Integer id;

    /** The assigned employee (legacy column User_Id). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "User_Id")
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "Customer_Id")
    private Customer customer;

    @Column(name = "State")
    private RepairState state;

    @Column(name = "Description", length = MAX_DESCRIPTION_LENGTH)
    private String description;

    @Column(name = "SubmittedDate") private LocalDateTime submittedDate;
    @Column(name = "AssignedDate") private LocalDateTime assignedDate;
    @Column(name = "CompletedDate") private LocalDateTime completedDate;

    @OneToMany(mappedBy = "ticket", cascade = CascadeType.ALL)
    @OrderBy("id")
    private List<Comment> comments = new ArrayList<>();

    public Integer getId() { return id; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public Customer getCustomer() { return customer; }
    public RepairState getState() { return state; }
    public void setState(RepairState state) { this.state = state; }
    public String getDescription() { return description; }
    public LocalDateTime getSubmittedDate() { return submittedDate; }
    public LocalDateTime getAssignedDate() { return assignedDate; }
    public void setAssignedDate(LocalDateTime d) { assignedDate = d; }
    public LocalDateTime getCompletedDate() { return completedDate; }
    public void setCompletedDate(LocalDateTime d) { completedDate = d; }
    public List<Comment> getComments() { return comments; }

    public static Ticket createSubmitted(String description, Customer customer) {
        if (CSharpText.isNullOrWhiteSpace(description)) {
            throw new IllegalArgumentException("Description is required.");
        }
        String trimmed = CSharpText.trim(description);
        if (trimmed.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("Description cannot exceed " + MAX_DESCRIPTION_LENGTH + " characters.");
        }
        if (CSharpText.hasDisallowedControl(trimmed)) {
            throw new IllegalArgumentException("Description contains invalid characters.");
        }
        Ticket t = new Ticket();
        t.description = trimmed;
        t.customer = customer;
        t.state = RepairState.SUBMITTED;
        t.submittedDate = LocalDateTime.now();
        return t;
    }
}
