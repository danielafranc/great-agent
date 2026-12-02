package dev.orchestrator.api.outbox;

import dev.orchestrator.core.messaging.JobMessages;
import java.time.Clock;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(OutboxRelayProperties.class)
class OutboxConfiguration {

    @Bean
    OutboxRelay outboxRelay(JdbcOutbox outbox, OutboxPublisher publisher, PlatformTransactionManager txManager,
                            Clock clock, OutboxRelayProperties properties) {
        return new OutboxRelay(outbox, publisher, new TransactionTemplate(txManager), clock,
                properties.batchSize());
    }

    /**
     * Broker topology for job messages. RabbitAdmin declares it on first connection, and declaring is
     * idempotent, so the worker can declare the same objects later without conflict as long as the
     * arguments match. Dead-lettering arrives with F12.
     */
    @Bean
    Declarables jobTopology() {
        DirectExchange exchange = new DirectExchange(JobMessages.EXCHANGE, true, false);
        Queue queued = QueueBuilder.durable(JobMessages.QUEUED_QUEUE).build();
        Binding binding = BindingBuilder.bind(queued).to(exchange).with(JobMessages.JOB_QUEUED_ROUTING_KEY);
        return new Declarables(exchange, queued, binding);
    }
}
