package net.davidharris.repair.service;

import java.time.LocalDate;
import java.util.List;

/** Legacy MetricsSummary. Nested types are the legacy EmployeeSeriesEntry and NamedCount. */
public class MetricsSummary {
    public record EmployeeSeriesEntry(String label, List<Integer> data, int total) {}
    public record NamedCount(String label, int count) {}

    public boolean hasData;
    public List<LocalDate> days;
    public List<EmployeeSeriesEntry> employeeSeries;
    public int periodTotal;
    public double averagePerDay;
    public double averageCreatedPerDay;
    public int createdInPeriod;
    public Double closedCreatedRatio;
    public LocalDate mostProductiveDay;
    public int mostProductiveDayCount;
    public int quietDays;
    public String busiestEmployeeLabel;
    public int busiestEmployeeTotal;
    public int totalComments;
    public double averageCommentsPerDay;
    public int employeeCommentCount;
    public int customerCommentCount;
    public Integer mostCommentedTicketId;
    public int mostCommentedTicketCount;
    public List<NamedCount> customerCommentCounts;
    public List<NamedCount> employeeCommentCounts;
}
