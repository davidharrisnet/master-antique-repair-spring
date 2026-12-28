package net.davidharris.repair.web;

import java.util.List;
import net.davidharris.repair.domain.*;
import net.davidharris.repair.service.*;
import net.davidharris.repair.web.Dtos.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/**
 * Customer and Employee ticket endpoints (REST-ENDPOINT-MAP.md). Role checks are in SecurityConfig.
 * Decision D1: a ticket the caller does not own answers 404 (legacy was a silent no-op).
 * Decision D3 / LD-02: an invalid completion comment is NOT caught, so it is HTTP 500, as legacy.
 * Only the read endpoints are @Transactional (their DTOs read lazy associations). The write endpoints must NOT be:
 * a service that throws inside an outer transaction marks it rollback-only, and the 400 answer would become a 500.
 */
@RestController
@RequestMapping("/api/tickets")
public class TicketsController {
    private final TicketService tickets;
    private final CommentService comments;

    public TicketsController(TicketService tickets, CommentService comments) {
        this.tickets = tickets;
        this.comments = comments;
    }

    private static Integer me(Authentication a) { return (Integer) a.getPrincipal(); }

    @Transactional(readOnly = true)
    @GetMapping("/mine")
    public List<TicketDto> mine(Authentication a) {
        return tickets.getMyTickets(me(a)).stream().map(t -> TicketDto.of(t, true)).toList();
    }

    @PostMapping
    public ResponseEntity<?> submit(@RequestBody NewTicket body, Authentication a) {
        // RULE-TKT-02: legacy's page validator answers a blank description before the domain rule runs.
        if (body.description() == null || body.description().isBlank()) {
            return ResponseEntity.badRequest().body(new ErrorBody("Please describe the item and the repair needed."));
        }
        try {
            Ticket t = tickets.submitTicket(me(a), body.description());
            if (t == null) return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
            return ResponseEntity.status(HttpStatus.CREATED).body(TicketDto.of(t, false));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(new ErrorBody(ex.getMessage()));
        }
    }

    @Transactional(readOnly = true)
    @GetMapping("/unassigned")
    public List<TicketDto> unassigned() {
        return tickets.getUnassignedWithCustomer().stream().map(t -> TicketDto.of(t, false)).toList();
    }

    @Transactional(readOnly = true)
    @GetMapping("/assigned-to-me")
    public List<TicketDto> assignedToMe(Authentication a) {
        return tickets.getAssignedTo(me(a)).stream().map(t -> TicketDto.of(t, true)).toList();
    }

    @PostMapping("/{id}/take")
    public ResponseEntity<Void> take(@PathVariable int id, Authentication a) {
        return tickets.assignToMe(id, me(a)) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @PostMapping("/{id}/complete")
    public ResponseEntity<Void> complete(@PathVariable int id, @RequestBody(required = false) Completion body, Authentication a) {
        boolean done = tickets.completeTicket(id, me(a), body == null ? null : body.comment());
        return done ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    /** One path for both roles; the caller's role picks which ownership rule applies. */
    @PostMapping("/{id}/comments")
    public ResponseEntity<?> comment(@PathVariable int id, @RequestBody NewComment body, Authentication a) {
        boolean customer = a.getAuthorities().stream().anyMatch(g -> g.getAuthority().equals("ROLE_CUSTOMER"));
        try {
            Comment c = customer ? comments.addCustomerComment(me(a), id, body.text())
                                 : comments.addEmployeeComment(me(a), id, body.text());
            if (c == null) return ResponseEntity.notFound().build();
            return ResponseEntity.status(HttpStatus.CREATED).body(CommentDto.of(c));
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return ResponseEntity.badRequest().body(new ErrorBody(ex.getMessage()));
        }
    }
}
