package net.davidharris.repair.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import net.davidharris.repair.domain.*;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Statuses as a client sees them from a real server, over HTTP to the embedded Tomcat. MockMvc never
 * forwards to /error, so it showed the 403s, 400s and the LD-02 500 correctly while a live server
 * answered 401 for all of them (found by the live end-to-end run; fixed in SecurityConfig).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test-identity")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LiveServerStatusTest {
    @Value("${local.server.port}") int port;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    final HttpClient http = HttpClient.newHttpClient();

    Customer alice, carol; Employee bob; Manager mia;
    int ticketId;

    <T extends User> T user(T u, String name) { u.setUserName(name); u.setCreatedAt(LocalDateTime.now()); em.persist(u); return u; }

    // Committed (not rolled back as in ApiTest), so the server's own transactions can see it.
    @BeforeAll void data() {
        tx.executeWithoutResult(s -> {
            alice = user(new Customer(), "alice"); carol = user(new Customer(), "carol");
            bob = user(new Employee(), "bob"); mia = user(new Manager(), "mia");
            Ticket t = Ticket.createSubmitted("clock", alice); em.persist(t);
            bob.takeTicket(t);
            em.flush();
            ticketId = t.getId();
        });
    }

    HttpResponse<String> send(String method, String path, String json, User u, String role) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (u != null) b.header("X-Test-User-Id", String.valueOf(u.getId())).header("X-Test-Role", role);
        if (json == null) b.method(method, HttpRequest.BodyPublishers.noBody());
        else b.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(json));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test void wrongRoleIs403() throws Exception {
        assertThat(send("GET", "/api/employees", null, alice, "CUSTOMER").statusCode()).isEqualTo(403);
        assertThat(send("POST", "/api/tickets", "{\"description\":\"x\"}", bob, "EMPLOYEE").statusCode()).isEqualTo(403);
    }

    @Test void noIdentityIs401() throws Exception {
        assertThat(send("GET", "/api/tickets/mine", null, null, null).statusCode()).isEqualTo(401);
    }

    @Test void theErrorPageItselfIsStillDenied() throws Exception {
        assertThat(send("GET", "/error", null, null, null).statusCode()).isEqualTo(401);
        assertThat(send("GET", "/error", null, mia, "MANAGER").statusCode()).isEqualTo(403);
    }

    @Test void badInputIs400() throws Exception {
        assertThat(send("POST", "/api/tickets", "{bad", alice, "CUSTOMER").statusCode()).isEqualTo(400);
        assertThat(send("GET", "/api/tickets/abc", null, mia, "MANAGER").statusCode()).isEqualTo(400);
    }

    @Test void anotherCustomersTicketIs404_D1() throws Exception {
        assertThat(send("POST", "/api/tickets/" + ticketId + "/comments", "{\"text\":\"hi\"}", carol, "CUSTOMER").statusCode())
            .isEqualTo(404);
    }

    @Test void overLongCompletionCommentIs500_LD02() throws Exception {
        var r = send("POST", "/api/tickets/" + ticketId + "/complete", "{\"comment\":\"" + "z".repeat(2001) + "\"}", bob, "EMPLOYEE");
        assertThat(r.statusCode()).isEqualTo(500);
        // Non-revealing: no exception name, domain message or stack frame in the body.
        assertThat(r.body()).doesNotContain("Exception", "cannot exceed", "net.davidharris");
        RepairState state = tx.execute(s -> em.find(Ticket.class, ticketId).getState());
        assertThat(state).isEqualTo(RepairState.INPROGRESS);
    }
}
