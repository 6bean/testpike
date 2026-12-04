package com.sixbean.testpike.aiservice.doc.infrastructure.mq;

import com.sixbean.testpike.aiservice.gen.infrastructure.mq.AiMqDeadLetter;
import com.sixbean.testpike.common.mq.AiDocImageParseMessage;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AnonymousQueue;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Topology contract of the image-parse queue: durable queue carrying the
 * same dead-letter posture as the extraction queue, and the exchange
 * binding pinned to the single-source routing key on the message record
 * (a spelling drift here would silently strand every image dispatch).
 */
class AiDocImageParseQueueConfigTest {

    private final AiDocImageParseQueueConfig config = new AiDocImageParseQueueConfig();

    @Test
    void mainQueueIsDurableWithDeadLetterWiring() {
        Queue queue = config.aiDocImageParseQueue();
        assertEquals(AiDocImageParseQueueConfig.QUEUE_NAME, queue.getName());
        assertEquals(Boolean.FALSE, queue.isExclusive());
        assertEquals(AiMqDeadLetter.DLX_EXCHANGE,
                queue.getArguments().get("x-dead-letter-exchange"));
        assertEquals(AiDocImageParseQueueConfig.QUEUE_NAME,
                queue.getArguments().get("x-dead-letter-routing-key"));
    }

    @Test
    void deadLetterQueueFollowsTheSharedDlqNaming() {
        Queue dlq = config.aiDocImageParseDeadLetterQueue();
        assertEquals(AiMqDeadLetter.dlqName(AiDocImageParseQueueConfig.QUEUE_NAME), dlq.getName());
        Binding binding = config.aiDocImageParseDeadLetterBinding(dlq,
                new DirectExchange(AiMqDeadLetter.DLX_EXCHANGE, true, false));
        // a queue-to-exchange binding records the bound QUEUE as destination
        // and the exchange on the exchange field — destination != DLX name
        assertEquals(AiMqDeadLetter.DLX_EXCHANGE, binding.getExchange());
        assertEquals(AiMqDeadLetter.dlqName(AiDocImageParseQueueConfig.QUEUE_NAME),
                binding.getDestination());
        assertEquals(AiDocImageParseQueueConfig.QUEUE_NAME, binding.getRoutingKey());
    }

    @Test
    void exchangeBindingPinsTheSingleSourceRoutingKey() {
        Queue queue = new AnonymousQueue();
        Binding binding = config.aiDocImageParseBinding(queue,
                new TopicExchange(AiDocImageParseQueueConfig.QUEUE_NAME + "-ignored", true, false));
        assertEquals(queue.getName(), binding.getDestination());
        assertEquals(AiDocImageParseMessage.ROUTING_KEY, binding.getRoutingKey());
        assertEquals("ai.doc.image-parse", binding.getRoutingKey(),
                "routing key literal is part of the queue contract with core's producer");
    }
}
