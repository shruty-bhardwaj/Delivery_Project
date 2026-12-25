package com.tomatolive.dispatch;

import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class DispatchQueueService {
    public static final String DISPATCH_STREAM = "dispatch:orders";
    private final StringRedisTemplate redisTemplate;

    public DispatchQueueService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public RecordId enqueueDispatch(String orderId) {
        return redisTemplate.opsForStream().add(DISPATCH_STREAM, Map.of("order_id", orderId));
    }
}
