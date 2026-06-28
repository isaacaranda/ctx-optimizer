package com.company.ctx.security;

import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class CommandPolicy {
    private static final Set<String> BLOCKED_FIRST_TOKENS = Set.of(
            "rm", "dd", "mkfs", "shutdown", "reboot"
    );

    public CommandDecision evaluate(List<String> command) {
        if (command == null || command.isEmpty()) {
            return CommandDecision.REQUIRES_CONFIRMATION;
        }

        List<String> normalized = command.stream()
                .map(token -> token.toLowerCase(Locale.ROOT))
                .toList();
        String joined = String.join(" ", normalized);

        if (normalized.stream().anyMatch(BLOCKED_FIRST_TOKENS::contains)
                || joined.contains("docker system prune")
                || joined.contains("kubectl delete")
                || joined.contains("drop database")
                || joined.contains("truncate")
                || joined.contains("curl | sh")
                || joined.contains("wget | sh")) {
            return CommandDecision.BLOCKED;
        }

        if (matches(normalized, "git", "status")
                || matches(normalized, "git", "diff")
                || matches(normalized, "git", "log")
                || matches(normalized, "git", "show")
                || matches(normalized, "mvn", "test")
                || matches(normalized, "mvn", "package")
                || matches(normalized, "gradle", "test")
                || matches(normalized, "gradle", "build")
                || matches(normalized, "./gradlew", "test")
                || matches(normalized, "./gradlew", "build")
                || matches(normalized, "docker", "ps")
                || matches(normalized, "docker", "logs")
                || matches(normalized, "docker", "compose", "logs")
                || matches(normalized, "kubectl", "get")
                || matches(normalized, "kubectl", "logs")
                || matches(normalized, "kubectl", "describe")
                || Set.of("ls", "find", "cat", "rg", "grep").contains(normalized.getFirst())) {
            return CommandDecision.ALLOWED;
        }

        if (joined.contains("mvn clean install")
                || joined.contains("docker compose up")
                || joined.contains("docker restart")
                || joined.contains("kubectl apply")) {
            return CommandDecision.REQUIRES_CONFIRMATION;
        }

        return CommandDecision.REQUIRES_CONFIRMATION;
    }

    private boolean matches(List<String> command, String... prefix) {
        if (command.size() < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (!command.get(i).equals(prefix[i])) {
                return false;
            }
        }
        return true;
    }
}
