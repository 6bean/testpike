package com.sixbean.testpike.core.support;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Single source for locating the repository root from a test working
 * directory. Surefire runs with the module directory as cwd, so the root is
 * the first ancestor holding both the core and ai-service module folders.
 * Shared by tests that read cross-module source or asset files; consumers
 * delegate here instead of copying the walk-up logic.
 */
public final class RepoRootLocator {

    private RepoRootLocator() {
    }

    public static Path locate() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            if (Files.isDirectory(dir.resolve("core")) && Files.isDirectory(dir.resolve("ai-service"))) {
                return dir;
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("cannot locate repo root from " + Path.of("").toAbsolutePath());
    }

    /**
     * Reads one shipped migration file by name. Contracts about factory seed
     * literals or the absence of backfill statements belong to the script that
     * both the first-install and the upgrade replay channel run, so consumers
     * scan this text instead of reading mutable runtime rows from the database.
     */
    public static String migrationText(String fileName) {
        Path file = locate().resolve("db").resolve("migration").resolve(fileName);
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("migration file is missing: " + file);
        }
        try {
            return Files.readString(file, java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException readFailure) {
            throw new IllegalStateException("migration file is unreadable: " + file, readFailure);
        }
    }
}
