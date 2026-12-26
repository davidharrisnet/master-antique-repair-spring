package net.davidharris.repair.service;

import java.text.Collator;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;
import net.davidharris.repair.domain.*;
import net.davidharris.repair.repository.*;
import net.davidharris.repair.service.MetricsSummary.*;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Legacy MetricsService without behavioural change. Two .NET behaviors are matched on purpose:
 * LINQ OrderBy/OrderByDescending are stable (so are Java's sorts), and string OrderBy uses the
 * culture comparer (Collator for en-US here, not ordinal order).
 */
@Service
@Transactional(readOnly = true)
public class MetricsService {
    private final TicketRepository tickets;
    private final UserRepository users;
    private final CommentRepository comments;

    public MetricsService(TicketRepository tickets, UserRepository users, CommentRepository comments) {
        this.tickets = tickets;
        this.users = users;
        this.comments = comments;
    }

    private static boolean is(Comment c, Class<? extends User> type) {
        return type.isInstance(Hibernate.unproxy(c.getUser())); // lazy proxies hide the subclass
    }

    public MetricsSummary getSummary() {
        List<Ticket> completed = tickets.getCompleted();
        MetricsSummary s = new MetricsSummary();
        if (completed.isEmpty()) {
            s.hasData = false;
            return s;
        }

        LocalDate today = LocalDate.now();
        LocalDate earliest = completed.stream().map(t -> t.getCompletedDate().toLocalDate()).min(Comparator.naturalOrder()).get();
        LocalDate windowStart = today.minusDays(6);
        if (windowStart.isBefore(earliest)) windowStart = earliest;

        List<LocalDate> days = new ArrayList<>();
        for (LocalDate d = windowStart; !d.isAfter(today); d = d.plusDays(1)) days.add(d);

        Collator collator = Collator.getInstance(Locale.US);
        List<String> employeeNames = users.getActiveEmployees().stream()
            .map(User::getUserName).sorted(collator).toList();

        List<EmployeeSeriesEntry> employeeSeries = employeeNames.stream().map(name -> {
            List<Integer> data = days.stream().map(d -> (int) completed.stream()
                .filter(t -> t.getUser() != null && name.equals(t.getUser().getUserName())
                    && t.getCompletedDate().toLocalDate().equals(d)).count()).toList();
            return new EmployeeSeriesEntry(name, data, data.stream().mapToInt(Integer::intValue).sum());
        }).toList();

        final LocalDate start = windowStart;
        int periodTotal = (int) completed.stream().filter(t -> {
            LocalDate d = t.getCompletedDate().toLocalDate();
            return !d.isBefore(start) && !d.isAfter(today);
        }).count();

        LocalDateTime windowStartTime = windowStart.atStartOfDay();
        LocalDateTime windowEndExclusive = today.plusDays(1).atStartOfDay();
        int createdInPeriod = tickets.countCreatedBetween(windowStartTime, windowEndExclusive);

        record DayCount(LocalDate day, int count) {}
        List<DayCount> closedPerDay = days.stream().map(d -> new DayCount(d,
            (int) completed.stream().filter(t -> t.getCompletedDate().toLocalDate().equals(d)).count())).toList();

        DayCount mostProductive = closedPerDay.stream().sorted(Comparator.comparingInt(DayCount::count).reversed()).findFirst().get();
        int quietDays = (int) closedPerDay.stream().filter(x -> x.count() == 0).count();
        EmployeeSeriesEntry busiest = employeeSeries.stream()
            .sorted(Comparator.comparingInt(EmployeeSeriesEntry::total).reversed()).findFirst().orElse(null);

        List<Comment> inPeriod = comments.getBetween(windowStartTime, windowEndExclusive);

        Map<Integer, Integer> perTicket = new LinkedHashMap<>();
        for (Comment c : inPeriod) perTicket.merge(c.getTicket().getId(), 1, Integer::sum);
        Map.Entry<Integer, Integer> mostCommented = perTicket.entrySet().stream()
            .sorted(Map.Entry.<Integer, Integer>comparingByValue().reversed()).findFirst().orElse(null);

        s.hasData = true;
        s.days = days;
        s.employeeSeries = employeeSeries;
        s.periodTotal = periodTotal;
        s.averagePerDay = (double) periodTotal / days.size();
        s.averageCreatedPerDay = (double) createdInPeriod / days.size();
        s.createdInPeriod = createdInPeriod;
        s.closedCreatedRatio = createdInPeriod > 0 ? (Double) ((double) periodTotal / createdInPeriod) : null;
        s.mostProductiveDay = mostProductive.day();
        s.mostProductiveDayCount = mostProductive.count();
        s.quietDays = quietDays;
        s.busiestEmployeeLabel = busiest != null ? busiest.label() : null;
        s.busiestEmployeeTotal = busiest != null ? busiest.total() : 0;
        s.totalComments = inPeriod.size();
        s.averageCommentsPerDay = (double) inPeriod.size() / days.size();
        s.employeeCommentCount = (int) inPeriod.stream().filter(c -> is(c, Employee.class)).count();
        s.customerCommentCount = (int) inPeriod.stream().filter(c -> is(c, Customer.class)).count();
        s.mostCommentedTicketId = mostCommented != null ? mostCommented.getKey() : null;
        s.mostCommentedTicketCount = mostCommented != null ? mostCommented.getValue() : 0;
        s.customerCommentCounts = counts(inPeriod, Customer.class);
        s.employeeCommentCounts = counts(inPeriod, Employee.class);
        return s;
    }

    private static List<NamedCount> counts(List<Comment> inPeriod, Class<? extends User> type) {
        Map<String, Integer> byName = new LinkedHashMap<>();
        for (Comment c : inPeriod) if (is(c, type)) byName.merge(c.getUser().getUserName(), 1, Integer::sum);
        return byName.entrySet().stream()
            .map(e -> new NamedCount(e.getKey(), e.getValue()))
            .sorted(Comparator.comparingInt(NamedCount::count).reversed())
            .collect(Collectors.toList());
    }
}
