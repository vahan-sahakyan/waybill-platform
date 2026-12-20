package io.waybill.transit;

import io.waybill.transit.Trips.Alert;
import io.waybill.transit.Trips.OnTheWay;
import io.waybill.transit.Trips.Trip;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/v1/transit")
class TransitController {

    private final Trips trips;

    TransitController(Trips trips) {
        this.trips = trips;
    }

    record StartRequest(@NotBlank String truckId, @NotBlank String route) {}

    record MapView(List<Route> routes, List<OnTheWay> trucks) {}

    record TripView(Trip trip, List<Alert> alerts) {}

    @PostMapping("/trips")
    ResponseEntity<Trip> start(@Valid @RequestBody StartRequest request) {
        try {
            var trip =
                    trips.start(request.truckId(), request.route())
                            .orElseThrow(() ->
                                    new ResponseStatusException(
                                            HttpStatus.CONFLICT, "The truck is on another trip"));
            return ResponseEntity.created(URI.create("/v1/transit/trips/" + trip.id())).body(trip);
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "No such route", e);
        }
    }

    @PostMapping("/trips/{id}/end")
    TripView end(@PathVariable UUID id) {
        return view(trips.end(id).orElseThrow(TransitController::missing));
    }

    @GetMapping("/trips/{id}")
    TripView get(@PathVariable UUID id) {
        return view(trips.find(id).orElseThrow(TransitController::missing));
    }

    /** What needs attention, oldest first. */
    @GetMapping("/alerts")
    List<Alert> openAlerts() {
        return trips.openAlerts();
    }

    /** All routes, and the trucks that are on a trip. */
    @GetMapping("/map")
    MapView map() {
        return new MapView(trips.routes(), trips.onTheWay());
    }

    private TripView view(Trip trip) {
        return new TripView(trip, trips.alerts(trip.id()));
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No such trip");
    }
}
