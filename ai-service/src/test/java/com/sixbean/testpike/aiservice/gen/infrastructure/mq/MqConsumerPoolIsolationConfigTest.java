package com.sixbean.testpike.aiservice.gen.infrastructure.mq;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Contract for the consumer pool split (chat-run starvation guard).
 *
 * <p>All eighteen business listeners used to share Boot's single default
 * simple container (concurrency 4). A long streaming chat run or an
 * embedding/rescan flood could occupy every consumer thread, so unrelated
 * work queued behind it. The fix routes the latency-critical chat-run
 * listener onto a dedicated interactive pool and the long-running
 * embedding/rescan listeners onto a bounded bulk pool; everything else stays
 * on the untouched default container.
 *
 * <p>Guarded invariants:
 * <ul>
 *   <li>routing: every {@code @RabbitListener} in the module is classified
 *       exactly once (new listeners fail until routed, no silent default);</li>
 *   <li>pool sizes come from config keys with shipped defaults, never from
 *       literals baked into the factories;</li>
 *   <li>both new pools keep Boot's failure-handling wiring (retry,
 *       recovery callback, requeue policy) because they are built through
 *       the Boot container-factory configurer, not by re-declaring it.</li>
 * </ul>
 */
class MqConsumerPoolIsolationConfigTest {

    private static final String INTERACTIVE = "interactiveMqContainerFactory";
    private static final String BULK = "bulkMqContainerFactory";
    private static final Path MAIN_SOURCES = Path.of("src/main/java");

    /** class simple name -> expected containerFactory annotation value ("" = default pool). */
    private static Map<String, String> expectedRouting() {
        Map<String, String> routing = new LinkedHashMap<>();
        routing.put("ChatRunConsumer", INTERACTIVE);
        routing.put("AiDocExtractConsumer", BULK);
        routing.put("DocumentImageParseConsumer", BULK);
        routing.put("KbIngestConsumer", BULK);
        routing.put("CaseIngestConsumer", BULK);
        for (String shared : List.of(
                "BatchInsightConsumer", "CaseCleanupConsumer", "CaseSampleConsumer",
                "ClassifyConsumer", "ExploreConsumer", "AiGenConsumer", "JudgeConsumer",
                "LinkageProposalConsumer", "MockGenConsumer", "RepairConsumer",
                "SpecExtractConsumer")) {
            routing.putIfAbsent(shared, "");
        }
        return routing;
    }

