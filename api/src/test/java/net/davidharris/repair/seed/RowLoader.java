package net.davidharris.repair.seed;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Test only ("rows" profile): loads the rows exported from the .NET app's database, ids included, so both
 * apps answer from the same data (equivalence/compare_data.py). It exists because the SQL Server JDBC driver
 * needs TCP and LocalDB offers only named pipes, so this app cannot open that database itself.
 */
@Component
@Profile("rows")
public class RowLoader implements ApplicationRunner {
    private static final String[] TABLES = {"Users", "Tickets", "Comments", "AuditLogs"}; // parents first

    private final JdbcTemplate jdbc;
    private final Path file;

    public RowLoader(JdbcTemplate jdbc, @Value("${rows.file}") String file) {
        this.jdbc = jdbc;
        this.file = Path.of(file);
    }

    @Override
    public void run(ApplicationArguments args) {
        JsonNode root = JsonMapper.builder().build().readTree(file.toFile());
        for (String table : TABLES) {
            if (jdbc.queryForObject("select count(*) from " + table, Integer.class) != 0) {
                throw new IllegalStateException(table + " is not empty");
            }
            for (JsonNode row : root.get(table)) {
                List<String> columns = new ArrayList<>(row.propertyNames());
                Object[] values = columns.stream().map(c -> {
                    JsonNode v = row.get(c);
                    return v.isNull() ? null : v.isNumber() ? (Object) v.intValue() : v.stringValue();
                }).toArray();
                jdbc.update("insert into " + table + " (" + String.join(",", columns) + ") values ("
                    + String.join(",", columns.stream().map(c -> "?").toList()) + ")", values);
            }
        }
    }
}
