package com.example.wallet.outbox.entity;

import com.example.wallet.outbox.OutboxAggregateType;
import com.example.wallet.outbox.OutboxEventType;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static java.util.Objects.requireNonNull;

@Entity
@Table(name = "outbox_event")
public class OutboxEventEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "aggregate_type", nullable = false)
    private OutboxAggregateType aggregateType;

    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false)
    private OutboxEventType eventType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false)
    private Map<String, Object> payload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "attempts", nullable = false)
    private short attempts;

    protected OutboxEventEntity() {
        // Для Hibernate.
    }


    public OutboxEventEntity(OutboxAggregateType aggregateType, UUID aggregateId, OutboxEventType eventType,
                             Map<String, Object> payload, Instant createdAt) {
        this.aggregateType = requireNonNull(aggregateType);
        this.aggregateId = requireNonNull(aggregateId);
        this.eventType = requireNonNull(eventType);
        this.payload = requireNonNull(payload);
        this.createdAt = requireNonNull(createdAt);
    }
}
