package com.sixbean.testpike.admin.help.infrastructure.remote.client;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Keeps the admin -> core help completion hop inside the R56 floor: the shipped
 * read timeout must stay at or above 800s in both definition sources (the client
 * annotation default and the application.yml key), and the two sources must not
 * drift apart. A silent shrink here reintroduces the cold-first-visit 500.
 */
class RestCoreHelpClientTimeoutContractTest {

    private static final long R56_FLOOR_SECONDS = 800;
    private static final String KEY = "core.help-read-timeout-seconds";

    /** Shipped default carried by the @Value annotation on the client constructor. */
    private static String annotationDefault() throws Exception {
        for (Constructor<?> ctor : RestCoreHelpClient.class.getDeclaredConstructors()) {
            for (Annotation[] parameterAnnotations : ctor.getParameterAnnotations()) {
                for (Annotation annotation : parameterAnnotations) {
                    if (annotation instanceof Value value) {
                        Matcher m = Pattern.compile("\\$\\{" + Pattern.quote(KEY) + ":(\\d+)}")
                                .matcher(value.value());
                        if (m.find()) {
                            return m.group(1);
                        }
                    }
                }
            }
        }
        return null;
    }

    @Test
    void clientAnnotationDefaultStaysAtOrAboveTheR56Floor() throws Exception {
        String fromAnnotation = annotationDefault();
        assertNotNull(fromAnnotation, "the help hop timeout must be a config key with a shipped default");
        assertTrue(Long.parseLong(fromAnnotation) >= R56_FLOOR_SECONDS,
                "an inline LLM translation hop below the 800s floor times out on cold first visits");
    }

    @Test
    void applicationYmlCarriesTheSameKeyAndDefault() throws Exception {
        Path yml = Path.of("src/main/resources/application.yml");
        if (!Files.exists(yml)) {
            yml = Path.of("admin/src/main/resources/application.yml");
        }
        String text = Files.readString(yml);
        Matcher m = Pattern
                .compile("help-read-timeout-seconds:\\s*\\$\\{CORE_HELP_READ_TIMEOUT_SECONDS:(\\d+)}")
                .matcher(text);
        assertTrue(m.find(), "application.yml must expose " + KEY
                + " as ${CORE_HELP_READ_TIMEOUT_SECONDS:<default>}");
        long ymlDefault = Long.parseLong(m.group(1));
        assertTrue(ymlDefault >= R56_FLOOR_SECONDS, "the yml shipped default must respect the R56 floor");
        assertEquals(ymlDefault, Long.parseLong(annotationDefault()),
                "descriptor default and yml default drifted - one source must own the value");
    }
}
