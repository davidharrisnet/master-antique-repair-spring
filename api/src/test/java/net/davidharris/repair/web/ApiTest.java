package net.davidharris.repair.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import java.util.stream.Stream;
import net.davidharris.repair.domain.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** The role-by-permission matrix (CONTRACT-INVENTORY.md) as one parameterized test, plus the D1/D3 behaviors. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test-identity")
@Transactional
class ApiTest {
    @Autowired MockMvc mvc;
    @Autowired EntityManager em;

    Customer alice, carol; Employee bob, dave; Manager mia;
    int ticketId;

    <T extends User> T user(T u, String name) { u.setUserName(name); u.setCreatedAt(LocalDateTime.now()); em.persist(u); return u; }

    @BeforeEach void seed() {
        alice = user(new Customer(), "alice"); carol = user(new Customer(), "carol");
        bob = user(new Employee(), "bob"); dave = user(new Employee(), "dave");
        mia = user(new Manager(), "mia");
        Ticket t = Ticket.createSubmitted("clock", alice); em.persist(t);
        bob.takeTicket(t);
        em.flush();
        ticketId = t.getId();
    }

    MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u, String role) {
        return b.header("X-Test-User-Id", u.getId()).header("X-Test-Role", role);
    }

    static final String BODY = "{\"description\":\"x\",\"text\":\"x\",\"comment\":\"x\"}";

    /** role x endpoint -> allowed? (true = not 401/403). Anonymous is always 401. */
    static Stream<Arguments> matrix() {
        record E(String method, String path, String allowed) {}
        var endpoints = java.util.List.of(
            new E("GET", "/api/tickets/mine", "CUSTOMER"), new E("POST", "/api/tickets", "CUSTOMER"),
            new E("GET", "/api/tickets/unassigned", "EMPLOYEE"), new E("GET", "/api/tickets/assigned-to-me", "EMPLOYEE"),
            new E("POST", "/api/tickets/1/take", "EMPLOYEE"), new E("POST", "/api/tickets/1/complete", "EMPLOYEE"),
            new E("POST", "/api/tickets/1/comments", "CUSTOMER,EMPLOYEE"),
            new E("GET", "/api/tickets", "MANAGER"), new E("GET", "/api/tickets/1", "MANAGER"),
            new E("GET", "/api/employees", "MANAGER"), new E("GET", "/api/customers", "MANAGER"),
            new E("GET", "/api/comments?q=x", "MANAGER"), new E("GET", "/api/audit-log", "MANAGER"),
            new E("GET", "/api/metrics", "MANAGER"));
        return endpoints.stream().flatMap(e -> Stream.of("ANON", "CUSTOMER", "EMPLOYEE", "MANAGER")
            .map(r -> Arguments.of(e.method(), e.path(), r, e.allowed())));
    }

    @ParameterizedTest(name = "{2} {0} {1}") @MethodSource("matrix")
    void roleMatrix(String method, String path, String role, String allowed) throws Exception {
        var b = method.equals("GET") ? get(path) : post(path).contentType(MediaType.APPLICATION_JSON).content(BODY);
        if (!role.equals("ANON")) {
            User u = switch (role) { case "CUSTOMER" -> alice; case "EMPLOYEE" -> bob; default -> mia; };
            b = as(b, u, role);
        }
        int status = mvc.perform(b).andReturn().getResponse().getStatus();
        if (role.equals("ANON")) org.assertj.core.api.Assertions.assertThat(status).isEqualTo(401);
        else if (allowed.contains(role)) org.assertj.core.api.Assertions.assertThat(status).isNotIn(401, 403);
        else org.assertj.core.api.Assertions.assertThat(status).isEqualTo(403);
    }

    @Test void unmappedEndpointsAreDenied() throws Exception {
        mvc.perform(as(get("/api/nothing"), mia, "MANAGER")).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/health")).andExpect(status().isUnauthorized());
    }

    @Test void customerSeesOwnTicketsOnly() throws Exception {
        mvc.perform(as(get("/api/tickets/mine"), alice, "CUSTOMER")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(as(get("/api/tickets/mine"), carol, "CUSTOMER")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test void submitValidatesWithTheLegacyMessage() throws Exception {
        mvc.perform(as(post("/api/tickets").contentType(MediaType.APPLICATION_JSON).content("{\"description\":\" \"}"), alice, "CUSTOMER"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Please describe the item and the repair needed."));
        mvc.perform(as(post("/api/tickets").contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"new\"}"), alice, "CUSTOMER"))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.state").value("SUBMITTED"));
    }

    @Test void d1_otherUsersTicketIs404() throws Exception {
        String comment = "{\"comment\":\"done\"}";
        mvc.perform(as(post("/api/tickets/" + ticketId + "/complete").contentType(MediaType.APPLICATION_JSON).content(comment), dave, "EMPLOYEE"))
            .andExpect(status().isNotFound());
        mvc.perform(as(post("/api/tickets/" + ticketId + "/complete").contentType(MediaType.APPLICATION_JSON).content(comment), bob, "EMPLOYEE"))
            .andExpect(status().isNoContent());
        String c = "{\"text\":\"thanks\"}";
        mvc.perform(as(post("/api/tickets/" + ticketId + "/comments").contentType(MediaType.APPLICATION_JSON).content(c), carol, "CUSTOMER"))
            .andExpect(status().isNotFound());
        mvc.perform(as(post("/api/tickets/" + ticketId + "/comments").contentType(MediaType.APPLICATION_JSON).content(c), alice, "CUSTOMER"))
            .andExpect(status().isCreated());
    }

    @Test void commentOnOpenTicketIs400WithLegacyMessage() throws Exception {
        mvc.perform(as(post("/api/tickets/" + ticketId + "/comments").contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"hi\"}"), alice, "CUSTOMER"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Comments can only be added to completed tickets."));
    }

    @Test void ld02_invalidCompletionCommentIsStill500() throws Exception {
        String longComment = "{\"comment\":\"" + "x".repeat(2001) + "\"}";
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            mvc.perform(as(post("/api/tickets/" + ticketId + "/complete").contentType(MediaType.APPLICATION_JSON).content(longComment), bob, "EMPLOYEE")))
            .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test void commentSearchTrimsAndRejectsEmpty() throws Exception {
        mvc.perform(as(get("/api/comments").queryParam("q", "  "), mia, "MANAGER")).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Enter some text to search for."));
        mvc.perform(as(get("/api/comments").queryParam("q", " clock "), mia, "MANAGER")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }

    @Test void auditLogPagingClampsLikeLegacy() throws Exception {
        mvc.perform(as(get("/api/audit-log?page=99&size=7"), mia, "MANAGER")).andExpect(status().isOk())
            .andExpect(jsonPath("$.size").value(10)).andExpect(jsonPath("$.page").value(1));
    }

    @Test void managerTicketDetail404sWhenMissing() throws Exception {
        mvc.perform(as(get("/api/tickets/999999"), mia, "MANAGER")).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/tickets/" + ticketId), mia, "MANAGER")).andExpect(status().isOk())
            .andExpect(jsonPath("$.assignee.userName").value("bob"));
    }
}
