package com.company.ctx.core;

public final class InputDetector {

    public InputType detect(String command, String content) {
        String cmd = command == null ? "" : command.strip();
        String body = content == null ? "" : content;

        // --- Command-based detection (primary signal) ---
        if (!cmd.isBlank()) {
            String first = firstMeaningfulToken(cmd);

            if (cmd.startsWith("git log"))    return InputType.GIT_LOG;
            if (cmd.startsWith("git status")) return InputType.GIT_STATUS;
            if (cmd.startsWith("git diff"))   return InputType.GIT_DIFF;
            if (cmd.startsWith("git "))       return InputType.GIT_OPERATION;
            if (cmd.startsWith("mvn"))        return InputType.MAVEN;

            if (cmd.startsWith("gradle") || cmd.startsWith("./gradlew")
                    || cmd.startsWith("gradlew") || cmd.startsWith(".\\gradlew"))
                return InputType.GRADLE;

            if (first.equals("tsc"))  return InputType.TSC;
            if (first.equals("jest")) return InputType.JEST;

            if (cmd.startsWith("docker ps") || cmd.startsWith("docker images")
                    || cmd.startsWith("docker image")) return InputType.DOCKER;

            if (cmd.startsWith("docker compose") || cmd.startsWith("docker-compose")
                    || cmd.startsWith("docker logs"))
                return InputType.DOCKER_COMPOSE;

            if (cmd.startsWith("npm list") || cmd.startsWith("npm ls")
                    || cmd.startsWith("pnpm list"))
                return InputType.NPM_LIST;

            if (cmd.equals("ls") || cmd.startsWith("ls ")) return InputType.LS;

            if (cmd.startsWith("grep") || cmd.startsWith("rg ") || cmd.equals("rg"))
                return InputType.GREP;

            if (cmd.startsWith("kubectl"))    return InputType.KUBECTL;
            if (cmd.equals("find") || cmd.startsWith("find ")) return InputType.FIND;
            if (cmd.equals("cat")  || cmd.startsWith("cat "))  return InputType.CAT;

            if (cmd.startsWith("curl") || cmd.startsWith("wget"))
                return InputType.CURL;

            if (cmd.startsWith("gh ") || cmd.equals("gh"))
                return InputType.GH_CLI;

            if (first.equals("eslint"))
                return InputType.ESLINT;

            if (cmd.startsWith("psql") || cmd.startsWith("mysql ") || cmd.equals("mysql")
                    || cmd.startsWith("sqlplus"))
                return InputType.DATABASE;
        }

        // --- Content-based fallback (unchanged) ---
        if (body.startsWith("diff --git")) return InputType.GIT_DIFF;
        if (body.contains("BUILD SUCCESS") || body.contains("BUILD FAILURE")) return InputType.MAVEN;
        if (body.contains("Exception") && body.contains("\tat ")) return InputType.JAVA_STACKTRACE;
        if (body.contains(" ERROR ") || body.contains(" WARN ")) return InputType.LOGS;
        return InputType.GENERIC;
    }

    /** "npx tsc" → "tsc", "npx jest" → "jest", everything else → first token. */
    private String firstMeaningfulToken(String command) {
        String[] tokens = command.split("\\s+");
        if (tokens.length > 1 && tokens[0].equals("npx")) return tokens[1];
        if (tokens.length > 1 && tokens[0].equals("pnpm") && !tokens[1].equals("list")) return tokens[1];
        return tokens[0];
    }
}
