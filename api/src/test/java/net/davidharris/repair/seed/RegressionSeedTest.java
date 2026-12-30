package net.davidharris.repair.seed;

import static net.davidharris.repair.domain.AuditLog.ActionType.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import net.davidharris.repair.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * The seed runs at context start ("seed" profile). The expected numbers are the legacy README's
 * "Regression seed data" table and "Ticket assignment" sentence, which legacy's seed produces.
 */
@SpringBootTest
@ActiveProfiles("seed")
class RegressionSeedTest {

    @Autowired EntityManager em;

    private long count(String jpql) {
        return em.createQuery(jpql, Long.class).getSingleResult();
    }

    @Test
    void goldenNumbersMatchTheLegacyReadme() {
        Map<AuditLog.ActionType, Long> byAction = em.createQuery(
                "select a.action, count(a) from AuditLog a group by a.action", Object[].class)
            .getResultList().stream().collect(Collectors.toMap(r -> (AuditLog.ActionType) r[0], r -> (Long) r[1]));
        assertThat(byAction).containsOnly(
            entry(CreateUser, 11L), entry(CreateTicket, 24L), entry(AssignTicket, 16L),
            entry(CompleteTicket, 8L), entry(AddComment, 18L));
        assertThat(count("select count(a) from AuditLog a")).isEqualTo(77);
        assertThat(count("select count(c) from Comment c")).isEqualTo(26);

        Map<RepairState, Long> byState = em.createQuery(
                "select t.state, count(t) from Ticket t group by t.state", Object[].class)
            .getResultList().stream().collect(Collectors.toMap(r -> (RepairState) r[0], r -> (Long) r[1]));
        assertThat(byState).containsOnly(
            entry(RepairState.SUBMITTED, 8L), entry(RepairState.INPROGRESS, 8L), entry(RepairState.COMPLETED, 8L));

        // employee3 ends up with 4 tickets, the other two get 6 each.
        List<Object[]> perEmployee = em.createQuery(
            "select u.userName, count(t) from Ticket t join t.user u group by u.userName order by u.userName", Object[].class).getResultList();
        assertThat(perEmployee).extracting(r -> r[0] + "=" + r[1]).containsExactly("employee1=6", "employee2=6", "employee3=4");

        assertThat(count("select count(m) from Manager m")).isEqualTo(1);
        assertThat(count("select count(e) from Employee e")).isEqualTo(3);
        assertThat(count("select count(c) from Customer c")).isEqualTo(8);
    }

    @Test
    void followUpCountsComeFromTheDotNetSequence() {
        // One completion comment per completed ticket plus the drawn follow-ups 2,3,2,2,2,2,3,2 (see DotNetRandomTest).
        List<Long> perCompletedTicket = em.createQuery(
                "select count(c) from Comment c where c.ticket.state = :s group by c.ticket.id order by c.ticket.id", Long.class)
            .setParameter("s", RepairState.COMPLETED).getResultList();
        assertThat(perCompletedTicket).containsExactly(3L, 4L, 3L, 3L, 3L, 3L, 4L, 3L);
    }

    @Test
    void completionsLandInTheMetricsWindowAndTheClampedTimesAreNotInTheFuture() {
        // The manager is created at runStart - 7 days, which gives back the seed's runStart.
        LocalDateTime runStart = em.createQuery("select m from Manager m", Manager.class).getSingleResult().getCreatedAt().plusDays(7);
        LocalDateTime windowStart = runStart.toLocalDate().minusDays(6).atStartOfDay();

        List<Ticket> completed = em.createQuery("select t from Ticket t where t.state = :s", Ticket.class)
            .setParameter("s", RepairState.COMPLETED).getResultList();
        assertThat(completed).hasSize(8).allSatisfy(t -> {
            assertThat(t.getCompletedDate()).isBetween(windowStart, runStart);
            assertThat(t.getSubmittedDate()).isBefore(t.getAssignedDate());
            assertThat(t.getAssignedDate()).isBefore(t.getCompletedDate());
        });

        // Legacy clamps completion and comment times to runStart. It does not clamp an INPROGRESS ticket's
        // assigned time (submitted late yesterday + up to 8 hours), so that one is not checked here.
        assertThat(em.createQuery("select c.createdAt from Comment c", LocalDateTime.class).getResultList())
            .hasSize(26).allSatisfy(t -> assertThat(t).isBeforeOrEqualTo(runStart));
    }
}
