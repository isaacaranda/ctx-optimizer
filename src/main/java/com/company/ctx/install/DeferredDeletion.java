package com.company.ctx.install;

import java.io.IOException;
import java.nio.file.Path;

@FunctionalInterface
interface DeferredDeletion {
    void schedule(Path path) throws IOException;
}
