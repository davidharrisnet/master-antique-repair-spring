package net.davidharris.repair.domain;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Domain rules read from the .NET port's Ticket.cs and User.cs (same messages, same order of checks). */
class DomainRulesTest {
    private Ticket completed() {
        Ticket t = Ticket.createSubmitted("broken clock", new Customer());
        t.setState(RepairState.COMPLETED);
        return t;
    }

    @Test void descriptionIsTrimmedAndTicketIsSubmitted() {
        Ticket t = Ticket.createSubmitted("  clock  ", new Customer());
        assertThat(t.getDescription()).isEqualTo("clock");
        assertThat(t.getState()).isEqualTo(RepairState.SUBMITTED);
        assertThat(t.getSubmittedDate()).isNotNull();
    }

    @Test void blankDescriptionIsRejected() {
        assertThatThrownBy(() -> Ticket.createSubmitted(" \t ", new Customer()))
            .isInstanceOf(IllegalArgumentException.class).hasMessage("Description is required.");
    }

    @Test void longDescriptionIsRejected() {
        assertThatThrownBy(() -> Ticket.createSubmitted("x".repeat(2001), new Customer()))
            .hasMessage("Description cannot exceed 2000 characters.");
        assertThat(Ticket.createSubmitted("x".repeat(2000), new Customer())).isNotNull();
    }

    @Test void controlCharactersAreRejectedButNewlineTabAreKept() {
        assertThatThrownBy(() -> Ticket.createSubmitted("a\u0007b", new Customer()))
            .hasMessage("Description contains invalid characters.");
        assertThat(Ticket.createSubmitted("a\nb\tc\r", new Customer()).getDescription()).isEqualTo("a\nb\tc");
    }

    @Test void commentsOnlyOnCompletedTickets() {
        Ticket open = Ticket.createSubmitted("x", new Customer());
        assertThatThrownBy(() -> new Customer().addComment(open, "hi"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Comments can only be added to completed tickets.");
    }

    @Test void commentValidation() {
        Customer c = new Customer();
        assertThatThrownBy(() -> c.addComment(completed(), " ")).hasMessage("Comment text is required.");
        assertThatThrownBy(() -> c.addComment(completed(), "x".repeat(2001))).hasMessage("Comment cannot exceed 2000 characters.");
        Ticket t = completed();
        Comment k = c.addComment(t, "  ok ");
        assertThat(k.getText()).isEqualTo("ok");
        assertThat(t.getComments()).containsExactly(k);
    }

    @Test void takeAndComplete() {
        Employee e = new Employee();
        Ticket t = Ticket.createSubmitted("x", new Customer());
        e.takeTicket(t);
        assertThat(t.getState()).isEqualTo(RepairState.INPROGRESS);
        assertThat(t.getUser()).isSameAs(e);
        assertThat(t.getAssignedDate()).isNotNull();
        e.completeTicket(t, "  ");
        assertThat(t.getState()).isEqualTo(RepairState.COMPLETED);
        assertThat(t.getComments()).isEmpty();
    }

    @Test void completeWithInvalidCommentThrowsAfterStateChange() {
        // LD-02: legacy has no guard; the state is already COMPLETED when the comment fails.
        Employee e = new Employee();
        Ticket t = Ticket.createSubmitted("x", new Customer());
        assertThatThrownBy(() -> e.completeTicket(t, "x".repeat(2001))).isInstanceOf(IllegalArgumentException.class);
        assertThat(t.getState()).isEqualTo(RepairState.COMPLETED);
    }

    @Test void deleteIsSoft() {
        Customer c = new Customer();
        c.delete();
        assertThat(c.isDeleted()).isTrue();
    }
}
