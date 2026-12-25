package com.tomatolive.eval;

import com.tomatolive.common.ApiException;
import com.tomatolive.config.JwtService;
import com.tomatolive.rider.Actor;
import com.tomatolive.rider.ActorRepository;
import com.tomatolive.rider.RiderLocationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/eval")
public class EvalController {
    private final boolean evalEnabled;
    private final ActorRepository actorRepository;
    private final JwtService jwtService;
    private final RiderLocationService locationService;

    public EvalController(
            @Value("${app.eval.enabled:false}") boolean evalEnabled,
            ActorRepository actorRepository,
            JwtService jwtService,
            RiderLocationService locationService) {
        this.evalEnabled = evalEnabled;
        this.actorRepository = actorRepository;
        this.jwtService = jwtService;
        this.locationService = locationService;
    }

    public record Near(double lat, double lng) {}
    public record EvalActorsRequest(int riders, int restaurants, int customers, Near near, Integer rider_capacity) {}

    @PostMapping("/actors")
    public Map<String, Object> createActors(@RequestBody EvalActorsRequest req) {
        if (!evalEnabled) {
            throw new ApiException(HttpStatus.NOT_FOUND, "EVAL_DISABLED", "Eval endpoint is disabled");
        }
        int capacity = req.rider_capacity() != null ? req.rider_capacity() : 2;
        double baseLat = req.near() != null ? req.near().lat() : 28.6139;
        double baseLng = req.near() != null ? req.near().lng() : 77.2090;

        List<Map<String, Object>> riders = new ArrayList<>();
        for (int i = 0; i < req.riders(); i++) {
            String id = "rid_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
            double lat = baseLat + (i * 0.001);
            double lng = baseLng + (i * 0.001);
            actorRepository.save(new Actor(id, "RIDER", capacity, lat, lng));
            locationService.updateLocation(id, lat, lng);
            riders.add(Map.of("id", id, "token", jwtService.generateToken(id, "RIDER"), "capacity", capacity));
        }

        List<Map<String, Object>> restaurants = new ArrayList<>();
        for (int i = 0; i < req.restaurants(); i++) {
            String id = "res_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
            actorRepository.save(new Actor(id, "RESTAURANT", 0, baseLat, baseLng));
            restaurants.add(Map.of("id", id, "token", jwtService.generateToken(id, "RESTAURANT")));
        }

        List<Map<String, Object>> customers = new ArrayList<>();
        for (int i = 0; i < req.customers(); i++) {
            String id = "cus_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
            actorRepository.save(new Actor(id, "CUSTOMER", 0, baseLat + 0.01, baseLng + 0.01));
            customers.add(Map.of("id", id, "token", jwtService.generateToken(id, "CUSTOMER")));
        }

        return Map.of("riders", riders, "restaurants", restaurants, "customers", customers);
    }
}
