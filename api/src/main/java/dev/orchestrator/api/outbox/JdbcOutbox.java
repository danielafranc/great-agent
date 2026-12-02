package dev.orchestrator.api.outbox;

import dev.orchestrator.core.messaging.OutboxMessage;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * All SQL for the outbox table. Every method joins the caller's transaction, which is the whole point:
 * {@link #append} must commit or roll back together with the state change it announces.
 */
@Component
public class JdbcOutbox {

    /** Max characters of an error message kept in last_error; enough to diagnose, not a log dump. */
    private static final int MAX_ERROR_LENGTH = 1000;

    private final JdbcTemplate jdbc;

    public JdbcOutbox(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void append(OutboxMessage message) {
        jdbc.update("""
                INSERT INTO outbox (message_id, aggregate_id, type, payload, created_at)
                VALUES (?, ?, ?, CAST(? AS JSONB), ?)
                """,
                message.messageId(), message.aggregateId(), message.type(), message.payload(),
                Timestamp.from(message.createdAt()));
    }

    /**
     * Locks and returns up to {@code limit} pending rows, oldest first.
     *
     * <p>{@code FOR UPDATE SKIP LOCKED} lets several relay instances run at once: each one locks a
     * different batch and skips rows another instance is already publishing. The locks are held until
     * the caller's transaction ends, so it must be called inside one.
     */
    public List<PendingMessage> lockPending(int limit) {
        return jdbc.query("""
                SELECT id, message_id, aggregate_id, type, payload::text AS payload, created_at
                FROM outbox
                WHERE published_at IS NULL
                ORDER BY id
                LIMIT ?
                FOR UPDATE SKIP LOCKED
                """,
                (rs, rowNum) -> new PendingMessage(rs.getLong("id"), new OutboxMessage(
                        rs.getObject("message_id", UUID.class),
                        rs.getObject("aggregate_id", UUID.class),
                        rs.getString("type"),
                        rs.getString("payload"),
                        rs.getTimestamp("created_at").toInstant())),
                limit);
    }

    public void markPublished(long id, Instant publishedAt) {
        jdbc.update("UPDATE outbox SET published_at = ?, last_error = NULL WHERE id = ?",
                Timestamp.from(publishedAt), id);
    }

    public void recordFailure(long id, String error) {
        String truncated = error == null ? "unknown error"
                : error.length() > MAX_ERROR_LENGTH ? error.substring(0, MAX_ERROR_LENGTH) : error;
        jdbc.update("UPDATE outbox SET attempts = attempts + 1, last_error = ? WHERE id = ?", truncated, id);
    }

    /** Number of messages not yet published; the future queue-lag metric (F19) reads this. */
    public long countPending() {
        Long count = jdbc.queryForObject("SELECT count(*) FROM outbox WHERE published_at IS NULL", Long.class);
        return count == null ? 0 : count;
    }

    /** An outbox row as the relay sees it: the database id plus the message to publish. */
    public record PendingMessage(long id, OutboxMessage message) {
    }
}
