package dev.orchestrator.api.outbox;

import dev.orchestrator.api.outbox.JdbcOutbox.PendingMessage;
import java.time.Clock;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Moves pending outbox rows to the broker (ADR-0004).
 *
 * <p>One call is one transaction: lock a batch, publish each message, mark it published, commit.
 * If the process dies after publishing but before the commit, the rows are still pending and get
 * published again. That duplicate is expected under at-least-once delivery; consumers drop it using
 * the message id.
 *
 * <p>The batch stops at the first failure so messages keep their order, and the failure is recorded
 * on the row for diagnosis. The next poll retries from that row.
 */
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final JdbcOutbox outbox;
    private final OutboxPublisher publisher;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final int batchSize;

    public OutboxRelay(JdbcOutbox outbox, OutboxPublisher publisher, TransactionTemplate transactions,
                       Clock clock, int batchSize) {
        this.outbox = outbox;
        this.publisher = publisher;
        this.transactions = transactions;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    /** Publishes one batch and returns how many messages were published. */
    public int publishPendingBatch() {
        Integer published = transactions.execute(status -> {
            List<PendingMessage> batch = outbox.lockPending(batchSize);
            int count = 0;
            for (PendingMessage pending : batch) {
                try {
                    publisher.publish(pending.message());
                } catch (RuntimeException e) {
                    outbox.recordFailure(pending.id(), e.toString());
                    log.warn("outbox publish failed, will retry: outboxId={} messageId={} type={} error={}",
                            pending.id(), pending.message().messageId(), pending.message().type(), e.toString());
                    break;
                }
                outbox.markPublished(pending.id(), clock.instant());
                count++;
            }
            return count;
        });
        return published == null ? 0 : published;
    }

    /** Keeps publishing while batches come back full, so a backlog drains without waiting for polls. */
    public int drain() {
        int total = 0;
        int published;
        do {
            published = publishPendingBatch();
            total += published;
        } while (published == batchSize);
        return total;
    }
}
