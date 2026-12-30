package net.davidharris.repair.seed;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.davidharris.repair.domain.*;
import net.davidharris.repair.repository.AuditLogRepository;
import net.davidharris.repair.repository.TicketRepository;
import net.davidharris.repair.repository.UserRepository;
import net.davidharris.repair.service.CommentService;
import net.davidharris.repair.service.TicketService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Translation of the legacy regression seed program (legacy repo:
 * MasterAntiqueRepair/MasterAntiqueRepairSeed/Program.cs; README "Regression seed data"): 1 Manager,
 * 3 Employees, 8 Customers and 24 Tickets through the real services, then every timestamp patched from
 * a fixed-seed System.Random so the counts are exactly reproducible.
 *
 * It runs once at startup under the "seed" profile and refuses a non-empty database, as legacy did.
 * It lives in test sources because the legacy seed is a separate console project, never part of the
 * web app, so it stays out of the production jar. Run the app with it (see TestRepairApiApplication):
 *   mvn spring-boot:test-run -Dspring-boot.run.profiles=test-identity,seed
 *
 * Differences from the C#, each forced by the Spring app as it stands:
 * - No passwords or roles: security is rebuilt (Cognito) in the security stage. The manager is saved
 *   directly, as legacy did (UserManager.Create, no audit row). Employees and customers are saved with the
 *   CreateUser audit row (actor: the manager) that legacy AccountService.AddEmployee/AddCustomer writes,
 *   because AccountService waits for the security stage; its name and password checks are not applied.
 * - Timestamps are patched with JPQL updates instead of entity setters: the Java domain has no setter for
 *   Ticket.SubmittedDate or AuditLog.Timestamp, and the seed must not add them. Each update must touch
 *   exactly one row, as legacy's .Single() lookups did. Like legacy's seed (and unlike the app itself),
 *   this rewrites audit timestamps; once the audit log is append-only by database grants, it needs a
 *   privileged account.
 * - The closing "Press any key" pause is left out: it runs inside a server.
 */
@Component
@Profile("seed")
public class RegressionSeed implements ApplicationRunner {

    /** One antique item drives a customer's three tickets (A ends COMPLETED, B ends INPROGRESS, C stays SUBMITTED). */
    record SeedItem(String descriptionA, String descriptionB, String descriptionC, String completionComment,
                    List<String> followUpComments) {}

    // Fixed, not time-based (legacy RandomSeed): every "random" choice is reproducible.
    static final int RANDOM_SEED = 20250917;

