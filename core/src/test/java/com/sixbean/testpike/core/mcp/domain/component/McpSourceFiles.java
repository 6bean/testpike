package com.sixbean.testpike.core.mcp.domain.component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Locates repository sources from a contract test.
 *
 * <p>Surefire runs with the module directory as the working directory while current
 * directories of editors and harnesses point at the repository root, so both roots are
 * accepted here once instead of every contract test repeating the same fallback.
 */
final class McpSourceFiles {

    private McpSourceFiles() {
    }

    static boolean exists(Path repositoryRelative) {
        return Files.exists(resolve(repositoryRelative));
    }

    static String read(Path repositoryRelative) throws IOException {
        return Files.readString(resolve(repositoryRelative));
    }

    private static Path resolve(Path repositoryRelative) {
        return Files.exists(repositoryRelative)
                ? repositoryRelative
                : Path.of("..").resolve(repositoryRelative);
    }
}
