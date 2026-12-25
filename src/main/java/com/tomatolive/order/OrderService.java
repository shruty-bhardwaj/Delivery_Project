package com.tomatolive.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.ApiException;
import com.tomatolive.dispatch.DispatchQueueService;
import com.tomatolive.rider.Actor;
import com.tomatolive.rider.ActorRepository;
import com.tomatolive.tracking.TrackingService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

@Service
public class OrderService {
    private final OrderRepository orderRepository;
    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final ActorRepository actorRepository;
    private final OrderStateMachine stateMachine;
    private final DispatchQueueService dispatchQueueService;
    private final TrackingService trackingService;
    private final ObjectMapper objectMapper;

    public OrderService(
            OrderRepository orderRepository,
            IdempotencyKeyRepository idempotencyKeyRepository,
            ActorRepository actorRepository,
            OrderStateMachine stateMachine,
            DispatchQueueService dispatchQueueService,
            TrackingService trackingService,
            ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.idempotencyKeyRepository = idempotencyKeyRepository;
        this.actorRepository = actorRepository;
        this.stateMachine = stateMachine;
        this.dispatchQueueService = dispatchQueueService;
        this.trackingService = trackingService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public String createOrderIdempotent(String idempotencyKey, String customerId, String restaurantId,
                                        BigDecimal total, double lat, double lng) throws Exception {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var existing = idempotencyKeyRepository.findById(idempotencyKey);
            if (existing.isPresent()) {
                return existing.get().getResponseBody();
            }
        }

        Order order = new Order();
        order.setId("ord_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        order.setCustomerId(customerId);
        order.setRestaurantId(restaurantId);
        order.setStatus("PLACED");
        order.setPaymentStatus("PENDING");
        order.setTotal(total);
        order.setDeliveryLat(lat);
        order.setDeliveryLng(lng);
        orderRepository.save(order);

        String json = objectMapper.writeValueAsString(toResponseMap(order));
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            idempotencyKeyRepository.save(new IdempotencyKey(idempotencyKey, 201, json));
        }
        return json;
    }

    @Transactional
    public Order updateStatus(String orderId, String nextStatus) {
        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));

        stateMachine.validateTransition(order, nextStatus);
        order.setStatus(nextStatus);

        if ("DELIVERED".equals(nextStatus) || "CANCELLED".equals(nextStatus)) {
            if (order.getRiderId() != null) {
                Actor rider = actorRepository.findByIdForUpdate(order.getRiderId()).orElse(null);
                if (rider != null && rider.getActiveOrders() > 0) {
                    rider.setActiveOrders(rider.getActiveOrders() - 1);
                    actorRepository.save(rider);
                }
            }
        }

        Order saved = orderRepository.save(order);
        trackingService.publishOrderUpdate(saved);

        if ("READY".equals(nextStatus)) {
            dispatchQueueService.enqueueDispatch(saved.getId());
        }
        return saved;
    }

    public Order getOrder(String orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
    }

    public Map<String, Object> toResponseMap(Order o) {
        return Map.of(
                "id", o.getId(),
                "status", o.getStatus(),
                "total", o.getTotal(),
                "payment_status", o.getPaymentStatus(),
                "customer_id", o.getCustomerId(),
                "restaurant_id", o.getRestaurantId(),
                "rider_id", o.getRiderId() != null ? o.getRiderId() : ""
        );
    }
}
