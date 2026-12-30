package net.davidharris.repair.service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Stream;
import net.davidharris.repair.domain.*;
import net.davidharris.repair.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class SearchService {
    private final TicketRepository tickets;
    private final UserRepository users;
    private final CommentRepository comments;

    public SearchService(TicketRepository tickets, UserRepository users, CommentRepository comments) {
        this.tickets = tickets;
        this.users = users;
        this.comments = comments;
    }

    public List<Ticket> getTicketDropdownList() { return tickets.getAllOrderedById(); }
    public Ticket getTicketDetail(int id) { return tickets.getByIdWithCustomerAndUser(id).orElse(null); }
    public List<Customer> getCustomerDropdownList() { return users.getAllCustomersOrderedById(); }
    public Customer getCustomerById(int id) { return users.getCustomerById(id).orElse(null); }
    public List<Ticket> getTicketsForCustomer(int id) { return tickets.getByCustomer(id); }
    public List<Employee> getEmployeeDropdownList() { return users.getAllEmployeesOrderedById(); }
    /** Legacy AccountService.GetActiveEmployees / GetActiveCustomers; here until AccountService is translated. */
    public List<Employee> getActiveEmployees() { return users.getActiveEmployeesOrderedByName(); }
    public List<Customer> getActiveCustomers() { return users.getActiveCustomers(); }
    public Employee getEmployeeById(int id) { return users.getEmployeeById(id).orElse(null); }
    public List<Ticket> getTicketsForEmployee(int id) { return tickets.getByEmployee(id); }

    /** Comments first, then ticket descriptions, newest first (stable sort, as LINQ's OrderByDescending). */
    public List<CommentSearchResult> searchComments(String text) {
        String t = text == null ? "" : text; // legacy: Contains(null) throws; the pages never pass null (to confirm)
        Stream<CommentSearchResult> commentMatches = comments.searchByTextContains(t).stream()
            .map(c -> new CommentSearchResult("Comment", c.getText(), c.getUser().getUserName(), c.getCreatedAt(), c.getTicket().getId()));
        Stream<CommentSearchResult> descriptionMatches = tickets.searchByDescriptionContains(t).stream()
            .map(k -> new CommentSearchResult("Ticket Description", k.getDescription(), k.getCustomer().getUserName(),
                k.getSubmittedDate() != null ? k.getSubmittedDate() : LocalDateTime.MIN, k.getId()));
        return Stream.concat(commentMatches, descriptionMatches)
            .sorted(Comparator.comparing(CommentSearchResult::posted).reversed())
            .toList();
    }
}
