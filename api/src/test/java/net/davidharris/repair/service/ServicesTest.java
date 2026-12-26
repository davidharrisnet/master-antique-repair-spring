package net.davidharris.repair.service;

import static org.assertj.core.api.Assertions.*;

import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import java.util.List;
import net.davidharris.repair.domain.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

/** Service behavior from the .NET port's Services.cs and the recorded rules (RULE-033, RULE-038, LD-02, LD-03). */
@DataJpaTest
@Import({TicketService.class, CommentService.class, AuditLogService.class, SearchService.class, MetricsService.class})
class ServicesTest {
    @Autowired EntityManager em;
    @Autowired TicketService tickets;
    @Autowired CommentService comments;
    @Autowired AuditLogService audit;
    @Autowired SearchService search;
    @Autowired MetricsService metrics;

    Customer alice, carol; Employee bob, dave; Manager mgr;

    <T extends User> T user(T u, String name) { u.setUserName(name); u.setCreatedAt(LocalDateTime.now()); em.persist(u); return u; }

    @BeforeEach void seed() {
        alice = user(new Customer(), "alice"); carol = user(new Customer(), "carol");
        bob = user(new Employee(), "bob"); dave = user(new Employee(), "dave");
        mgr = user(new Manager(), "mia");
        em.flush();
    }

    @Test void submitWritesAuditAndUnknownCustomerReturnsNull() {
        Ticket t = tickets.submitTicket(alice.getId(), "clock");
        assertThat(t.getState()).isEqualTo(RepairState.SUBMITTED);
        assertThat(audit.getLogs(t.getId())).extracting(AuditLog::getAction).containsExactly(AuditLog.ActionType.CreateTicket);
        assertThat(tickets.submitTicket(bob.getId(), "x")).isNull();   // an employee is not a customer
        assertThat(tickets.submitTicket(null, "x")).isNull();
        assertThatThrownBy(() -> tickets.submitTicket(alice.getId(), " ")).hasMessage("Description is required.");
    }

    @Test void customerSeesOnlyOwnTicketsNewestFirst() {
        Ticket a1 = tickets.submitTicket(alice.getId(), "one");
        Ticket a2 = tickets.submitTicket(alice.getId(), "two");
        tickets.submitTicket(carol.getId(), "other");
        assertThat(tickets.getMyTickets(alice.getId())).containsExactly(a2, a1);
        assertThat(tickets.getMyTickets(null)).isEmpty();
    }

    @Test void takeCompleteAndAudit() {
        Ticket t = tickets.submitTicket(alice.getId(), "clock");
        tickets.assignToMe(t.getId(), bob.getId());
        assertThat(t.getState()).isEqualTo(RepairState.INPROGRESS);
        assertThat(tickets.getUnassigned()).doesNotContain(t);
        assertThat(tickets.getAssignedTo(bob.getId())).containsExactly(t);
        tickets.completeTicket(t.getId(), bob.getId(), "done");
        assertThat(t.getState()).isEqualTo(RepairState.COMPLETED);
        assertThat(t.getComments()).extracting(Comment::getText).containsExactly("done");
        assertThat(audit.getLogs(t.getId())).extracting(AuditLog::getAction)
            .containsExactlyInAnyOrder(AuditLog.ActionType.CreateTicket, AuditLog.ActionType.AssignTicket, AuditLog.ActionType.CompleteTicket);
    }

    @Test void ld03_takeReassignsAnotherEmployeesTicket_butNotYourOwn() {
        Ticket t = tickets.submitTicket(alice.getId(), "clock");
        tickets.assignToMe(t.getId(), bob.getId());
        em.flush(); em.clear();
        tickets.assignToMe(t.getId(), dave.getId());                  // LD-03: succeeds
        em.flush(); em.clear();
        assertThat(em.find(Ticket.class, t.getId()).getUser().getId()).isEqualTo(dave.getId());
        long before = audit.getLogs(t.getId()).size();
        tickets.assignToMe(t.getId(), dave.getId());                  // own ticket: the guard fires, no new audit row
        assertThat(audit.getLogs(t.getId())).hasSize((int) before);
    }

    @Test void rule038_completeOnAnotherEmployeesTicketIsIgnored() {
        Ticket t = tickets.submitTicket(alice.getId(), "clock");
        tickets.assignToMe(t.getId(), bob.getId());
        tickets.completeTicket(t.getId(), dave.getId(), "sneaky");
        assertThat(t.getState()).isEqualTo(RepairState.INPROGRESS);
        assertThat(t.getComments()).isEmpty();
    }