    @Test
    void everyRabbitListenerIsClassifiedIntoExactlyOnePool() throws IOException {
        assertThat(MAIN_SOURCES).as("module source root (run from the ai-service module)").isDirectory();
        Map<String, String> expected = expectedRouting();
        Map<String, String> actual = new HashMap<>();
        Pattern annotationDeclaration = Pattern.compile("(?m)^\\s*@RabbitListener\\s*\\(");
        Pattern annotation = Pattern.compile("@RabbitListener\\s*\\(([^)]*)\\)", Pattern.DOTALL);
        Pattern factory = Pattern.compile("containerFactory\\s*=\\s*([^,)]+)");
        try (Stream<Path> files = Files.walk(MAIN_SOURCES)) {
            List<Path> consumers = files
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> {
                        try {
                            return annotationDeclaration.matcher(Files.readString(p)).find();
                        } catch (IOException e) {
                            throw new IllegalStateException("unreadable listener source: " + p, e);
                        }
                    })
                    .toList();
            for (Path file : consumers) {
                String source = Files.readString(file);
                Matcher annotationMatcher = annotation.matcher(source);
                assertThat(annotationMatcher.find())
                        .as("annotation body found in " + file)
                        .isTrue();
                Matcher factoryMatcher = factory.matcher(annotationMatcher.group(1));
                String value = "";
                if (factoryMatcher.find()) {
                    value = toFactoryBeanName(factoryMatcher.group(1).trim());
                }
                String simpleName = file.getFileName().toString().replace(".java", "");
                actual.put(simpleName, value);
            }
        }
        assertThat(actual.keySet())
                .as("listener classes on disk vs routing registry (register new listeners explicitly)")
                .containsExactlyInAnyOrderElementsOf(expected.keySet());
        for (Map.Entry<String, String> entry : expected.entrySet()) {
            assertThat(actual.get(entry.getKey()))
                    .as("pool routing of " + entry.getKey())
                    .isEqualTo(entry.getValue());
        }
    }

    /** Resolves either a constant reference (Class.NAME) or a string literal to the bean name. */
    private static String toFactoryBeanName(String expression) {
        if (expression.endsWith(".INTERACTIVE_FACTORY")) {
            return INTERACTIVE;
        }
        if (expression.endsWith(".BULK_FACTORY")) {
            return BULK;
        }
        return expression.replace("\"", "");
    }

    @Test
    void poolConcurrencyComesFromConfigKeysWithShippedDefaults() {
        runnerWithDefaults().run(context -> {
            SimpleRabbitListenerContainerFactory interactive =
                    context.getBean(INTERACTIVE, SimpleRabbitListenerContainerFactory.class);
            SimpleRabbitListenerContainerFactory bulk =
                    context.getBean(BULK, SimpleRabbitListenerContainerFactory.class);
            assertThat(readIntField(interactive, "concurrentConsumers"))
                    .as("interactive pool shipped default")
                    .isEqualTo(2);
            assertThat(readIntField(bulk, "concurrentConsumers"))
                    .as("bulk pool shipped default")
                    .isEqualTo(2);
        });
    }

    @Test
    void poolConcurrencyHonorsHotConfigKeys() {
        new ApplicationContextRunner()
                .withConfiguration(org.springframework.boot.autoconfigure.AutoConfigurations
                        .of(RabbitAutoConfiguration.class))
                .withUserConfiguration(AiMqConsumerPoolConfig.class, AiMqFailureStormCollapseConfig.class,
                        AiDeadLetterFailureRecovererConfig.class)
                .withPropertyValues(
                        "spring.rabbitmq.listener.simple.concurrency=4",
                        "spring.rabbitmq.listener.simple.prefetch=1",
                        "spring.rabbitmq.listener.simple.default-requeue-rejected=false",
                        "spring.rabbitmq.listener.simple.retry.enabled=true",
                        "ai.mq.pool.interactive.concurrency=5",
                        "ai.mq.pool.bulk.concurrency=7")
                .run(context -> {
                    SimpleRabbitListenerContainerFactory interactive =
                            context.getBean(INTERACTIVE, SimpleRabbitListenerContainerFactory.class);
                    SimpleRabbitListenerContainerFactory bulk =
                            context.getBean(BULK, SimpleRabbitListenerContainerFactory.class);
                    assertThat(readIntField(interactive, "concurrentConsumers")).isEqualTo(5);
                    assertThat(readIntField(bulk, "concurrentConsumers")).isEqualTo(7);
                });
    }

    @Test
    void dedicatedPoolsKeepBootFailureHandlingWiring() {
        runnerWithDefaults().run(context -> {
            // The capture recoverer and the storm-collapse customizer are context beans;
            // the configurer folds retry+recoverer into the advice chain and the
            // customizer is applied the same way Boot applies it to the default factory.
            assertThat(context.getBeanNamesForType(
                    com.sixbean.testpike.common.mq.DeadLetterFailureCaptureRecoverer.class)).isNotEmpty();
            assertThat(context.getBeanNamesForType(
                    org.springframework.amqp.rabbit.config.ContainerCustomizer.class)).isNotEmpty();
            for (String bean : List.of(INTERACTIVE, BULK)) {
                SimpleRabbitListenerContainerFactory factory =
                        context.getBean(bean, SimpleRabbitListenerContainerFactory.class);
                assertThat(readBooleanField(factory, "defaultRequeueRejected"))
                        .as(bean + " inherits default-requeue-rejected=false")
                        .isFalse();
                Object[] adviceChain = (Object[]) readField(factory, "adviceChain");
                assertThat(adviceChain)
                        .as(bean + " inherits the Boot retry/recoverer advice chain")
                        .isNotNull()
                        .isNotEmpty();
                assertThat(readField(factory, "containerCustomizer"))
                        .as(bean + " inherits the storm-collapse container customizer")
                        .isNotNull();
            }
        });
    }

    private static ApplicationContextRunner runnerWithDefaults() {
        return new ApplicationContextRunner()
                .withConfiguration(org.springframework.boot.autoconfigure.AutoConfigurations
                        .of(RabbitAutoConfiguration.class))
                .withUserConfiguration(AiMqConsumerPoolConfig.class, AiMqFailureStormCollapseConfig.class,
                        AiDeadLetterFailureRecovererConfig.class)
                .withPropertyValues(
                        "spring.rabbitmq.listener.simple.concurrency=4",
                        "spring.rabbitmq.listener.simple.prefetch=1",
                        "spring.rabbitmq.listener.simple.default-requeue-rejected=false",
                        "spring.rabbitmq.listener.simple.retry.enabled=true");
    }

    private static Object readField(Object target, String name) {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException e) {
                // keep walking the hierarchy
            } catch (IllegalAccessException e) {
                throw new IllegalStateException("cannot read " + name, e);
            }
        }
        throw new IllegalStateException("field not found: " + name + " on " + target.getClass());
    }

    private static int readIntField(Object target, String name) {
        return (Integer) readField(target, name);
    }

    private static boolean readBooleanField(Object target, String name) {
        return (Boolean) readField(target, name);
    }
}
