package io.waybill.transit;

import io.waybill.contracts.TruckPosition;
import io.waybill.transit.Route.Point;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Trucks that are on the way with goods nobody has paid duty for, and what is wrong with them. */
@Service
class Trips {

    private final JdbcClient jdbc;

    Trips(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    record Trip(UUID id, String truckId, String route, Instant startedAt, Instant endedAt) {}

    record Alert(
            UUID id,
            UUID tripId,
            String truckId,
            String kind,
            Instant openedAt,
            Instant closedAt) {}

    /** A trip that is not over, where its truck was last, and the kinds of its open alerts. */
    record OnTheWay(
            UUID id,
            String truckId,
            String route,
            Instant lastAt,
            Double latitude,
            Double longitude,
            List<String> alerts) {}

    private record Watched(
            UUID id, String truckId, boolean strayed, Set<String> open, Route route) {}

    /** Empty when the truck is on another trip. */
    @Transactional
    public Optional<Trip> start(String truckId, String route) {
        return jdbc.sql(
                        """
                        INSERT INTO trip (truck_id, route_id) VALUES (?, ?)
                        ON CONFLICT (truck_id) WHERE ended_at IS NULL DO NOTHING
                        RETURNING id, truck_id, route_id AS route, started_at, ended_at
                        """)
                .params(truckId, route)
                .query(Trip.class)
                .optional();
    }

    /** Ending twice is fine. Whatever was wrong with the trip is over with it. */
    @Transactional
    public Optional<Trip> end(UUID id) {
        jdbc.sql("UPDATE trip SET ended_at = coalesce(ended_at, now()) WHERE id = ?")
                .param(id)
                .update();
        jdbc.sql("UPDATE alert SET closed_at = now() WHERE trip_id = ? AND closed_at IS NULL")
                .param(id)
                .update();
        return find(id);
    }

    @Transactional(readOnly = true)
    public Optional<Trip> find(UUID id) {
        return jdbc.sql(
                        """
                        SELECT id, truck_id, route_id AS route, started_at, ended_at
                        FROM trip WHERE id = ?
                        """)
                .param(id)
                .query(Trip.class)
                .optional();
    }

    @Transactional(readOnly = true)
    public List<Alert> alerts(UUID trip) {
        return jdbc.sql(
                        """
                        SELECT a.id, trip_id, truck_id, kind, opened_at, closed_at
                        FROM alert a JOIN trip t ON t.id = trip_id
                        WHERE trip_id = ? ORDER BY a.id
                        """)
                .param(trip)
                .query(Alert.class)
                .list();
    }

    @Transactional(readOnly = true)
    public List<Alert> openAlerts() {
        return jdbc.sql(
                        """
                        SELECT a.id, trip_id, truck_id, kind, opened_at, closed_at
                        FROM alert a JOIN trip t ON t.id = trip_id
                        WHERE closed_at IS NULL ORDER BY a.id LIMIT 100
                        """)
                .query(Alert.class)
                .list();
    }

    @Transactional(readOnly = true)
    public List<Route> routes() {
        return jdbc.sql(
                        "SELECT id AS route_id, latitudes, longitudes, width_km FROM route ORDER BY id")
                .query((row, n) -> route(row))
                .list();
    }

    /** The newest trips, more would not fit on a map. */
    @Transactional(readOnly = true)
    public List<OnTheWay> onTheWay() {
        return jdbc.sql(
                        """
                        SELECT t.id, truck_id, route_id, last_at, latitude, longitude,
                               ARRAY (SELECT kind FROM alert
                                      WHERE trip_id = t.id AND closed_at IS NULL ORDER BY kind) AS open
                        FROM trip t LEFT JOIN truck USING (truck_id)
                        WHERE ended_at IS NULL ORDER BY t.id DESC LIMIT 200
                        """)
                .query((row, n) -> {
                    var lastAt = row.getObject("last_at", OffsetDateTime.class);
                    return new OnTheWay(
                            row.getObject("id", UUID.class),
                            row.getString("truck_id"),
                            row.getString("route_id"),
                            lastAt == null ? null : lastAt.toInstant(),
                            row.getObject("latitude", Double.class),
                            row.getObject("longitude", Double.class),
                            List.of((String[]) row.getArray("open").getArray()));
                })
                .list();
    }

    /** Positions newer than everything known before, in the order they were taken. */
    void follow(List<TruckPosition> fresh) {
        var byTruck = fresh.stream().collect(Collectors.groupingBy(TruckPosition::truckId));
        for (var trip : watched(byTruck.keySet().toArray(String[]::new))) {
            var positions = byTruck.get(trip.truckId());
            if (trip.open().contains("SILENT")) {
                close(trip.id(), "SILENT", positions.getFirst().at());
            }
            boolean alerted = trip.open().contains("OFF_ROUTE");
            boolean strayed = trip.strayed();
            for (var position : positions) {
                boolean off = trip.route().isOffRoute(position.latitude(), position.longitude());
                // one wrong reading is a mistake, two are a truck on another road
                if (off && strayed && !alerted) {
                    open(trip.id(), "OFF_ROUTE", position.at());
                    alerted = true;
                } else if (!off && alerted) {
                    close(trip.id(), "OFF_ROUTE", position.at());
                    alerted = false;
                }
                strayed = off;
            }
            // most trucks are where they should be, and cost no statement at all
            if (strayed != trip.strayed()) {
                jdbc.sql("UPDATE trip SET strayed = ? WHERE id = ?")
                        .params(strayed, trip.id())
                        .update();
            }
        }
    }

    /** A truck that says nothing is as interesting as one on the wrong road. */
    @Transactional
    public int reportSilent(Duration after) {
        return jdbc.sql(
                        """
                        INSERT INTO alert (trip_id, kind, opened_at)
                        SELECT t.id, 'SILENT', now()
                        FROM trip t LEFT JOIN truck USING (truck_id)
                        WHERE ended_at IS NULL
                          AND greatest(started_at, last_at) < :before
                        ON CONFLICT (trip_id, kind) WHERE closed_at IS NULL DO NOTHING
                        """)
                .param("before", Instant.now().minus(after).atOffset(ZoneOffset.UTC))
                .update();
    }

    private List<Watched> watched(String[] trucks) {
        return jdbc.sql(
                        """
                        SELECT t.id, truck_id, strayed, route_id, latitudes, longitudes, width_km,
                               ARRAY (SELECT kind FROM alert
                                      WHERE trip_id = t.id AND closed_at IS NULL) AS open
                        FROM trip t JOIN route r ON r.id = route_id
                        WHERE ended_at IS NULL AND truck_id = ANY (?)
                        """)
                .param(trucks)
                .query((row, n) ->
                        new Watched(
                                row.getObject("id", UUID.class),
                                row.getString("truck_id"),
                                row.getBoolean("strayed"),
                                Set.of((String[]) row.getArray("open").getArray()),
                                route(row)))
                .list();
    }

    private static Route route(ResultSet row) throws SQLException {
        var latitudes = (Double[]) row.getArray("latitudes").getArray();
        var longitudes = (Double[]) row.getArray("longitudes").getArray();
        return new Route(
                row.getString("route_id"),
                IntStream.range(0, latitudes.length)
                        .mapToObj(i -> new Point(latitudes[i], longitudes[i]))
                        .toList(),
                row.getDouble("width_km"));
    }

    private void open(UUID trip, String kind, Instant at) {
        jdbc.sql(
                        """
                        INSERT INTO alert (trip_id, kind, opened_at) VALUES (?, ?, ?)
                        ON CONFLICT (trip_id, kind) WHERE closed_at IS NULL DO NOTHING
                        """)
                .params(trip, kind, utc(at))
                .update();
    }

    private void close(UUID trip, String kind, Instant at) {
        jdbc.sql(
                        """
                        UPDATE alert SET closed_at = ?
                        WHERE trip_id = ? AND kind = ? AND closed_at IS NULL
                        """)
                .params(utc(at), trip, kind)
                .update();
    }

    private static OffsetDateTime utc(Instant at) {
        return at.atOffset(ZoneOffset.UTC);
    }
}
