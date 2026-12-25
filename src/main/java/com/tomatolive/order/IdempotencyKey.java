package com.tomatolive.order;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "idempotency_keys")
public class IdempotencyKey {
    @Id
    @Column(name = "idempotency_key")
    private String key;
    @Column(name = "response_status", nullable = false)
    private int responseStatus;
    @Column(name = "response_body", nullable = false, columnDefinition = "TEXT")
    private String responseBody;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public IdempotencyKey() {}
    public IdempotencyKey(String key, int responseStatus, String responseBody) {
        this.key = key;
        this.responseStatus = responseStatus;
        this.responseBody = responseBody;
    }

    public String getKey() { return key; }
    public int getResponseStatus() { return responseStatus; }
    public String getResponseBody() { return responseBody; }
}