    static final SeedItem[] ITEMS = {
        new SeedItem(
            "Victorian mahogany writing desk — left rear leg has split at the joint and needs re-gluing and reinforcing; missing the brass pull on the top-left drawer.",
            "Victorian mahogany writing desk — the fold-down writing surface no longer stays latched shut.",
            "Victorian mahogany writing desk — leather desktop inlay is cracked and lifting at one corner.",
            "Re-glued and dowelled the rear leg joint, replaced the missing brass drawer pull with a period-correct match. Desk is sturdy and level again.",
            List.of(
                "Desk looks wonderful — you can barely tell the leg was ever broken. Thank you!",
                "Picked it up today, the drawer pull matches perfectly. Great work.",
                "So relieved you could save the original leather inlay too. Much appreciated!")),
        new SeedItem(
            "Set of six oak dining chairs — two chairs have loose seat joints that creak and wobble under weight.",
            "Set of six oak dining chairs — one chair's back spindle is cracked.",
            "Set of six oak dining chairs — upholstery on three seats is worn through at the front edge.",
            "Reinforced and re-glued the loose seat joints on both chairs with hide glue and corner blocks; no more wobble.",
            List.of(
                "The chairs feel solid again, no creaking at all. Really appreciate the quick turnaround.",
                "Used them for a dinner party last night — nobody could tell they'd ever been repaired.",
                "Thank you, the whole set finally matches again.")),
        new SeedItem(
            "Oak grandfather clock — pendulum has stopped swinging, suspect a bent escapement; case veneer also lifting on the right side.",
            "Oak grandfather clock — chime mechanism is silent, weights drop too fast.",
            "Oak grandfather clock — glass door hinge is loose and door won't latch.",
            "Re-glued the escapement pivot and adjusted the beat; pendulum now swings true and keeps time within a minute a week. Reset the chime timing and oiled the movement.",
            List.of(
                "Picked it up this afternoon — the chime is right on time again and the case looks great. Thanks for the careful work!",
                "It's been keeping perfect time all week. Couldn't be happier.",
                "My grandfather would be proud — thank you for treating it so carefully.")),
        new SeedItem(
            "Antique vanity table with tri-fold mirror — center mirror panel is cracked and the hinge on the left panel is broken.",
            "Antique vanity table with tri-fold mirror — one drawer is stuck and won't slide open.",
            "Antique vanity table with tri-fold mirror — veneer is peeling along the front edge.",
            "Replaced the cracked mirror pane with restoration glass and repaired the broken hinge; both side panels swing freely again.",
            List.of(
                "The mirror looks brand new and the hinge is smooth. So glad I didn't have to replace the whole piece.",
                "It's back in my bedroom and looks stunning. Thank you!",
                "Didn't expect the mirror to look this clear again — wonderful job.")),
        new SeedItem(
            "Cedar jewelry box with inlay lid — the lid hinge has pulled loose from the wood and the lid won't stay open.",
            "Cedar jewelry box with inlay lid — the small lock mechanism is jammed.",
            "Cedar jewelry box with inlay lid — inlay pattern on the lid has a missing piece near the corner.",
            "Reset the hinge screws into filled, redrilled pilot holes so the lid now stays open on its own; tested through a dozen open/close cycles.",
            List.of(
                "The lid stays open perfectly now — such a relief, this box was my grandmother's.",
                "Tested it a dozen times since bringing it home, works flawlessly.",
                "Thank you for treating something so sentimental with such care.")),
        new SeedItem(
            "Antique oak rocking chair — one rocker rail has a long crack running along the grain and flexes alarmingly when rocking.",
            "Antique oak rocking chair — armrest on the right side is loose.",
            "Antique oak rocking chair — finish is worn through on both armrests.",
            "Splined and clamped the cracked rocker rail with a matching oak insert and reinforced it from underneath. Tested with full weight rocking — completely stable now.",
            List.of(
                "It rocks smoothly again with no flex at all. Thank you for taking such care with it.",
                "Sat in it all evening, feels sturdier than when I bought it.",
                "You really saved this one — I thought it was beyond repair.")),
        new SeedItem(
            "Walnut armoire — one door won't close flush and rubs against the frame; interior shelf has sagged in the middle.",
            "Walnut armoire — the top cornice molding has separated from the case on one side.",
            "Walnut armoire — a small burn mark on the interior shelf needs refinishing.",
            "Rehung the door and adjusted the strike so it closes flush; added a discreet center support under the sagging shelf.",
            List.of(
                "Door closes perfectly now and the shelf doesn't sag anymore. Excellent work as always.",
                "Finally able to use the top shelf again without worrying about it collapsing.",
                "Looks like nothing ever happened to it. Thank you!")),
        new SeedItem(
            "Mahogany sideboard — the left cabinet door hinge is broken and the door hangs crooked; one leg wobbles on uneven contact.",
            "Mahogany sideboard — the top surface has several water rings that need refinishing.",
            "Mahogany sideboard — a decorative brass inlay strip is partially detached along the front edge.",
            "Replaced the broken hinge with a matching reproduction and shimmed/reset the wobbly leg so all four now sit flush.",
            List.of(
                "The door swings true again and it doesn't rock anymore. Really pleased with the fix.",
                "Already back in the dining room, works great.",
                "Appreciate you fitting the reproduction hinge so precisely."))
    };

    private final UserRepository users;
    private final TicketRepository tickets;
    private final AuditLogRepository auditLogs;
    private final TicketService ticketService;
    private final CommentService commentService;
    private final EntityManager em;
    private final TransactionTemplate tx;

    public RegressionSeed(UserRepository users, TicketRepository tickets, AuditLogRepository auditLogs,
                          TicketService ticketService, CommentService commentService, EntityManager em,
                          TransactionTemplate tx) {
        this.users = users;
        this.tickets = tickets;
        this.auditLogs = auditLogs;
        this.ticketService = ticketService;
        this.commentService = commentService;
        this.em = em;
        this.tx = tx;
    }

