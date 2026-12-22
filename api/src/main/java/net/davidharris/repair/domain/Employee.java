package net.davidharris.repair.domain;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@DiscriminatorValue("Employee")
public class Employee extends User {
    public void takeTicket(Ticket ticket) {
        ticket.setUser(this);
        ticket.setState(RepairState.INPROGRESS);
        ticket.setAssignedDate(LocalDateTime.now());
    }

    public void completeTicket(Ticket ticket, String comment) {
        ticket.setState(RepairState.COMPLETED);
        ticket.setCompletedDate(LocalDateTime.now());
        if (!CSharpText.isNullOrWhiteSpace(comment)) {
            addComment(ticket, comment);
        }
    }
}
