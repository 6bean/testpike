package com.sixbean.testpike.core.sched.domain.component;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract for the scheduling thread pool.
 *
 * <p>The honest-refusal regression round walks its sample set inline on a
 * {@code @Scheduled} thread and may hold it for the whole round budget (30
 * minutes shipped default). Spring's out-of-the-box scheduler owns a single
 * thread, so that sweep starves every other scheduled job - the platform wave
 * advance scan and the monitor scans included - for as long as a round walks.
 * The shipped configuration therefore declares a multi-thread scheduler, and the
 * size stays overridable from the install file (configuration key + shipped
 * default) so an operator can tune it per deployment.
 */
class SchedulingThreadPoolContractTest {

    private static final String ENV_KEY = "TP_TASK_SCHEDULING_POOL_SIZE";

    @Test
    void shippedConfigDeclaresMultiThreadSchedulingPool() throws IOException {
        Path root = com.sixbean.testpike.core.support.RepoRootLocator.locate();
        Path config = root.resolve("core/src/main/resources/application.yml");
        String raw;
        try (InputStream in = Files.newInputStream(config)) {
            raw = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Map<String, Object> yaml = new Yaml().load(raw);

        Object size = walk(yaml, "spring", "task", "scheduling", "pool", "size");
        assertNotNull(size, "application.yml must declare spring.task.scheduling.pool.size; "
                + "the single-threaded default lets one long scheduled sweep starve every other job");

        String declared = String.valueOf(size).trim();
        Matcher envRef = Pattern.compile("^\\$\\{" + ENV_KEY + ":(\\d+)\\}$").matcher(declared);
        assertTrue(envRef.matches(), "pool size must be the configuration key " + ENV_KEY
                + " with a shipped numeric default, declared as ${" + ENV_KEY + ":<default>}, got: " + declared);
        int shippedDefault = Integer.parseInt(envRef.group(1));
        assertTrue(shippedDefault >= 2, "shipped pool size must keep at least one spare thread for the "
                + "long scheduled sweeps, got: " + shippedDefault);

        Path template = root.resolve(".env.example");
        String templateText = Files.readString(template, StandardCharsets.UTF_8);
        assertTrue(templateText.contains(ENV_KEY + "="),
                ".env.example must expose " + ENV_KEY + " so an install can override the pool size");
    }

    private static Object walk(Object node, String... path) {
        Object current = node;
        for (String key : path) {
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = map.get(key);
            if (current == null) {
                return null;
            }
        }
        return current;
    }
}
