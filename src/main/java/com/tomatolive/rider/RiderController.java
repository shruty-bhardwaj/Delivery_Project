package com.tomatolive.rider;

import com.tomatolive.dispatch.DispatchOffer;
import com.tomatolive.dispatch.DispatchService;
import com.tomatolive.order.Order;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/riders")
public class RiderController {
    private final RiderLocationService locationService;
    private final DispatchService dispatchService;

    public RiderController(RiderLocationService locationService, DispatchService dispatchService) {
        this.locationService = locationService;
        this.dispatchService = dispatchService;
    }

    public record LocationPing(@NotNull Double lat, @NotNull Double lng) {}

    @PostMapping("/{id}/location")
    @PreAuthorize("hasAnyRole('RIDER', 'ADMIN')")
    public Map<String, Object> updateLocation(@PathVariable String id, @Valid @RequestBody LocationPing ping) {
        locationService.updateLocation(id, ping.lat(), ping.lng());
        return Map.of("rider_id", id, "status", "ONLINE", "lat", ping.lat(), "lng", ping.lng());
    }

    @GetMapping("/{id}/offers")
    @PreAuthorize("hasAnyRole('RIDER', 'ADMIN')")
    public Map<String, Object> getOffers(@PathVariable String id) {
        List<Map<String, String>> offers = dispatchService.getPendingOffersForRider(id).stream()
                .map(o -> Map.of("offer_id", o.getId(), "order_id", o.getOrderId()))
                .toList();
        return Map.of("offers", offers);
    }

    @PostMapping("/{id}/offers/{offerId}/accept")
    @PreAuthorize("hasAnyRole('RIDER', 'ADMIN')")
    public Map<String, Object> acceptOffer(@PathVariable String id, @PathVariable String offerId) {
        Order order = dispatchService.acceptOffer(id, offerId);
        return Map.of(
                "id", order.getId(),
                "status", order.getStatus(),
                "total", order.getTotal(),
                "rider_id", order.getRiderId()
        );
    }
}
