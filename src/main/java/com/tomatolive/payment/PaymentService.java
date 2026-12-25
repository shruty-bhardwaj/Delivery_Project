package com.tomatolive.payment;

import com.tomatolive.order.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentService {
    private final WebhookEventRepository webhookEventRepository;
    private final OrderRepository orderRepository;

    public PaymentService(WebhookEventRepository webhookEventRepository, OrderRepository orderRepository) {
        this.webhookEventRepository = webhookEventRepository;
        this.orderRepository = orderRepository;
    }

    @Transactional
    public void processPaymentSucceeded(String eventId, String orderId) {
        if (webhookEventRepository.existsById(eventId)) {
            return; // Idempotent
        }
        webhookEventRepository.save(new WebhookEvent(eventId));
        orderRepository.findByIdForUpdate(orderId).ifPresent(order -> {
            order.setPaymentStatus("SUCCEEDED");
            orderRepository.save(order);
        });
    }
}
