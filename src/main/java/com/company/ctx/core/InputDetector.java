package com.company.ctx.core;

public final class InputDetector {
    public InputType detect(String command, String content) {
        String safeCommand = command == null ? "" : command;
        String safeContent = content == null ? "" : content;
        if (safeCommand.startsWith("git status")) {
            return InputType.GIT_STATUS;
        }
        if (safeCommand.startsWith("git diff") || safeContent.startsWith("diff --git")) {
            return InputType.GIT_DIFF;
        }
        if (safeCommand.startsWith("mvn") || safeContent.contains("BUILD SUCCESS") || safeContent.contains("BUILD FAILURE")) {
            return InputType.MAVEN;
        }
        if (safeContent.contains("Exception") && safeContent.contains("\tat ")) {
            return InputType.JAVA_STACKTRACE;
        }
        if (safeContent.contains(" ERROR ") || safeContent.contains(" WARN ")) {
            return InputType.LOGS;
        }
        return InputType.GENERIC;
    }
}
