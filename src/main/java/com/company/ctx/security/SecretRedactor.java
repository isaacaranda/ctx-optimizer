package com.company.ctx.security;

import java.util.List;
import java.util.regex.Pattern;

public final class SecretRedactor {
    private record Rule(Pattern pattern, String replacement) {
    }

    private static final List<Rule> RULES = List.of(
            new Rule(Pattern.compile("(?i)(password\\s*[:=]\\s*)\\S+"), "$1[REDACTED]"),
            new Rule(Pattern.compile("(?i)(token\\s*[:=]\\s*)\\S+"), "$1[REDACTED]"),
            new Rule(Pattern.compile("(?i)(api[-_]?key\\s*[:=]\\s*)\\S+"), "$1[REDACTED]"),
            new Rule(Pattern.compile("(?i)(authorization\\s*:\\s*bearer\\s+)\\S+"), "$1[REDACTED]"),
            new Rule(Pattern.compile("(?i)(cookie\\s*:\\s*)[^\\r\\n]+"), "$1[REDACTED]"),
            new Rule(Pattern.compile("(jdbc:[a-z0-9]+://)[^\\s/:@]+:[^\\s/@]+@", Pattern.CASE_INSENSITIVE), "$1[REDACTED]@"),
            new Rule(Pattern.compile("gh[pousr]_[A-Za-z0-9_]+"), "[REDACTED]"),
            new Rule(Pattern.compile("AKIA[0-9A-Z]{16}"), "[REDACTED]"),
            new Rule(Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----"), "[REDACTED_PRIVATE_KEY]")
    );

    public String redact(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String redacted = input;
        for (Rule rule : RULES) {
            redacted = rule.pattern().matcher(redacted).replaceAll(rule.replacement());
        }
        return redacted;
    }
}
