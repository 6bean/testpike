package com.sixbean.testpike.aiservice.gen.infrastructure.mq;

import org.springframework.amqp.rabbit.config.ContainerCustomizer;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.amqp.SimpleRabbitListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Consumer pool split for ai-service MQ listeners (chat-run starvation guard).
 *
 * <p>All eighteen business listeners shared Boot's one default simple
 * container (concurrency 4). A long streaming chat run or an embedding /
 * image-rescan flood could occupy every consumer thread, so unrelated work
 * queued behind it (observed: chat tasks waiting ~90s while a bulk sweep
 * ran). This config adds two dedicated pools so the workload families stop
 * competing for the same consumer threads:
 * <ul>
 *   <li>{@link #INTERACTIVE_FACTORY} — latency-critical, user-facing chat
 *       runs; small bounded pool, never starved by bulk work;</li>
 *   <li>{@link #BULK_FACTORY} — long-running embedding / document / image
 *       rescan ingestion; bounded so floods cannot eat the default pool.</li>
 * </ul>
 * Everything else stays on the untouched Boot default container — the split
 * moves only the proven starvation pairs, keeping scheduling behaviour of
 * the remaining listeners bit-for-bit identical.
 *
 * <p>Pool sizes are config keys, never literals: override
 * {@code ai.mq.pool.interactive.concurrency} /
 * {@code ai.mq.pool.bulk.concurrency} (env descriptors
 * {@code AI_MQ_POOL_*_CONCURRENCY} in application.yml) and restart —
 * the same reload contract as {@code spring.rabbitmq.listener.simple.*}.
 *
 * <p>Wiring stays single-sourced (R40): both factories are built through
 * Boot's {@link SimpleRabbitListenerContainerFactoryConfigurer}, so retry and
 * the failure-capture recoverer keep applying exactly as they do to the
 * default container; the storm-collapse {@code ContainerCustomizer} bean is
 * applied the same way Boot applies it (via {@code ifUnique}), because the
 * configurer itself does not carry it. Re-declaring that wiring here would
 * fork it and let failure handling drift per pool.
 */
@Configuration
public class AiMqConsumerPoolConfig {

    /** Bean name of the latency-critical (chat run) listener pool. */
    public static final String INTERACTIVE_FACTORY = "interactiveMqContainerFactory";

    /** Bean name of the long-running embedding/document ingestion pool. */
    public static final String BULK_FACTORY = "bulkMqContainerFactory";

    @Bean(name = INTERACTIVE_FACTORY)
    public SimpleRabbitListenerContainerFactory interactiveMqContainerFactory(
            SimpleRabbitListenerContainerFactoryConfigurer configurer,
            ConnectionFactory connectionFactory,
            ObjectProvider<ContainerCustomizer<SimpleMessageListenerContainer>> containerCustomizer,
            @Value("${ai.mq.pool.interactive.concurrency:2}") int concurrency) {
        return buildPool(configurer, connectionFactory, containerCustomizer, concurrency);
    }

    @Bean(name = BULK_FACTORY)
    public SimpleRabbitListenerContainerFactory bulkMqContainerFactory(
            SimpleRabbitListenerContainerFactoryConfigurer configurer,
            ConnectionFactory connectionFactory,
            ObjectProvider<ContainerCustomizer<SimpleMessageListenerContainer>> containerCustomizer,
            @Value("${ai.mq.pool.bulk.concurrency:2}") int concurrency) {
        return buildPool(configurer, connectionFactory, containerCustomizer, concurrency);
    }

    private static SimpleRabbitListenerContainerFactory buildPool(
            SimpleRabbitListenerContainerFactoryConfigurer configurer,
            ConnectionFactory connectionFactory,
            ObjectProvider<ContainerCustomizer<SimpleMessageListenerContainer>> containerCustomizer,
            int concurrency) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        configurer.configure(factory, connectionFactory);
        containerCustomizer.ifUnique(factory::setContainerCustomizer);
        factory.setConcurrentConsumers(concurrency);
        return factory;
    }
}
