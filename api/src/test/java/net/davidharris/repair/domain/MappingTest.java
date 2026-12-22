package net.davidharris.repair.domain;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;

/** The legacy schema names survive: Users.Name, Discriminator values, Tickets.User_Id/Customer_Id, int enums. */
@DataJpaTest
class MappingTest {
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;

    @Test void legacyTableAndColumnNames() {
        Customer c = new Customer(); c.setUserName("alice"); em.persist(c);
        Employee e = new Employee(); e.setUserName("bob"); em.persist(e);
        Ticket t = Ticket.createSubmitted("clock", c); em.persist(t);
        e.takeTicket(t);
        e.completeTicket(t, "fixed");
        em.persist(AuditLog.of(e, AuditLog.ActionType.CompleteTicket, AuditLog.EntityKind.Ticket, t.getId()));
        em.flush();

        List<String> kinds = jdbc.queryForList("SELECT Discriminator FROM Users ORDER BY Id", String.class);
        assertThat(kinds).containsExactly("Customer", "Employee");
        assertThat(jdbc.queryForObject("SELECT Name FROM Users WHERE Id = ?", String.class, c.getId())).isEqualTo("alice");
        assertThat(jdbc.queryForObject("SELECT State FROM Tickets", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT Customer_Id FROM Tickets", Integer.class)).isEqualTo(c.getId());
        assertThat(jdbc.queryForObject("SELECT User_Id FROM Tickets", Integer.class)).isEqualTo(e.getId());
        assertThat(jdbc.queryForObject("SELECT Action FROM AuditLogs", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM Comments WHERE TicketId = ?", Integer.class, t.getId())).isEqualTo(1);
    }
}