    @Override
    public void run(ApplicationArguments args) {
        // Captured once: every timestamp is an offset from this moment, so the data always lands inside
        // MetricsService's rolling 7-day window while the relative shape stays the same.
        LocalDateTime runStart = LocalDateTime.now();
        DotNetRandom random = new DotNetRandom(RANDOM_SEED);

        if (users.count() > 0 || tickets.count() > 0) {
            throw new IllegalStateException("Database is not empty. Reseeding on top of existing data would not produce identical counts.");
        }

        Manager manager = createManager(runStart);
        Employee[] employees = createEmployees(manager);
        Customer[] customers = createCustomers(manager);

        Ticket[] ticketA = new Ticket[8];
        Ticket[] ticketB = new Ticket[8];
        Ticket[] ticketC = new Ticket[8];
        createAndProgressTickets(customers, employees, ticketA, ticketB, ticketC);

        List<List<Comment>> followUpComments = addFollowUpComments(random, customers, ticketA);

        tx.executeWithoutResult(status ->
            patchTimestamps(random, runStart, employees, customers, ticketA, ticketB, ticketC, followUpComments));

        printSummary(employees);
    }

    private Manager createManager(LocalDateTime runStart) {
        Manager manager = new Manager();
        manager.setUserName("manager");
        manager.setCreatedAt(runStart.minusDays(7));
        return users.save(manager);
    }

    private Employee[] createEmployees(Manager manager) {
        Employee[] employees = new Employee[3];
        for (int e = 1; e <= 3; e++) {
            Employee employee = new Employee();
            employee.setUserName("employee" + e);
            employee.setCreatedAt(LocalDateTime.now());
            employees[e - 1] = saveWithCreateUserLog(manager, employee);
        }
        return employees;
    }

    private Customer[] createCustomers(Manager manager) {
        Customer[] customers = new Customer[8];
        for (int i = 1; i <= 8; i++) {
            Customer customer = new Customer();
            customer.setUserName("customer" + i);
            customer.setCreatedAt(LocalDateTime.now());
            customers[i - 1] = saveWithCreateUserLog(manager, customer);
        }
        return customers;
    }

    /** What legacy AccountService.AddEmployee/AddCustomer persists, without the Identity parts (see class comment). */
    private <T extends User> T saveWithCreateUserLog(Manager manager, T user) {
        T saved = users.save(user);
        auditLogs.save(AuditLog.of(manager, AuditLog.ActionType.CreateUser, AuditLog.EntityKind.User, saved.getId()));
        return saved;
    }

    private void createAndProgressTickets(Customer[] customers, Employee[] employees,
                                          Ticket[] a, Ticket[] b, Ticket[] c) {
        for (int i = 1; i <= 8; i++) {
            SeedItem item = ITEMS[i - 1];
            a[i - 1] = ticketService.submitTicket(customers[i - 1].getId(), item.descriptionA());
            b[i - 1] = ticketService.submitTicket(customers[i - 1].getId(), item.descriptionB());
            c[i - 1] = ticketService.submitTicket(customers[i - 1].getId(), item.descriptionC());
            // c[i-1] stays SUBMITTED forever - never assigned
        }

        for (int i = 1; i <= 8; i++) {
            // employee1<-customers{1,4,7} employee2<-{2,5,8} employee3<-{3,6}
            Integer employeeId = employees[(i - 1) % 3].getId();
            ticketService.assignToMe(a[i - 1].getId(), employeeId);
            ticketService.assignToMe(b[i - 1].getId(), employeeId); // stays INPROGRESS forever
            ticketService.completeTicket(a[i - 1].getId(), employeeId, ITEMS[i - 1].completionComment());
        }
    }

