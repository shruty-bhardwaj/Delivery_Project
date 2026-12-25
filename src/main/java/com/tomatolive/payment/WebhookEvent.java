package com.tomatolive.payment;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "webhook_events")
public class WebhookEvent {
    @Id
    @Column(name = "event_id")
    private String eventId;
    @Column(name = "processed_at", nullable = false)
    private Instant processedAt = Instant.now();

    public WebhookEvent() {}
    public WebhookEvent(String eventId) { this.eventId = eventId; }
}
