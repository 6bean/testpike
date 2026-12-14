package com.sixbean.testpike.aiservice.ocr.domain.service.impl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bundled worker lives beside the module, not only under the process working
 * directory: a service started from a jar (systemd, container, launcher script)
 * has an unrelated working directory, so discovery must be able to start from
 * the jar's own location and still find {@code ai-service/native/ocr/}.
 */
class OcrWorkerPathResolutionTest {

    @Test
    void moduleScopedWorkerResolvesFromAJarDirectory(@TempDir Path installRoot) throws IOException {
        Path jarDir = Files.createDirectories(installRoot.resolve("ai-service").resolve("target"));
        Path worker = installRoot.resolve("ai-service").resolve("native").resolve("ocr")
                .resolve("ocr_worker.py");
        Files.createDirectories(worker.getParent());
        Files.writeString(worker, "# worker\n");

        Path found = OcrEngineServiceImpl.walkUpForWorker(jarDir);

        assertEquals(worker.toAbsolutePath(), found.toAbsolutePath(),
                "the walk from the jar directory must reach the module-scoped worker");
    }

    @Test
    void bareWorkerResolvesFromTheInstallRoot(@TempDir Path installRoot) throws IOException {
        Path worker = installRoot.resolve("native").resolve("ocr").resolve("ocr_worker.py");
        Files.createDirectories(worker.getParent());
        Files.writeString(worker, "# worker\n");
        Path nested = Files.createDirectories(installRoot.resolve("logs").resolve("run"));

        assertTrue(OcrEngineServiceImpl.walkUpForWorker(nested) != null,
                "the walk must climb out of a nested working directory");
    }

    @Test
    void missingWorkerAnswersNullInsteadOfAGuess(@TempDir Path empty) {
        assertNull(OcrEngineServiceImpl.walkUpForWorker(empty),
                "no worker on disk must answer null, never a guessed path");
    }
}
