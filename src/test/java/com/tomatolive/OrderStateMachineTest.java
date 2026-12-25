package com.tomatolive;

import com.tomatolive.common.ApiException;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderStateMachine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OrderStateMachineTest {
    private final OrderStateMachine sm = new OrderStateMachine();

    @Test
    void rejectsAcceptWithoutPayment() {
        Order o = new Order();
        o.setStatus("PLACED");
        o.setPaymentStatus("PENDING");
        ApiException ex = assertThrows(ApiException.class, () -> sm.validateTransition(o, "ACCEPTED"));
        assertEquals("PAYMENT_REQUIRED", ex.getCode());
    }

    @Test
    void allowsValidProgressionAndRejectsIllegalJump() {
        Order o = new Order();
        o.setStatus("PLACED");
        o.setPaymentStatus("SUCCEEDED");
        assertDoesNotThrow(() -> sm.validateTransition(o, "ACCEPTED"));

        o.setStatus("PLACED");
        ApiException ex = assertThrows(ApiException.class, () -> sm.validateTransition(o, "DELIVERED"));
        assertEquals("INVALID_TRANSITION", ex.getCode());
    }
}
