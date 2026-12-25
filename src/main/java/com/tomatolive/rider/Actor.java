package com.tomatolive.rider;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "actors")
public class Actor {
    @Id
    private String id;
    @Column(nullable = false)
    private String role;
    @Column(nullable = false)
    private int capacity = 2;
    @Column(name = "active_orders", nullable = false)
    private int activeOrders = 0;
    private Double lat;
    private Double lng;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public Actor() {}
    public Actor(String id, String role, int capacity, Double lat, Double lng) {
        this.id = id;
        this.role = role;
        this.capacity = capacity;
        this.lat = lat;
        this.lng = lng;
    }

    public String getId() { return id; }
    public String getRole() { return role; }
    public int getCapacity() { return capacity; }
    public int getActiveOrders() { return activeOrders; }
    public void setActiveOrders(int activeOrders) { this.activeOrders = activeOrders; }
    public Double getLat() { return lat; }
    public void setLat(Double lat) { this.lat = lat; }
    public Double getLng() { return lng; }
    public void setLng(Double lng) { this.lng = lng; }
}
