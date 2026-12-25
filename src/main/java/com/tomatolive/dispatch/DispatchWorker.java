package com.tomatolive.dispatch;

import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Component
public class DispatchWorker {
    private final StringRedisTemplate redisTemplate;
    private final DispatchService dispatchService;
    private final DispatchOfferRepository offerRepository;
    private final DispatchQueueService queueService;
    private String lastId = "0-0";

    public DispatchWorker(
            StringRedisTemplate redisTemplate,
            DispatchService dispatchService,
            DispatchOfferRepository offerRepository,
            DispatchQueueService queueService) {
        this.redisTemplate = redisTemplate;
        this.dispatchService = dispatchService;
        this.offerRepository = offerRepository;
        this.queueService = queueService;
    }

    @Scheduled(fixedDelay = 250)
    public void pollDispatchQueue() {
        try {
            List<MapRecord<String, Object, Object>> records = redisTemplate.opsForStream().read(
                    StreamReadOptions.empty().count(20).block(Duration.ofMillis(100)),
                    StreamOffset.create(DispatchQueueService.DISPATCH_STREAM, ReadOffset.from(lastId))
            );
            if (records == null) return;
            for (var record : records) {
                Object orderId = record.getValue().get("order_id");
                if (orderId != null) {
                    dispatchService.dispatchOrder(orderId.toString());
                }
                lastId = record.getId().getValue();
            }
        } catch (Exception ignored) {
            // Stream may not exist until first READY order is enqueued
        }
    }

    @Scheduled(fixedDelay = 5000)
    public void expireStaleOffers() {
        List<DispatchOffer> expired = offerRepository.findByStatusAndExpiresAtBefore("PENDING", Instant.now());
        for (DispatchOffer offer : expired) {
            offer.setStatus("EXPIRED");
            offerRepository.save(offer);
            queueService.enqueueDispatch(offer.getOrderId());
        }
    }
}
