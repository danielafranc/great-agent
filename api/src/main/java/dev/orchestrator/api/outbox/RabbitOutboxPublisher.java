package dev.orchestrator.api.outbox;

import dev.orchestrator.core.messaging.JobMessages;
import dev.orchestrator.core.messaging.OutboxMessage;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * Publishes to RabbitMQ and waits for a publisher confirm. Without the confirm, a send that the broker
 * silently dropped (for example during a restart) would look successful and the message would be lost.
 */
@Component
class RabbitOutboxPublisher implements OutboxPublisher {

    static final String AGGREGATE_ID_HEADER = "x-aggregate-id";

    private final RabbitTemplate rabbit;
    private final OutboxRelayProperties properties;

    RabbitOutboxPublisher(RabbitTemplate rabbit, OutboxRelayProperties properties) {
        this.rabbit = rabbit;
        this.properties = properties;
    }

    @Override
    public void publish(OutboxMessage outboxMessage) {
        MessageProperties props = new MessageProperties();
        props.setMessageId(outboxMessage.messageId().toString());
        props.setType(outboxMessage.type());
        props.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        props.setContentEncoding(StandardCharsets.UTF_8.name());
        // Persistent + durable queue: the message survives a broker restart.
        props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        props.setTimestamp(Date.from(outboxMessage.createdAt()));
        props.setHeader(AGGREGATE_ID_HEADER, outboxMessage.aggregateId().toString());
        Message message = new Message(outboxMessage.payload().getBytes(StandardCharsets.UTF_8), props);

        String routingKey = JobMessages.routingKeyFor(outboxMessage.type());
        long timeoutMillis = properties.confirmTimeout().toMillis();
        // invoke() runs both calls on the same channel, which is required to wait for its confirms.
        rabbit.invoke(channel -> {
            channel.send(JobMessages.EXCHANGE, routingKey, message);
            channel.waitForConfirmsOrDie(timeoutMillis);
            return null;
        });
    }
}
