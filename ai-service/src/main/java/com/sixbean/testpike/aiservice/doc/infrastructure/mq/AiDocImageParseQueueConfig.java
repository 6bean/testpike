package com.sixbean.testpike.aiservice.doc.infrastructure.mq;

import com.sixbean.testpike.aiservice.gen.infrastructure.mq.AiMqDeadLetter;
import com.sixbean.testpike.common.mq.AiDocImageParseMessage;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Queue topology for the async image-document transcription chain:
 * exchange testpike.events, routing key ai.doc.image-parse (single source =
 * the message record), dead-letter wiring on the same pattern as the
 * extraction queue (AiMqDeadLetter). The consumer-side ack window must stay
 * at least twice ai.doc.image.parse-deadline-seconds and the vhost
 * consumer_timeout must cover the deadline — the three knobs travel
 * together and must never be tuned apart.
 */
@Configuration
public class AiDocImageParseQueueConfig {

    public static final String QUEUE_NAME = "testpike.ai-doc-image-parse";

    @Bean
    public Queue aiDocImageParseQueue() {
        return QueueBuilder.durable(QUEUE_NAME)
                .deadLetterExchange(AiMqDeadLetter.DLX_EXCHANGE)
                .deadLetterRoutingKey(QUEUE_NAME)
                .build();
    }

    @Bean
    public Queue aiDocImageParseDeadLetterQueue() {
        return QueueBuilder.durable(AiMqDeadLetter.dlqName(QUEUE_NAME)).build();
    }

    @Bean
    public Binding aiDocImageParseDeadLetterBinding(Queue aiDocImageParseDeadLetterQueue,
                                                    DirectExchange aiMqDeadLetterExchange) {
        return BindingBuilder.bind(aiDocImageParseDeadLetterQueue).to(aiMqDeadLetterExchange)
                .with(QUEUE_NAME);
    }

    @Bean
    public Binding aiDocImageParseBinding(Queue aiDocImageParseQueue, TopicExchange aiGenExchange) {
        return BindingBuilder.bind(aiDocImageParseQueue).to(aiGenExchange)
                .with(AiDocImageParseMessage.ROUTING_KEY);
    }
}
