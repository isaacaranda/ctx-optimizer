package com.company.ctx.optimizers.database;

import com.company.ctx.core.*;
import com.company.ctx.optimizers.Optimizer;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

public final class DatabaseOptimizer implements Optimizer {

    private static final int MAX_ROWS = 20;

    // Prompt patterns: "postgres=# ", "mysql> ", "SQL> ", "mydb=> "
    private static final Pattern PROMPT = Pattern.compile(
            "^([\\w\\-]+=?[#>]|SQL>)\\s*");

    // Row count lines
    private static final Pattern ROW_COUNT = Pattern.compile(
            "^\\((\\d+) rows?\\)$|^(\\d+) rows? in set.*|^(\\d+) rows? selected\\.?$",
            Pattern.CASE_INSENSITIVE);

    // Timing lines
    private static final Pattern TIMING = Pattern.compile(
            "^(Time:|Elapsed:).*", Pattern.CASE_INSENSITIVE);

    // Error lines for all three dialects
    private static final Pattern ERROR_LINE = Pattern.compile(
            "^(ERROR|FATAL|PANIC):\\s+.*|^ORA-\\d+:.*", Pattern.CASE_INSENSITIVE);

    // Table separator lines (psql: "----+----", mysql: "+----+----+")
    private static final Pattern SEPARATOR = Pattern.compile("^[\\-+|]+[\\-+| ]*$");

    // Welcome banner prefixes to suppress
    private static final Set<String> BANNER_STARTS = Set.of(
            "psql (", "SSL connection", "Type \"help\"", "Type 'help'",
            "Welcome to the MySQL", "Your MySQL connection", "Server version:",
            "Connection id:", "Current database:", "mysql  Ver",
            "SQL*Plus:", "Connected to:", "Oracle Database", "Copyright (c)"
    );

    @Override
    public boolean supports(OptimizationInput input) {
        return input.inputType() == InputType.DATABASE;
    }

    @Override
    public OptimizationResult optimize(OptimizationInput input) {
        String output = input.combinedOutput();
        if (output.isBlank()) {
            return makeResult(input, output, List.of("[no database output]"), List.of(), false);
        }

        List<String> kept     = new ArrayList<>();
        List<String> errors   = new ArrayList<>();
        boolean hasError      = false;
        boolean inResultSet   = false;
        boolean pastSeparator = false;
        int dataRows          = 0;
        int skippedRows       = 0;

        for (String line : output.lines().toList()) {
            // Strip prompt prefix then re-strip
            String stripped = PROMPT.matcher(line.strip()).replaceFirst("").strip();
            if (stripped.isBlank()) continue;

            // Banner lines
            if (BANNER_STARTS.stream().anyMatch(stripped::startsWith)) continue;

            // Error lines — always kept, collected separately
            if (ERROR_LINE.matcher(stripped).matches()) {
                errors.add(stripped);
                hasError = true;
                continue;
            }

            // Row count line — closes the result set
            if (ROW_COUNT.matcher(stripped).find()) {
                if (skippedRows > 0) kept.add("[... " + skippedRows + " more rows]");
                kept.add(stripped);
                inResultSet = false; pastSeparator = false; dataRows = 0; skippedRows = 0;
                continue;
            }

            // Timing line
            if (TIMING.matcher(stripped).matches()) { kept.add(stripped); continue; }

            // Separator line (---- or +----+)
            if (SEPARATOR.matcher(stripped).matches()) {
                kept.add(stripped);
                pastSeparator = true;
                inResultSet   = true;
                continue;
            }

            // Data rows (after first separator)
            if (inResultSet && pastSeparator) {
                if (dataRows < MAX_ROWS) { kept.add(stripped); dataRows++; }
                else                     { skippedRows++; }
                continue;
            }

            // Everything else: column headers, echoed SQL queries
            kept.add(stripped);
        }

        // Append errors after result set content
        kept.addAll(errors);

        if (kept.isEmpty()) kept.add("[no output]");

        List<String> summary = List.of(
                hasError ? "Database ERROR" : "Query OK"
        );
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", kept);
        return makeResult(input, output, summary, kept, hasError);
    }

    private OptimizationResult makeResult(OptimizationInput input, String output,
                                          List<String> summary, List<String> details, boolean failed) {
        String rendered = String.join("\n", summary) + "\n" + String.join("\n", details);
        return new OptimizationResult(name(),
                failed ? OptimizationStatus.FAILED : OptimizationStatus.SUCCESS,
                summary, details, output,
                output.isBlank() ? 0 : (int) output.lines().count(),
                summary.size() + details.size(),
                output.getBytes(StandardCharsets.UTF_8).length,
                rendered.getBytes(StandardCharsets.UTF_8).length,
                List.of(), List.of(), false);
    }

    @Override
    public String name() { return "DatabaseOptimizer"; }
}