    @Test void ld02_invalidCompletionCommentThrows() {
        Ticket t = tickets.submitTicket(alice.getId(), "clock");
        tickets.assignToMe(t.getId(), bob.getId());
        assertThatThrownBy(() -> tickets.completeTicket(t.getId(), bob.getId(), "x".repeat(2001)))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test void rule033_customerCommentOnOthersTicketIsIgnoredAndOwnNeedsCompleted() {
        Ticket t = tickets.submitTicket(alice.getId(), "clock");
        tickets.assignToMe(t.getId(), bob.getId());
        assertThatThrownBy(() -> comments.addCustomerComment(alice.getId(), t.getId(), "hi"))
            .isInstanceOf(IllegalStateException.class).hasMessage("Comments can only be added to completed tickets.");
        tickets.completeTicket(t.getId(), bob.getId(), null);
        assertThat(comments.addCustomerComment(carol.getId(), t.getId(), "not mine")).isNull();
        Comment c = comments.addCustomerComment(alice.getId(), t.getId(), "thanks");
        assertThat(c.getId()).isNotNull();
        assertThat(audit.getTicketIdForComment(c.getId())).isEqualTo(t.getId());
        assertThat(audit.getTicketIdForComment(999999)).isNull();
        assertThat(comments.addEmployeeComment(dave.getId(), t.getId(), "x")).isNull();
        assertThat(comments.addEmployeeComment(bob.getId(), t.getId(), "welcome")).isNotNull();
    }

    @Test void auditLogIsNewestFirstAndFilterable() throws Exception {
        Ticket t = tickets.submitTicket(alice.getId(), "clock");
        Thread.sleep(5);
        tickets.assignToMe(t.getId(), bob.getId());
        List<AuditLog> all = audit.getLogs(null);
        assertThat(all.get(0).getTimestamp()).isAfterOrEqualTo(all.get(all.size() - 1).getTimestamp());
        assertThat(audit.getLogs(t.getId())).hasSize(2);
        assertThat(audit.getLogs(-5)).isEmpty();
    }

    @Test void searchIsCaseInsensitiveWildcardsAreLiteralAndNewestFirst() {
        Ticket t = tickets.submitTicket(alice.getId(), "Grandfather CLOCK 100% broken");
        tickets.assignToMe(t.getId(), bob.getId());
        tickets.completeTicket(t.getId(), bob.getId(), "replaced the clock spring");
        List<CommentSearchResult> r = search.searchComments("clock");
        assertThat(r).extracting(CommentSearchResult::type).containsExactlyInAnyOrder("Comment", "Ticket Description");
        assertThat(r.get(0).posted()).isAfterOrEqualTo(r.get(1).posted());
        assertThat(search.searchComments("100%")).hasSize(1);
        assertThat(search.searchComments("1_0")).isEmpty();
        assertThat(search.searchComments("nomatch")).isEmpty();
        assertThat(search.getTicketDetail(t.getId()).getComments()).hasSize(1);
        assertThat(search.getTicketDetail(999999)).isNull();
        assertThat(search.getEmployeeDropdownList()).extracting(User::getUserName).containsExactly("bob", "dave");
        assertThat(search.getCustomerById(bob.getId())).isNull();
    }

    @Test void metricsWithNoCompletedTicketsHasNoData() {
        assertThat(metrics.getSummary().hasData).isFalse();
    }

    @Test void metricsCountsTodayCompletions() {
        Ticket t1 = tickets.submitTicket(alice.getId(), "a");
        Ticket t2 = tickets.submitTicket(alice.getId(), "b");
        tickets.assignToMe(t1.getId(), bob.getId()); tickets.assignToMe(t2.getId(), bob.getId());
        tickets.completeTicket(t1.getId(), bob.getId(), "c1");
        tickets.completeTicket(t2.getId(), bob.getId(), null);
        comments.addCustomerComment(alice.getId(), t1.getId(), "thanks");
        em.flush();
        MetricsSummary m = metrics.getSummary();
        assertThat(m.hasData).isTrue();
        assertThat(m.days).hasSize(1);                                  // the window starts at the earliest completion day
        assertThat(m.periodTotal).isEqualTo(2);
        assertThat(m.createdInPeriod).isEqualTo(2);
        assertThat(m.closedCreatedRatio).isEqualTo(1.0);
        assertThat(m.busiestEmployeeLabel).isEqualTo("bob");
        assertThat(m.busiestEmployeeTotal).isEqualTo(2);
        assertThat(m.employeeSeries).extracting(MetricsSummary.EmployeeSeriesEntry::label).containsExactly("bob", "dave");
        assertThat(m.totalComments).isEqualTo(2);
        assertThat(m.customerCommentCount).isEqualTo(1);
        assertThat(m.employeeCommentCount).isEqualTo(1);
        assertThat(m.mostCommentedTicketId).isEqualTo(t1.getId());
        assertThat(m.mostCommentedTicketCount).isEqualTo(2);
        assertThat(m.quietDays).isZero();
        assertThat(m.customerCommentCounts).containsExactly(new MetricsSummary.NamedCount("alice", 1));
    }
}
