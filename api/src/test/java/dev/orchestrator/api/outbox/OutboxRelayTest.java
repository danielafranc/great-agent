package dev.orchestrator.api.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.jayway.jsonpath.JsonPath;
import dev.orchestrator.api.TestcontainersConfiguration;
import dev.orchestrator.core.messaging.JobMessages;
import dev.orchestrator.core.messaging.OutboxMessage;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Drives the relay by hand against real PostgreSQL and RabbitMQ. The scheduler is off so nothing
 * publishes behind the test's back.
 */
@SpringBootTest(properties = "orchestrator.outbox.relay.enabled=false")
@Import(TestcontainersConfiguration.class)
class OutboxRelayTest {

    private static final Instant NOW = Instant.parse("2026-12-01T09:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Autowired OutboxRelay relay;
    @Autowired JdbcOutbox outbox;
    @Autowired OutboxPublisher rabbitPublisher;
    @Autowired PlatformTransactionManager txManager;
    @Autowired RabbitTemplate rabbit;
    @Autowired AmqpAdmin admin;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM outbox");
        admin.purgeQueue(JobMessages.QUEUED_QUEUE, false);
    }

    private OutboxMessage appendJobQueued() {
        UUID jobId = UUID.randomUUID();
        OutboxMessage message = new OutboxMessage(UUID.randomUUID(), jobId, JobMessages.JOB_QUEUED,
                "{\"jobId\":\"" + jobId + "\"}", NOW);
        outbox.append(message);
        return message;
    }

    private OutboxRelay relayWith(OutboxPublisher publisher, int batchSize) {
        return new OutboxRelay(outbox, publisher, new TransactionTemplate(txManager), CLOCK, batchSize);
    }

    @Test
    void pendingMessageReachesTheQueueWithItsMetadata() {
        OutboxMessage sent = appendJobQueued();

        assertEquals(1, relay.drain());

        Message received = rabbit.receive(JobMessages.QUEUED_QUEUE, 5_000);
        assertNotNull(received, "message should be in the queue");
        // jsonb normalises whitespace, so compare the content rather than the exact bytes.
        String body = new String(received.getBody(), StandardCharsets.UTF_8);
        assertEquals(sent.aggregateId().toString(), JsonPath.read(body, "$.jobId"));
        assertEquals(sent.messageId().toString(), received.getMessageProperties().getMessageId());
        assertEquals(JobMessages.JOB_QUEUED, received.getMessageProperties().getType());
        assertEquals("application/json", received.getMessageProperties().getContentType());
        assertEquals(sent.aggregateId().toString(),
                received.getMessageProperties().getHeader(RabbitOutboxPublisher.AGGREGATE_ID_HEADER));
        assertEquals(0, outbox.countPending());
    }

    @Test
    void publishedMessageIsNotPublishedAgain() {
        appendJobQueued();

        assertEquals(1, relay.drain());
        assertEquals(0, relay.drain());

        assertNotNull(rabbit.receive(JobMessages.QUEUED_QUEUE, 5_000));
        assertNull(rabbit.receive(JobMessages.QUEUED_QUEUE, 500), "only one copy in the queue");
    }

    @Test
    void brokerFailureKeepsTheMessagePendingAndRecordsTheError() {
        OutboxMessage first = appendJobQueued();
        appendJobQueued();
        OutboxRelay failing = relayWith(message -> {
            throw new IllegalStateException("broker unavailable");
        }, 10);

        assertEquals(0, failing.publishPendingBatch());

        assertEquals(2, outbox.countPending(), "nothing is marked published");
        var row = jdbc.queryForMap("SELECT attempts, last_error FROM outbox WHERE message_id = ?",
                first.messageId());
        assertEquals(1, row.get("attempts"));
        assertTrue(row.get("last_error").toString().contains("broker unavailable"));
        assertEquals(0, jdbc.queryForObject(
                "SELECT attempts FROM outbox WHERE message_id <> ?", Integer.class, first.messageId()),
                "the batch stops at the first failure to keep order");

        // The broker comes back: the next run publishes both and clears the error.
        assertEquals(2, relay.drain());
        assertNull(jdbc.queryForObject("SELECT last_error FROM outbox WHERE message_id = ?",
                String.class, first.messageId()));
    }

    @Test
    void messagesArePublishedInInsertionOrder() {
        List<UUID> expected = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            expected.add(appendJobQueued().messageId());
        }
        List<UUID> published = Collections.synchronizedList(new ArrayList<>());

        relayWith(m -> published.add(m.messageId()), 2).drain();

        assertEquals(expected, published);
    }

    @Test
    void backlogLargerThanOneBatchIsFullyDrained() {
        for (int i = 0; i < 7; i++) {
            appendJobQueued();
        }

        assertEquals(7, relayWith(rabbitPublisher, 3).drain());
        assertEquals(0, outbox.countPending());
    }

    /**
     * Two relay instances (for example two api replicas) poll at the same moment. SKIP LOCKED gives
     * each one different rows, so no message is published twice in the normal, crash-free case.
     */
    @Test
    void concurrentRelaysNeverPublishTheSameRowTwice() throws Exception {
        int total = 20;
        for (int i = 0; i < total; i++) {
            appendJobQueued();
        }
        List<UUID> published = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch bothLocked = new CountDownLatch(2);
        OutboxPublisher slowRecording = message -> {
            bothLocked.countDown();
            try {
                // Both relays must hold their locks at the same time. Without SKIP LOCKED the second
                // relay would block on the first one's rows and this wait would time out.
                if (!bothLocked.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("second relay never got its own rows");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            published.add(message.messageId());
        };

        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Integer> a = pool.submit(() -> relayWith(slowRecording, 5).drain());
            Future<Integer> b = pool.submit(() -> relayWith(slowRecording, 5).drain());
            assertEquals(total, a.get() + b.get());
        }

        assertEquals(total, published.size());
        assertEquals(total, published.stream().distinct().count(), "no message published twice");
        assertEquals(0, outbox.countPending());
    }
}
