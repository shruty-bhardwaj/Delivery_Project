package com.tomatolive.order;

import com.tomatolive.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

@Component
public class OrderStateMachine {
    private static final Map<String, Set<String>> ALLOWED = Map.of(
            "PLACED", Set.of("ACCEPTED", "CANCELLED"),
            "ACCEPTED", Set.of("READY", "CANCELLED"),
            "READY", Set.of("PICKED_UP", "CANCELLED"),
            "PICKED_UP", Set.of("DELIVERED"),
            "DELIVERED", Set.of(),
            "CANCELLED", Set.of()
    );

    public void validateTransition(Order order, String nextStatus) {
        String current = order.getStatus();
        if (!ALLOWED.getOrDefault(current, Set.of()).contains(nextStatus)) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_TRANSITION",
                    "Cannot transition order from " + current + " to " + nextStatus);
        }
        if ("ACCEPTED".equals(nextStatus) && !"SUCCEEDED".equals(order.getPaymentStatus())) {
            throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "PAYMENT_REQUIRED",
                    "Order cannot be accepted before payment succeeds");
        }
    }
}
