package net.davidharris.repair.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import java.time.LocalDateTime;
import net.davidharris.repair.domain.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Rule-keyed REST tests: the Spring counterpart of the locked acceptance scenarios, named by the
 * same RULE ids (analysis/antique-repair/BUSINESS_RULES.md). Not transactional: each request commits,
 * as in a real run, so rollback behavior (RULE-EMP-04) is observable. Data uses unique names.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test-identity")
class RuleTraceTest {
    @Autowired MockMvc mvc;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;

    int n;
    String u(String p) { return p + System.nanoTime() + "_" + (n++); }

    <T extends User> int newUser(T u, String prefix) {
        return tx.execute(s -> { u.setUserName(u(prefix)); u.setCreatedAt(LocalDateTime.now()); em.persist(u); return u.getId(); });
    }
    int customer() { return newUser(new Customer(), "cust"); }
    int employee() { return newUser(new Employee(), "emp"); }
    int manager() { return newUser(new Manager(), "mgr"); }

    MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, int id, String role) {
        return b.header("X-Test-User-Id", id).header("X-Test-Role", role);
    }
    MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) { return b.contentType(MediaType.APPLICATION_JSON).content(body); }
    String q(String s) { return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\t", "\\t").replace("\r", "\\r") + "\""; }

    int submit(int cust, String text) throws Exception {
        String res = mvc.perform(as(json(post("/api/tickets"), "{\"description\":" + q(text) + "}"), cust, "CUSTOMER"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(res, "$.id");
    }
    void take(int emp, int t) throws Exception { mvc.perform(as(post("/api/tickets/" + t + "/take"), emp, "EMPLOYEE")).andExpect(status().isNoContent()); }
    void complete(int emp, int t, String c) throws Exception {
        mvc.perform(as(json(post("/api/tickets/" + t + "/complete"), "{\"comment\":" + q(c) + "}"), emp, "EMPLOYEE")).andExpect(status().isNoContent());
    }
    int completedTicket(int cust, int emp) throws Exception { int t = submit(cust, "clock " + u("")); take(emp, t); complete(emp, t, ""); return t; }
    Ticket reload(int id) { return tx.execute(s -> { Ticket t = em.find(Ticket.class, id); t.getComments().size(); return t; }); }
    long audits(int entityId, AuditLog.ActionType a, AuditLog.EntityKind k) {
        return tx.execute(s -> em.createQuery("select count(x) from AuditLog x where x.entityId=:i and x.action=:a and x.entityType=:k", Long.class)
            .setParameter("i", entityId).setParameter("a", a).setParameter("k", k).getSingleResult());
    }

    @Test void RULE_024_TKT_01_submit_trims_creates_submitted_unassigned_and_audits() throws Exception {
        int c = customer();
        int t = submit(c, "  fix my clock  ");
        Ticket k = reload(t);
        assertThat(k.getDescription()).isEqualTo("fix my clock");
        assertThat(k.getState()).isEqualTo(RepairState.SUBMITTED);
        assertThat(k.getUser()).isNull();
        assertThat(audits(t, AuditLog.ActionType.CreateTicket, AuditLog.EntityKind.Ticket)).isEqualTo(1);
    }

    @Test void RULE_025_TKT_02_blank_description_message() throws Exception {
        mvc.perform(as(json(post("/api/tickets"), "{\"description\":\"   \"}"), customer(), "CUSTOMER"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Please describe the item and the repair needed."));
    }

    @Test void RULE_026_TKT_03_description_length() throws Exception {
        int c = customer();
        submit(c, "x".repeat(2000));
        mvc.perform(as(json(post("/api/tickets"), "{\"description\":" + q("x".repeat(2001)) + "}"), c, "CUSTOMER"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Description cannot exceed 2000 characters."));
    }

    @Test void RULE_027_TKT_04_control_characters() throws Exception {
        int c = customer();
        mvc.perform(as(json(post("/api/tickets"), "{\"description\":\"a\\u0007b\"}"), c, "CUSTOMER"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Description contains invalid characters."));
        submit(c, "line1\nline2\ttab");
    }

    @Test void RULE_028_TKT_05_customer_sees_only_own_tickets_newest_first() throws Exception {
        int a = customer(), b = customer();
        int t1 = submit(a, "one"), t2 = submit(a, "two"); submit(b, "other");
        String res = mvc.perform(as(get("/api/tickets/mine"), a, "CUSTOMER")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<java.util.List<Integer>>read(res, "$[*].id")).containsExactly(t2, t1);
    }

    @Test void RULE_030_CMT_01_comment_requires_completed_ticket() throws Exception {
        int c = customer(); int t = submit(c, "x");
        mvc.perform(as(json(post("/api/tickets/" + t + "/comments"), "{\"text\":\"news?\"}"), c, "CUSTOMER"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Comments can only be added to completed tickets."));
        assertThat(reload(t).getComments()).isEmpty();
    }

    @Test void RULE_031_CMT_02_customer_comment_trimmed_saved_audited() throws Exception {
        int c = customer(), e = employee(); int t = completedTicket(c, e);
        String res = mvc.perform(as(json(post("/api/tickets/" + t + "/comments"), "{\"text\":\"  thanks  \"}"), c, "CUSTOMER"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int id = JsonPath.read(res, "$.id");
        assertThat(reload(t).getComments()).extracting(Comment::getText).containsExactly("thanks");
        assertThat(audits(id, AuditLog.ActionType.AddComment, AuditLog.EntityKind.Comment)).isEqualTo(1);
    }

    @Test void RULE_032_CMT_03_comment_validation_messages() throws Exception {
        int c = customer(), e = employee(); int t = completedTicket(c, e);
        mvc.perform(as(json(post("/api/tickets/" + t + "/comments"), "{\"text\":\"\"}"), c, "CUSTOMER"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Comment text is required."));
        mvc.perform(as(json(post("/api/tickets/" + t + "/comments"), "{\"text\":" + q("y".repeat(2001)) + "}"), c, "CUSTOMER"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("Comment cannot exceed 2000 characters."));
    }

    @Test void RULE_033_CMT_04_comment_on_someone_elses_ticket_changes_nothing_D1_404() throws Exception {
        int owner = customer(), other = customer(), e = employee(); int t = completedTicket(owner, e);
        mvc.perform(as(json(post("/api/tickets/" + t + "/comments"), "{\"text\":\"not mine\"}"), other, "CUSTOMER")).andExpect(status().isNotFound());
        assertThat(reload(t).getComments()).isEmpty();
    }

    @Test void RULE_034_EMP_01_take_sets_inprogress_assignee_date_and_audits() throws Exception {
        int c = customer(), e = employee(); int t = submit(c, "x");
        take(e, t);
        Ticket k = reload(t);
        assertThat(k.getState()).isEqualTo(RepairState.INPROGRESS);
        assertThat(k.getUser().getId()).isEqualTo(e);
        assertThat(k.getAssignedDate()).isNotNull();
        assertThat(audits(t, AuditLog.ActionType.AssignTicket, AuditLog.EntityKind.Ticket)).isEqualTo(1);
    }

    @Test void RULE_035_EMP_02_complete_with_comment_audits_only_CompleteTicket() throws Exception {
        int c = customer(), e = employee(); int t = submit(c, "x"); take(e, t);
        complete(e, t, "all done");
        Ticket k = reload(t);
        assertThat(k.getState()).isEqualTo(RepairState.COMPLETED);
        assertThat(k.getCompletedDate()).isNotNull();
        assertThat(k.getComments()).extracting(Comment::getText).containsExactly("all done");
        assertThat(audits(t, AuditLog.ActionType.CompleteTicket, AuditLog.EntityKind.Ticket)).isEqualTo(1);
        assertThat(audits(k.getComments().get(0).getId(), AuditLog.ActionType.AddComment, AuditLog.EntityKind.Comment)).isZero();
    }

    @Test void RULE_036_EMP_03_blank_completion_comment_adds_none() throws Exception {
        int c = customer(), e = employee(); int t = submit(c, "x"); take(e, t);
        complete(e, t, "   ");
        assertThat(reload(t).getComments()).isEmpty();
    }

    @Test void RULE_037_EMP_04_overlong_completion_comment_is_500_and_ticket_unchanged() throws Exception {
        int c = customer(), e = employee(); int t = submit(c, "x"); take(e, t);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            mvc.perform(as(json(post("/api/tickets/" + t + "/complete"), "{\"comment\":" + q("z".repeat(2001)) + "}"), e, "EMPLOYEE")))
            .hasRootCauseInstanceOf(IllegalArgumentException.class);
        Ticket k = reload(t);
        assertThat(k.getState()).isEqualTo(RepairState.INPROGRESS);
        assertThat(k.getCompletedDate()).isNull();
    }

    @Test void RULE_038_EMP_05_cannot_complete_someone_elses_ticket_D1_404() throws Exception {
        int c = customer(), e1 = employee(), e2 = employee(); int t = submit(c, "x"); take(e1, t);
        mvc.perform(as(json(post("/api/tickets/" + t + "/complete"), "{\"comment\":\"x\"}"), e2, "EMPLOYEE")).andExpect(status().isNotFound());
        assertThat(reload(t).getState()).isEqualTo(RepairState.INPROGRESS);
    }

    @Test void RULE_039_EMP_06_LD03_stale_take_reassigns() throws Exception {
        int c = customer(), e1 = employee(), e2 = employee(); int t = submit(c, "x"); take(e1, t);
        take(e2, t);
        assertThat(reload(t).getUser().getId()).isEqualTo(e2);
    }

    @Test void RULE_040_EMP_07_employee_comments_on_own_completed_ticket() throws Exception {
        int c = customer(), e = employee(); int t = completedTicket(c, e);
        mvc.perform(as(json(post("/api/tickets/" + t + "/comments"), "{\"text\":\"pick up anytime\"}"), e, "EMPLOYEE")).andExpect(status().isCreated());
        assertThat(reload(t).getComments()).hasSize(1);
    }

    @Test void RULE_049_MGR_08_view_employee_lists_assigned_tickets() throws Exception {
        int c = customer(), e = employee(), m = manager(); int t = submit(c, "x"); take(e, t);
        mvc.perform(as(get("/api/employees/" + e + "/tickets"), m, "MANAGER")).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(t));
        mvc.perform(as(get("/api/employees/" + employee() + "/tickets"), m, "MANAGER")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test void RULE_050_MGR_09_unassigned_list_shows_customer_name() throws Exception {
        // As the MANAGER: until 2026-12-29 this test wrongly asked as an employee (found by equivalence/compare_data.py).
        // Managers read every ticket, so the client keeps the ones with no assignee; no extra permission is needed.
        int c = customer(), m = manager(); int t = submit(c, "x");
        String res = mvc.perform(as(get("/api/tickets"), m, "MANAGER")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<java.util.List<String>>read(res, "$[?(@.id==" + t + " && @.assignee==null)].customer.userName")).hasSize(1).doesNotContainNull();
    }

    @Test void data_the_pages_show_comment_author_kind_created_date_and_active_list() throws Exception {
        int c = customer(), e = employee(), m = manager(); int t = submit(c, "x"); take(e, t); complete(e, t, "done");
        mvc.perform(as(json(post("/api/tickets/" + t + "/comments"), "{\"text\":\"thanks\"}"), c, "CUSTOMER")).andExpect(status().isCreated());
        mvc.perform(as(get("/api/tickets/" + t), m, "MANAGER")).andExpect(jsonPath("$.comments[0].author.role").value("EMPLOYEE"))
            .andExpect(jsonPath("$.comments[1].author.role").value("CUSTOMER"));
        for (String who : new String[] {"employees/" + e, "customers/" + c}) {
            mvc.perform(as(get("/api/" + who), m, "MANAGER")).andExpect(status().isOk()).andExpect(jsonPath("$.createdAt").exists());
        }
        for (String list : new String[] {"employees", "customers"}) {
            String res = mvc.perform(as(get("/api/" + list + "?active=true"), m, "MANAGER")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(JsonPath.<java.util.List<Boolean>>read(res, "$[*].deleted")).isNotEmpty().doesNotContain(true);
            assertThat(JsonPath.<java.util.List<String>>read(res, "$[*].userName")).isSortedAccordingTo(String.CASE_INSENSITIVE_ORDER);
        }
    }

    @Test void RULE_051_SRCH_ticket_detail_comment_search_and_deleted_label() throws Exception {
        int c = customer(), e = employee(), m = manager(); int t = completedTicket(c, e);
        String marker = u("zq");
        mvc.perform(as(json(post("/api/tickets/" + t + "/comments"), "{\"text\":\"note " + marker + "\"}"), c, "CUSTOMER")).andExpect(status().isCreated());
        String res = mvc.perform(as(get("/api/comments").queryParam("q", marker.toUpperCase()), m, "MANAGER")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<java.util.List<Integer>>read(res, "$[*].ticketId")).containsExactly(t);
        tx.executeWithoutResult(s -> em.find(Employee.class, e).delete());
        mvc.perform(as(get("/api/tickets/" + t), m, "MANAGER")).andExpect(jsonPath("$.assignee.deleted").value(true))
            .andExpect(jsonPath("$.customer.deleted").value(false));
        mvc.perform(as(get("/api/tickets/999999"), m, "MANAGER")).andExpect(status().isNotFound());
    }

    @Test void RULE_052_AUD_01_audit_log_newest_first_filterable_with_view_links() throws Exception {
        int c = customer(), e = employee(), m = manager(); int t = completedTicket(c, e);
        mvc.perform(as(json(post("/api/tickets/" + t + "/comments"), "{\"text\":\"hi\"}"), c, "CUSTOMER")).andExpect(status().isCreated());
        String res = mvc.perform(as(get("/api/audit-log").queryParam("entityId", "" + t), m, "MANAGER")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<java.util.List<String>>read(res, "$.items[*].action")).contains("CreateTicket", "AssignTicket", "CompleteTicket");
        assertThat(JsonPath.<java.util.List<Integer>>read(res, "$.items[*].ticketId")).containsOnly(t);
        String all = mvc.perform(as(get("/api/audit-log").queryParam("size", "20"), m, "MANAGER")).andReturn().getResponse().getContentAsString();
        java.util.List<String> ts = JsonPath.read(all, "$.items[*].timestamp");
        assertThat(ts).isSortedAccordingTo(java.util.Comparator.<String>reverseOrder());
        // the comment's View link resolves to its ticket
        assertThat(JsonPath.<java.util.List<Integer>>read(all, "$.items[?(@.entityType=='Comment')].ticketId")).doesNotContainNull();
    }

    @Test void RULE_053_MET_01_metrics_window_and_series() throws Exception {
        int c = customer(), e = employee(), m = manager(); completedTicket(c, e);
        mvc.perform(as(get("/api/metrics"), m, "MANAGER")).andExpect(status().isOk()).andExpect(jsonPath("$.hasData").value(true))
            .andExpect(jsonPath("$.days.length()").value(org.hamcrest.Matchers.lessThanOrEqualTo(7)));
    }
}
