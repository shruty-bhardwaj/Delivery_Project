package com.tomatolive.rider;

import com.tomatolive.tracking.TrackingService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.geo.*;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class RiderLocationService {
    private static final String GEO_KEY = "riders:geo";
    private static final String ONLINE_PREFIX = "rider:online:";

    private final StringRedisTemplate redisTemplate;
    private final TrackingService trackingService;
    private final long offlineSeconds;

    public RiderLocationService(
            StringRedisTemplate redisTemplate,
            TrackingService trackingService,
            @Value("${app.dispatch.rider-offline-seconds:60}") long offlineSeconds) {
        this.redisTemplate = redisTemplate;
        this.trackingService = trackingService;
        this.offlineSeconds = offlineSeconds;
    }

    public void updateLocation(String riderId, double lat, double lng) {
        redisTemplate.opsForGeo().add(GEO_KEY, new Point(lng, lat), riderId);
        redisTemplate.opsForValue().set(ONLINE_PREFIX + riderId, "1", Duration.ofSeconds(offlineSeconds));
        trackingService.publishRiderLocation(riderId, lat, lng);
    }

    public boolean isOnline(String riderId) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(ONLINE_PREFIX + riderId));
    }

    public Optional<Point> getRiderLocation(String riderId) {
        List<Point> points = redisTemplate.opsForGeo().position(GEO_KEY, riderId);
        if (points != null && !points.isEmpty() && points.get(0) != null) {
            return Optional.of(points.get(0));
        }
        return Optional.empty();
    }

    public List<String> findNearestOnlineRiders(double lat, double lng, double radiusKm) {
        Circle area = new Circle(new Point(lng, lat), new Distance(radiusKm, Metrics.KILOMETERS));
        var args = RedisGeoCommands.GeoRadiusCommandArgs.newGeoRadiusArgs().sortAscending().limit(50);
        GeoResults<RedisGeoCommands.GeoLocation<String>> results = redisTemplate.opsForGeo().radius(GEO_KEY, area, args);
        List<String> online = new ArrayList<>();
        if (results != null) {
            for (GeoResult<RedisGeoCommands.GeoLocation<String>> r : results) {
                String riderId = r.getContent().getName();
                if (isOnline(riderId)) {
                    online.add(riderId);
                }
            }
        }
        return online;
    }
}
