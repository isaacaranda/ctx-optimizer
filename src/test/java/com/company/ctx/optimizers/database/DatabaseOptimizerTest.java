package com.company.ctx.optimizers.database;

import com.company.ctx.core.*;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class DatabaseOptimizerTest {
    private final DatabaseOptimizer optimizer = new DatabaseOptimizer();

    @Test
    void supportsDatabaseType() {
        assertThat(optimizer.supports(input("psql -U postgres mydb", "", InputType.DATABASE))).isTrue();
        assertThat(optimizer.supports(input("eslint src/", "", InputType.ESLINT))).isFalse();
    }

    @Test
    void psqlBannerRemovedResultKept() {
        String output = """
                psql (15.3)
                SSL connection (protocol: TLSv1.3, cipher: TLS_AES_256_GCM_SHA384, bits: 256, compression: off)
                Type "help" for help.

                postgres=# select id, name from users limit 2;
                 id | name
                ----+-------
                  1 | Isaac
                  2 | Ana
                (2 rows)

                Time: 1.234 ms
                postgres=#\040
                """;
        var result = optimizer.optimize(input("psql", output, InputType.DATABASE));

        String combined = combined(result);
        assertThat(combined).contains("id | name");
        assertThat(combined).contains("Isaac");
        assertThat(combined).contains("(2 rows)");
        assertThat(combined).contains("Time: 1.234 ms");
        assertThat(combined).doesNotContain("psql (15.3)");
        assertThat(combined).doesNotContain("SSL connection");
        assertThat(combined).doesNotContain("postgres=#");
    }

    @Test
    void mysqlBannerRemovedResultKept() {
        String output = """
                Welcome to the MySQL monitor.  Commands end with ; or \\g.
                Your MySQL connection id is 10
                Server version: 8.0.33

                mysql> select id, name from users limit 2;
                +----+-------+
                | id | name  |
                +----+-------+
                |  1 | Isaac |
                |  2 | Ana   |
                +----+-------+
                2 rows in set (0.01 sec)

                mysql>
                """;
        var result = optimizer.optimize(input("mysql", output, InputType.DATABASE));

        String combined = combined(result);
        assertThat(combined).contains("| id | name  |");
        assertThat(combined).contains("Isaac");
        assertThat(combined).contains("2 rows in set");
        assertThat(combined).doesNotContain("Welcome to the MySQL");
        assertThat(combined).doesNotContain("mysql>");
    }

    @Test
    void resultsTruncatedAt20Rows() {
        StringBuilder sb = new StringBuilder();
        sb.append("postgres=# select id from generate_series(1,25) id;\n");
        sb.append(" id\n----\n");
        for (int i = 1; i <= 25; i++) sb.append("  ").append(i).append("\n");
        sb.append("(25 rows)\n");

        var result = optimizer.optimize(input("psql", sb.toString(), InputType.DATABASE));

        String combined = combined(result);
        assertThat(combined).contains("25 rows");
        assertThat(combined).contains("more rows");
        long dataLines = combined.lines().filter(l -> l.strip().matches("\\d+")).count();
        assertThat(dataLines).isLessThanOrEqualTo(20);
    }

    @Test
    void errorLinesAreKeptAndStatusIsFailed() {
        String output = """
                psql (15.3)
                postgres=# select * from nonexistent;
                ERROR:  relation "nonexistent" does not exist
                LINE 1: select * from nonexistent;
                """;
        var result = optimizer.optimize(input("psql", output, InputType.DATABASE));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("ERROR:");
        assertThat(combined(result)).doesNotContain("psql (15.3)");
    }

    @Test
    void oracleErrorKept() {
        String output = """
                SQL*Plus: Release 21.0.0.0.0
                Copyright (c) 1982, 2021, Oracle.
                Connected to: Oracle Database 19c

                SQL> SELECT * FROM nonexistent;
                ORA-00942: table or view does not exist
                """;
        var result = optimizer.optimize(input("sqlplus", output, InputType.DATABASE));

        assertThat(result.status()).isEqualTo(OptimizationStatus.FAILED);
        assertThat(combined(result)).contains("ORA-00942");
        assertThat(combined(result)).doesNotContain("SQL*Plus: Release");
    }

    @Test
    void largeResultSetWithBannerCompressesSignificantlyWhilePreservingKeyData() {
        // Banner (5 lines) + prompt + headers + 120 data rows + row count + timing = ~130 input lines
        StringBuilder sb = new StringBuilder();
        sb.append("psql (15.3)\n");
        sb.append("SSL connection (protocol: TLSv1.3, cipher: TLS_AES_256_GCM_SHA384, bits: 256, compression: off)\n");
        sb.append("Type \"help\" for help.\n\n");
        sb.append("postgres=# SELECT id, name, email FROM orders ORDER BY id;\n");
        sb.append(" id  | name            | email\n");
        sb.append("-----+-----------------+--------------------\n");
        for (int i = 1; i <= 120; i++) {
            sb.append(String.format("  %3d | customer_%d       | c%d@example.com%n", i, i, i));
        }
        sb.append("(120 rows)\n");
        sb.append("Time: 4.321 ms\n");
        sb.append("postgres=# \n");

        int inputLines = (int) sb.toString().lines().count();
        var result = optimizer.optimize(input("psql", sb.toString(), InputType.DATABASE));
        int outputLines = result.summary().size() + result.details().size();

        // ~130 lines → ~27 lines: at least 4x compression
        assertThat(outputLines).isLessThan(inputLines / 4);

        // Key data preserved: headers, first rows, truncation notice, row count, timing
        String combined = combined(result);
        assertThat(combined).contains("id  | name");
        assertThat(combined).contains("customer_1");
        assertThat(combined).contains("more rows");
        assertThat(combined).contains("120 rows");
        assertThat(combined).contains("Time: 4.321 ms");

        // Noise removed
        assertThat(combined).doesNotContain("psql (15.3)");
        assertThat(combined).doesNotContain("SSL connection");
        assertThat(combined).doesNotContain("postgres=#");
    }

    @Test
    void emptyOutputDoesNotThrow() {
        assertThat(optimizer.optimize(input("psql", "", InputType.DATABASE))).isNotNull();
    }

    private OptimizationInput input(String command, String content, InputType type) {
        return new OptimizationInput(command, List.of(command.split("\\s+")),
                content, "", Path.of("."), type, Map.of());
    }

    private String combined(OptimizationResult r) {
        return String.join("\n", r.summary()) + "\n" + String.join("\n", r.details());
    }
}
