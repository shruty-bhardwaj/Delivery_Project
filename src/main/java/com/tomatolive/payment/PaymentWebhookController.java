package com.tomatolive.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;

@RestController
@RequestMapping("/api/payments")
public class PaymentWebhookController {
    private final String webhookSecret;
    private final ObjectMapper objectMapper;
    private final PaymentService paymentService;

    public PaymentWebhookController(
            @Value("${app.webhook.secret}") String webhookSecret,
            ObjectMapper objectMapper,
            PaymentService paymentService) {
        this.webhookSecret = webhookSecret;
        this.objectMapper = objectMapper;
        this.paymentService = paymentService;
    }

    @PostMapping("/webhook")
    public Map<String, Object> handleWebhook(
            @RequestHeader(value = "X-Signature", required = false) String signatureHeader,
            @RequestBody byte[] rawBody) throws Exception {

        if (!verifySignature(signatureHeader, rawBody, webhookSecret)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "Webhook signature verification failed");
        }

        JsonNode payload = objectMapper.readTree(rawBody);
        String eventId = payload.path("id").asText();
        String type = payload.path("type").asText();
        String orderId = payload.path("data").path("order_id").asText();

        if ("payment.succeeded".equals(type)) {
            paymentService.processPaymentSucceeded(eventId, orderId);
        }
        return Map.of("received", true, "event_id", eventId);
    }

    private boolean verifySignature(String header, byte[] rawBody, String secret) throws Exception {
        if (header == null || !header.contains("t=") || !header.contains("v1=")) return false;
        String timestamp = null, sig = null;
        for (String part : header.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length == 2) {
                if ("t".equals(kv[0])) timestamp = kv[1];
                if ("v1".equals(kv[0])) sig = kv[1];
            }
        }
        if (timestamp == null || sig == null) return false;

        String signedPayload = timestamp + "." + new String(rawBody, StandardCharsets.UTF_8);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String expectedHex = HexFormat.of().formatHex(mac.doFinal(signedPayload.getBytes(StandardCharsets.UTF_8)));

        return MessageDigest.isEqual(
                expectedHex.getBytes(StandardCharsets.UTF_8),
                sig.getBytes(StandardCharsets.UTF_8)
        );
    }
}
