package com.company.ctx;

import com.company.ctx.cli.CtxCommand;
import picocli.CommandLine;

public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        int exitCode = new CommandLine(CtxCommand.createDefault(System.in)).execute(args);
        System.exit(exitCode);
    }
}
