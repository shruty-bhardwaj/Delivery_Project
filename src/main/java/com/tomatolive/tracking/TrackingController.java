package com.tomatolive.tracking;

import com.tomatolive.common.ApiException;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/orders")
public class TrackingController {
    private final OrderRepository orderRepository;
    private final TrackingService trackingService;

    public TrackingController(OrderRepository orderRepository, TrackingService trackingService) {
        this.orderRepository = orderRepository;
        this.trackingService = trackingService;
    }

    @GetMapping(value = "/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter trackOrder(@PathVariable String id) {
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));
        return trackingService.subscribe(id, order);
    }
}
