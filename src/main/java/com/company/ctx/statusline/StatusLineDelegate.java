package com.company.ctx.statusline;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Executes the original Claude Code status-line command and returns its stdout.
 *
 * <p>Implementations MUST NOT propagate exceptions to the caller — wrap all failures
 * in try/catch and return {@code ""} on any error.</p>
 */
@FunctionalInterface
public interface StatusLineDelegate {

    /**
     * Runs the original status-line command with the provided stdin JSON.
     *
     * @param originalStatusLine the JSON node parsed from the original incoming status-line event
     * @param stdinJson          the (possibly marker-enriched) stdin JSON string to pass to the command
     * @return the captured stdout of the original command, or {@code ""} on any failure
     */
    String execute(JsonNode originalStatusLine, String stdinJson);
}
