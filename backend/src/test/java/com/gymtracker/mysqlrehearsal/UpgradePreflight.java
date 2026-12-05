package com.gymtracker.mysqlrehearsal;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

final class UpgradePreflight {
    record Report(Map<String, String> environment, Map<String, Long> counts, int tables, int columns,
                  int indexParts, int foreignKeyParts, int generatedColumns, int accountIndexes) {
        void requireCleanLegacy() {
            if (counts.isEmpty() || counts.values().stream().anyMatch(count -> count != 0)
                    || generatedColumns != 0 || accountIndexes != 0) {
                throw new IllegalStateException("Read-only preflight blocked upgrade; review the counts and schema metadata");
            }
        }

        Map<String, Long> findings() {
            var findings = new LinkedHashMap<>(counts);
            findings.values().removeIf(count -> count == 0);
            return findings;
        }
    }

    private UpgradePreflight() { }

    static Report inspect(DataSource source) {
        var environment = new LinkedHashMap<String, String>();
        var counts = new LinkedHashMap<String, Long>();
        int tables = 0;
        int columns = 0;
        int indexParts = 0;
        int foreignKeyParts = 0;
        int generated = 0;
        int accountIndexes = 0;
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            // This checked-in read-only script contains neither compound SQL nor semicolons inside literals.
            String script = Files.readString(Path.of("migration-review", "preflight_legacy.sql"))
                    .replaceAll("(?m)^\\s*--[^\\r\\n]*", "");
            for (String sql : script.split(";")) {
                if (sql.isBlank() || !statement.execute(sql)) {
                    continue;
                }
                try (var rows = statement.getResultSet()) {
                    String label = rows.getMetaData().getColumnLabel(1).toLowerCase(Locale.ROOT);
                    while (rows.next()) {
                        switch (label) {
                            case "server_version", "schema_name" -> recordEnvironment(rows, environment);
                            case "metric" -> {
                                String metric = rows.getString("metric");
                                counts.put(metric, rows.getLong("affected_rows"));
                                if (rows.getMetaData().getColumnCount() == 3) {
                                    counts.put(metric + ".groups", rows.getLong("duplicate_groups"));
                                }
                            }
                            case "relationship" -> {
                                String relationship = rows.getString("relationship");
                                counts.put(relationship + ".missing", rows.getLong("missing_reference"));
                                counts.put(relationship + ".dangling", rows.getLong("dangling_reference"));
                            }
                            case "table_name" -> {
                                switch (rows.getMetaData().getColumnLabel(2).toLowerCase(Locale.ROOT)) {
                                    case "engine" -> tables++;
                                    case "column_name" -> {
                                        columns++;
                                        if (rows.getString("extra").endsWith(" GENERATED")) {
                                            generated++;
                                        }
                                        String column = rows.getString("column_name");
                                        if ("users".equals(rows.getString("table_name")) && (column.equals("username") || column.equals("email"))) {
                                            environment.put(column + "_charset", rows.getString("character_set_name"));
                                            environment.put(column + "_collation", rows.getString("collation_name"));
                                            environment.put(column + "_padding", rows.getString("pad_attribute"));
                                        }
                                    }
                                    case "index_name" -> {
                                        indexParts++;
                                        if (rows.getString("index_name").matches("uq_users_(username|email)_(identity|key)")) {
                                            accountIndexes++;
                                        }
                                    }
                                    case "constraint_name" -> foreignKeyParts++;
                                    default -> throw new IllegalStateException("Unknown preflight metadata result column: "
                                            + rows.getMetaData().getColumnLabel(2));
                                }
                            }
                            default -> throw new IllegalStateException("Unexpected preflight result column: " + label);
                        }
                    }
                }
            }
        } catch (IOException | SQLException failure) {
            throw new IllegalStateException("Unable to complete the read-only rehearsal preflight", failure);
        }
        return new Report(Map.copyOf(environment), Map.copyOf(counts), tables, columns, indexParts, foreignKeyParts, generated, accountIndexes);
    }

    private static void recordEnvironment(ResultSet rows, Map<String, String> environment) throws SQLException {
        var metadata = rows.getMetaData();
        for (int index = 1; index <= metadata.getColumnCount(); index++) {
            environment.put(metadata.getColumnLabel(index).toLowerCase(Locale.ROOT), rows.getString(index));
        }
    }
}
