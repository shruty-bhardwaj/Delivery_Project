package com.tomatolive.tracking;

import com.tomatolive.order.Order;
import com.tomatolive.order.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class TrackingService {
    private final Map<String, List<SseEmitter>> emitters = new ConcurrentHashMap<>();
    private final OrderRepository orderRepository;

    public TrackingService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    public SseEmitter subscribe(String orderId, Order initialOrder) {
        SseEmitter emitter = new SseEmitter(0L);
        emitters.computeIfAbsent(orderId, k -> new CopyOnWriteArrayList<>()).add(emitter);
        Runnable cleanup = () -> {
            var list = emitters.get(orderId);
            if (list != null) list.remove(emitter);
        };
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());

        sendEvent(emitter, "order_status", Map.of(
                "order_id", initialOrder.getId(),
                "status", initialOrder.getStatus(),
                "rider_id", initialOrder.getRiderId() != null ? initialOrder.getRiderId() : "",
                "eta_minutes", estimateEtaMinutes(initialOrder, null, null)
        ));
        return emitter;
    }

    public void publishOrderUpdate(Order order) {
        var list = emitters.get(order.getId());
        if (list == null) return;
        Map<String, Object> payload = Map.of(
                "order_id", order.getId(),
                "status", order.getStatus(),
                "rider_id", order.getRiderId() != null ? order.getRiderId() : "",
                "eta_minutes", estimateEtaMinutes(order, null, null)
        );
        list.forEach(e -> sendEvent(e, "order_status", payload));
    }

    public void publishRiderLocation(String riderId, double lat, double lng) {
        List<Order> activeOrders = orderRepository.findByRiderIdAndStatusIn(riderId, List.of("READY", "PICKED_UP"));
        for (Order order : activeOrders) {
            var list = emitters.get(order.getId());
            if (list == null) continue;
            Map<String, Object> payload = Map.of(
                    "order_id", order.getId(),
                    "status", order.getStatus(),
                    "rider_location", Map.of("lat", lat, "lng", lng),
                    "eta_minutes", estimateEtaMinutes(order, lat, lng)
            );
            list.forEach(e -> sendEvent(e, "rider_location", payload));
        }
    }

    public int estimateEtaMinutes(Order order, Double riderLat, Double riderLng) {
        if ("DELIVERED".equals(order.getStatus())) return 0;
        if (riderLat == null || riderLng == null) {
            return switch (order.getStatus()) {
                case "PLACED" -> 35;
                case "ACCEPTED" -> 25;
                case "READY" -> 15;
                case "PICKED_UP" -> 10;
                default -> 0;
            };
        }
        double distKm = haversineKm(riderLat, riderLng, order.getDeliveryLat(), order.getDeliveryLng());
        return Math.max(2, (int) Math.ceil((distKm / 25.0) * 60.0)); // ~25 km/h urban speed
    }

    private double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return r * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private void sendEvent(SseEmitter emitter, String name, Object data) {
        try {
            emitter.send(SseEmitter.event().name(name).data(data));
        } catch (IOException ex) {
            emitter.complete();
        }
    }
}
