package com.tomatolive.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Map;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    public record CreateOrderRequest(
            @NotBlank String restaurant_id,
            @NotNull @DecimalMin("0.01") BigDecimal total,
            @NotNull Double delivery_lat,
            @NotNull Double delivery_lng
    ) {}

    public record UpdateStatusRequest(@NotBlank String status) {}

    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> createOrder(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateOrderRequest req,
            Authentication auth) throws Exception {
        String body = orderService.createOrderIdempotent(
                idempotencyKey, auth.getName(), req.restaurant_id(), req.total(), req.delivery_lat(), req.delivery_lng());
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    @PostMapping("/{id}/status")
    public Map<String, Object> updateStatus(@PathVariable String id, @Valid @RequestBody UpdateStatusRequest req) {
        Order updated = orderService.updateStatus(id, req.status().toUpperCase());
        return orderService.toResponseMap(updated);
    }

    @GetMapping("/{id}")
    public Map<String, Object> getOrder(@PathVariable String id) {
        return orderService.toResponseMap(orderService.getOrder(id));
    }
}
