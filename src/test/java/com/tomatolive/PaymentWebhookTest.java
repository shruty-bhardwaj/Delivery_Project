package com.tomatolive;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.ApiException;
import com.tomatolive.payment.PaymentService;
import com.tomatolive.payment.PaymentWebhookController;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class PaymentWebhookTest {
    private static final String SECRET = "whsec_aiopen_r2_test";

    @Test
    void rejectsForgedSignatureAndAcceptsValidSignature() throws Exception {
        PaymentService svc = Mockito.mock(PaymentService.class);
        PaymentWebhookController ctrl = new PaymentWebhookController(SECRET, new ObjectMapper(), svc);

        byte[] rawBody = "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"ord_1\",\"amount\":250}}".getBytes(StandardCharsets.UTF_8);

        assertThrows(ApiException.class, () -> ctrl.handleWebhook("t=1700000000,v1=deadbeef", rawBody));

        String ts = "1700000000";
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String sig = HexFormat.of().formatHex(mac.doFinal((ts + "." + new String(rawBody, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8)));

        var resp = ctrl.handleWebhook("t=" + ts + ",v1=" + sig, rawBody);
        assertEquals(true, resp.get("received"));
        Mockito.verify(svc, Mockito.times(1)).processPaymentSucceeded("evt_1", "ord_1");
    }
}
