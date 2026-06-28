package com.company.ctx.security;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CommandPolicyTest {

    @Test
    void allowsGitStatus() {
        CommandPolicy policy = new CommandPolicy();

        assertThat(policy.evaluate(List.of("git", "status"))).isEqualTo(CommandDecision.ALLOWED);
    }

    @Test
    void blocksRmCommand() {
        CommandPolicy policy = new CommandPolicy();

        assertThat(policy.evaluate(List.of("rm", "-rf", "target"))).isEqualTo(CommandDecision.BLOCKED);
    }

    @Test
    void rejectsUnknownCommandByDefault() {
        CommandPolicy policy = new CommandPolicy();

        assertThat(policy.evaluate(List.of("python", "script.py"))).isEqualTo(CommandDecision.REQUIRES_CONFIRMATION);
    }
}
