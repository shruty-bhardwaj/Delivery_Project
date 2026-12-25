package com.tomatolive.dispatch;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "dispatch_offers")
public class DispatchOffer {
    @Id
    private String id;
    @Column(name = "order_id", nullable = false)
    private String orderId;
    @Column(name = "rider_id", nullable = false)
    private String riderId;
    @Column(nullable = false)
    private String status;
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public DispatchOffer() {}
    public DispatchOffer(String id, String orderId, String riderId, String status, Instant expiresAt) {
        this.id = id;
        this.orderId = orderId;
        this.riderId = riderId;
        this.status = status;
        this.expiresAt = expiresAt;
    }

    public String getId() { return id; }
    public String getOrderId() { return orderId; }
    public String getRiderId() { return riderId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Instant getExpiresAt() { return expiresAt; }
}