    // Each customer gets 1-3 follow-up comments, drawn from the seeded generator, using that item's first N lines.
    private List<List<Comment>> addFollowUpComments(DotNetRandom random, Customer[] customers, Ticket[] ticketA) {
        List<List<Comment>> followUps = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            int count = random.next(1, 4); // 1, 2, or 3
            List<Comment> comments = new ArrayList<>();
            for (int n = 0; n < count; n++) {
                comments.add(commentService.addCustomerComment(
                    customers[i - 1].getId(), ticketA[i - 1].getId(), ITEMS[i - 1].followUpComments().get(n)));
            }
            followUps.add(comments);
        }
        return followUps;
    }

    // The services stamped the real time; this overwrites it from the seeded generator, in the same draw
    // order as legacy, so every run gives the same counts (the exact times also depend on the time of day
    // the seed runs, through the two "not in the future" clamps, as in legacy).
    private void patchTimestamps(DotNetRandom random, LocalDateTime runStart, Employee[] employees, Customer[] customers,
                                 Ticket[] ticketA, Ticket[] ticketB, Ticket[] ticketC, List<List<Comment>> followUpComments) {
        for (int e = 1; e <= 3; e++) {
            LocalDateTime createdAt = runStart.minusDays(7).plusMinutes(10L * e);
            setUserCreatedAt(employees[e - 1].getId(), createdAt);
            setAuditTimestamp(AuditLog.EntityKind.User, employees[e - 1].getId(), AuditLog.ActionType.CreateUser, createdAt);
        }

        for (int i = 1; i <= 8; i++) {
            LocalDateTime customerCreatedAt = runStart.minusDays(6).plusMinutes(15L * i);
            setUserCreatedAt(customers[i - 1].getId(), customerCreatedAt);
            setAuditTimestamp(AuditLog.EntityKind.User, customers[i - 1].getId(), AuditLog.ActionType.CreateUser, customerCreatedAt);

            int a = ticketA[i - 1].getId();
            int b = ticketB[i - 1].getId();
            int c = ticketC[i - 1].getId();
            Integer employeeId = employees[(i - 1) % 3].getId();

            // Completion: a random day in the 7-day window (0 = today .. -6) at a random time of day, never in the future.
            LocalDateTime completedDate = randomTimeOnDay(random, runStart, -random.next(0, 7));
            if (completedDate.isAfter(runStart)) {
                completedDate = runStart.minusMinutes(random.next(1, 60));
            }
            // Open-to-close duration varies (1-5 days).
            LocalDateTime aSubmitted = completedDate.minusDays(random.next(1, 6)).minusMinutes(random.next(0, 1440));
            LocalDateTime aAssigned = aSubmitted.plusMinutes(random.next(15, 480));

            LocalDateTime bSubmitted = randomTimeOnDay(random, runStart, -random.next(1, 8));
            LocalDateTime bAssigned = bSubmitted.plusMinutes(random.next(15, 480));

            LocalDateTime cSubmitted = randomTimeOnDay(random, runStart, -random.next(1, 8));

            setTicketDates(a, aSubmitted, aAssigned, completedDate);
            setTicketDates(b, bSubmitted, bAssigned, null);
            setTicketDates(c, cSubmitted, null, null);

            setAuditTimestamp(AuditLog.EntityKind.Ticket, a, AuditLog.ActionType.CreateTicket, aSubmitted);
            setAuditTimestamp(AuditLog.EntityKind.Ticket, b, AuditLog.ActionType.CreateTicket, bSubmitted);
            setAuditTimestamp(AuditLog.EntityKind.Ticket, c, AuditLog.ActionType.CreateTicket, cSubmitted);

            setAuditTimestamp(AuditLog.EntityKind.Ticket, a, AuditLog.ActionType.AssignTicket, aAssigned);
            setAuditTimestamp(AuditLog.EntityKind.Ticket, b, AuditLog.ActionType.AssignTicket, bAssigned);

            setAuditTimestamp(AuditLog.EntityKind.Ticket, a, AuditLog.ActionType.CompleteTicket, completedDate);

            // The completion comment is the one on ticket A posted by the employee (the follow-ups are the customer's).
            exactlyOne(em.createQuery("update Comment c set c.createdAt = :t where c.ticket.id = :ticket and c.user.id = :user")
                .setParameter("t", completedDate).setParameter("ticket", a).setParameter("user", employeeId),
                "completion comment on ticket " + a);

            // Each follow-up lands 10 minutes to 2 days after completion, never in the future.
            for (Comment comment : followUpComments.get(i - 1)) {
                LocalDateTime createdAt = completedDate.plusMinutes(random.next(10, 2880));
                if (createdAt.isAfter(runStart)) {
                    createdAt = runStart.minusMinutes(random.next(1, 30));
                }
                exactlyOne(em.createQuery("update Comment c set c.createdAt = :t where c.id = :id")
                    .setParameter("t", createdAt).setParameter("id", comment.getId()), "comment " + comment.getId());
                setAuditTimestamp(AuditLog.EntityKind.Comment, comment.getId(), AuditLog.ActionType.AddComment, createdAt);
            }
        }
    }

    /** A random time of day, dayOffset days from runStart's date (dayOffset <= 0). */
    private static LocalDateTime randomTimeOnDay(DotNetRandom random, LocalDateTime runStart, int dayOffset) {
        return runStart.toLocalDate().plusDays(dayOffset).atStartOfDay().plusSeconds(random.next(0, 86400));
    }

    private void setUserCreatedAt(int userId, LocalDateTime createdAt) {
        exactlyOne(em.createQuery("update User u set u.createdAt = :t where u.id = :id")
            .setParameter("t", createdAt).setParameter("id", userId), "user " + userId);
    }

    /** Sets the dates legacy's patch sets; a null leaves that column as the service stamped it (legacy did not touch it). */
    private void setTicketDates(int ticketId, LocalDateTime submitted, LocalDateTime assigned, LocalDateTime completed) {
        exactlyOne(em.createQuery("update Ticket t set t.submittedDate = :t where t.id = :id")
            .setParameter("t", submitted).setParameter("id", ticketId), "ticket " + ticketId);
        if (assigned != null) {
            exactlyOne(em.createQuery("update Ticket t set t.assignedDate = :t where t.id = :id")
                .setParameter("t", assigned).setParameter("id", ticketId), "ticket " + ticketId);
        }
        if (completed != null) {
            exactlyOne(em.createQuery("update Ticket t set t.completedDate = :t where t.id = :id")
                .setParameter("t", completed).setParameter("id", ticketId), "ticket " + ticketId);
        }
    }

    // Every (EntityType, EntityId, Action) triple is unique in this dataset, so exactly one row must match.
    private void setAuditTimestamp(AuditLog.EntityKind entityType, int entityId, AuditLog.ActionType action, LocalDateTime timestamp) {
        exactlyOne(em.createQuery("update AuditLog a set a.timestamp = :t where a.entityType = :type and a.entityId = :id and a.action = :action")
            .setParameter("t", timestamp).setParameter("type", entityType).setParameter("id", entityId).setParameter("action", action),
            action + " " + entityType + " " + entityId);
    }

    private static void exactlyOne(Query update, String what) {
        int rows = update.executeUpdate();
        if (rows != 1) throw new IllegalStateException("Expected exactly one row for " + what + ", updated " + rows);
    }

    private void printSummary(Employee[] employees) {
        System.out.println();
        System.out.println("Seed complete. Golden numbers:");
        System.out.println();

        // Printed in stored-number order, the order of README's table. Legacy ordered by g.Key.ToString()
        // inside an EF6 query; how EF6 translated that for an enum was not checked. Only the counts matter.
        System.out.println("AuditLog by action:");
        List<Object[]> byAction = new ArrayList<>(em.createQuery(
            "select a.action, count(a) from AuditLog a group by a.action", Object[].class).getResultList());
        byAction.sort(Comparator.comparing(row -> ((AuditLog.ActionType) row[0]).ordinal()));
        for (Object[] row : byAction) System.out.printf("  %-18s %d%n", row[0], row[1]);
        System.out.printf("  %-18s %d%n", "TOTAL", auditLogs.count());
        System.out.println();

        System.out.println("Comments table rows: " + em.createQuery("select count(c) from Comment c", Long.class).getSingleResult());
        System.out.println();

        System.out.println("Tickets by state:");
        List<Object[]> byState = new ArrayList<>(em.createQuery(
            "select t.state, count(t) from Ticket t group by t.state", Object[].class).getResultList());
        byState.sort(Comparator.comparing(row -> ((RepairState) row[0]).ordinal()));
        for (Object[] row : byState) System.out.printf("  %-12s %d%n", row[0], row[1]);
        System.out.println();

        System.out.println("Assigned tickets per employee:");
        for (Employee employee : employees) {
            long count = em.createQuery("select count(t) from Ticket t where t.user.id = :id", Long.class)
                .setParameter("id", employee.getId()).getSingleResult();
            System.out.printf("  %-12s %d%n", employee.getUserName(), count);
        }
        System.out.println();
    }
}
