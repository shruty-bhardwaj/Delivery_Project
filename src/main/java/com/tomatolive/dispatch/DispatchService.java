package com.tomatolive.dispatch;

import com.tomatolive.common.ApiException;
import com.tomatolive.order.Order;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.rider.Actor;
import com.tomatolive.rider.ActorRepository;
import com.tomatolive.rider.RiderLocationService;
import com.tomatolive.tracking.TrackingService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class DispatchService {
    private final OrderRepository orderRepository;
    private final ActorRepository actorRepository;
    private final DispatchOfferRepository offerRepository;
    private final RiderLocationService locationService;
    private final TrackingService trackingService;
    private final double radiusKm;
    private final long offerTtlSeconds;

    public DispatchService(
            OrderRepository orderRepository,
            ActorRepository actorRepository,
            DispatchOfferRepository offerRepository,
            RiderLocationService locationService,
            TrackingService trackingService,
            @Value("${app.dispatch.radius-km:5.0}") double radiusKm,
            @Value("${app.dispatch.offer-ttl-seconds:30}") long offerTtlSeconds) {
        this.orderRepository = orderRepository;
        this.actorRepository = actorRepository;
        this.offerRepository = offerRepository;
        this.locationService = locationService;
        this.trackingService = trackingService;
        this.radiusKm = radiusKm;
        this.offerTtlSeconds = offerTtlSeconds;
    }

    @Transactional
    public void dispatchOrder(String orderId) {
        Order order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        if (order == null || !"READY".equals(order.getStatus()) || order.getRiderId() != null) {
            return;
        }

        List<DispatchOffer> existing = offerRepository.findByOrderId(orderId);
        boolean hasActiveOffer = existing.stream()
                .anyMatch(o -> "PENDING".equals(o.getStatus()) && o.getExpiresAt().isAfter(Instant.now()));
        if (hasActiveOffer) return;

        Set<String> alreadyTriedRiders = existing.stream().map(DispatchOffer::getRiderId).collect(Collectors.toSet());
        Actor restaurant = actorRepository.findById(order.getRestaurantId()).orElse(null);
        double lat = restaurant != null && restaurant.getLat() != null ? restaurant.getLat() : order.getDeliveryLat();
        double lng = restaurant != null && restaurant.getLng() != null ? restaurant.getLng() : order.getDeliveryLng();

        List<String> nearbyRiders = locationService.findNearestOnlineRiders(lat, lng, radiusKm);
        for (String riderId : nearbyRiders) {
            if (alreadyTriedRiders.contains(riderId)) continue;
            Actor rider = actorRepository.findById(riderId).orElse(null);
            if (rider != null && rider.getActiveOrders() < rider.getCapacity()) {
                DispatchOffer offer = new DispatchOffer(
                        "off_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12),
                        orderId,
                        riderId,
                        "PENDING",
                        Instant.now().plusSeconds(offerTtlSeconds)
                );
                offerRepository.save(offer);
                return;
            }
        }
        order.setDelayReason("NO_AVAILABLE_RIDERS");
        orderRepository.save(order);
    }

    @Transactional
    public Order acceptOffer(String riderId, String offerId) {
        DispatchOffer offer = offerRepository.findByIdForUpdate(offerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "OFFER_NOT_FOUND", "Offer not found"));

        if (!offer.getRiderId().equals(riderId)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Offer does not belong to this rider");
        }
        if (!"PENDING".equals(offer.getStatus()) || offer.getExpiresAt().isBefore(Instant.now())) {
            throw new ApiException(HttpStatus.CONFLICT, "OFFER_EXPIRED", "Offer is expired or already processed");
        }

        Order order = orderRepository.findByIdForUpdate(offer.getOrderId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order not found"));

        if (order.getRiderId() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_ASSIGNED", "Order already assigned to another rider");
        }

        Actor rider = actorRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RIDER_NOT_FOUND", "Rider not found"));

        if (rider.getActiveOrders() >= rider.getCapacity()) {
            throw new ApiException(HttpStatus.CONFLICT, "CAPACITY_EXCEEDED", "Rider is at maximum capacity");
        }

        order.setRiderId(riderId);
        order.setDelayReason(null);
        rider.setActiveOrders(rider.getActiveOrders() + 1);
        offer.setStatus("ACCEPTED");

        offerRepository.expireOtherPendingOffers(order.getId(), offerId);
        actorRepository.save(rider);
        Order saved = orderRepository.save(order);
        trackingService.publishOrderUpdate(saved);
        return saved;
    }

    public List<DispatchOffer> getPendingOffersForRider(String riderId) {
        return offerRepository.findByRiderIdAndStatusAndExpiresAtAfter(riderId, "PENDING", Instant.now());
    }
}
