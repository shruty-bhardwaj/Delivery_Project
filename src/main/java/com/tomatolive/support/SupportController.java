package com.tomatolive.support;

import com.tomatolive.common.ApiException;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.rider.RiderLocationService;
import com.tomatolive.tracking.TrackingService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.data.geo.Point;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/support")
public class SupportController {
    private final OrderRepository orderRepository;
    private final RiderLocationService locationService;
    private final TrackingService trackingService;

    public SupportController(OrderRepository orderRepository, RiderLocationService locationService, TrackingService trackingService) {
        this.orderRepository = orderRepository;
        this.locationService = locationService;
        this.trackingService = trackingService;
    }

    public record SupportRequest(@NotBlank String order_id, @NotBlank String question) {}

    @PostMapping("/ask")
    public Map<String, Object> askSupport(@Valid @RequestBody SupportRequest req) {
        // Tool call 1: Fetch authoritative order state
        Order order = orderRepository.findById(req.order_id())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));

        // Tool call 2: Fetch live rider location & ETA if assigned
        Optional<Point> riderLoc = order.getRiderId() != null
                ? locationService.getRiderLocation(order.getRiderId())
                : Optional.empty();
        int eta = trackingService.estimateEtaMinutes(
                order,
                riderLoc.map(Point::getY).orElse(null),
                riderLoc.map(Point::getX).orElse(null)
        );

        // Tool call 3: Classify operational delay reason
        String delayCategory = classifyDelay(order);
        String answer = buildGroundedAnswer(order, eta, delayCategory);

        return Map.of(
                "order_id", order.getId(),
                "status", order.getStatus(),
                "eta_minutes", eta,
                "delay_classification", delayCategory,
                "answer", answer
        );
    }

    private String classifyDelay(Order order) {
        if (order.getDelayReason() != null) return order.getDelayReason();
        long ageMinutes = Duration.between(order.getUpdatedAt(), Instant.now()).toMinutes();
        return switch (order.getStatus()) {
            case "PLACED" -> "PENDING".equals(order.getPaymentStatus()) ? "PAYMENT_PENDING" : "RESTAURANT_ACCEPTANCE_DELAY";
            case "ACCEPTED" -> ageMinutes > 20 ? "KITCHEN_PREP_DELAY" : "ON_TIME";
            case "READY" -> order.getRiderId() == null ? "RIDER_ASSIGNMENT_DELAY" : "RIDER_PICKUP_DELAY";
            case "PICKED_UP" -> ageMinutes > 25 ? "TRAFFIC_OR_ROUTE_DELAY" : "ON_TIME";
            default -> "NONE";
        };
    }

    private String buildGroundedAnswer(Order order, int eta, String delayCategory) {
        return switch (order.getStatus()) {
            case "PLACED" -> "Your order is currently PLACED (payment: " + order.getPaymentStatus() + "). Classification: " + delayCategory + ".";
            case "ACCEPTED" -> "Your order has been ACCEPTED by the restaurant and is being prepared. Estimated time: " + eta + " mins.";
            case "READY" -> order.getRiderId() == null
                    ? "Your order is READY for pickup and we are assigning the nearest rider. Classification: " + delayCategory + "."
                    : "Your order is READY and assigned to rider " + order.getRiderId() + ". Estimated time: " + eta + " mins.";
            case "PICKED_UP" -> "Your order has been PICKED_UP by rider " + order.getRiderId() + " and is on the way. Estimated arrival: " + eta + " mins.";
            case "DELIVERED" -> "Your order has already been DELIVERED.";
            case "CANCELLED" -> "Your order was CANCELLED.";
            default -> "Order status: " + order.getStatus();
        };
    }
}
