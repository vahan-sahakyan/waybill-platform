package io.waybill.transit;

import io.waybill.contracts.TruckPosition;
import java.sql.Array;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores a batch with two statements, however many positions it has. The same batch twice changes
 * nothing, and a position that arrives late is stored without turning the truck back.
 */
@Service
class Positions {

    private final JdbcTemplate jdbc;
    private final Trips trips;

    Positions(JdbcTemplate jdbc, Trips trips) {
        this.jdbc = jdbc;
        this.trips = trips;
    }

    @Transactional
    public void save(List<TruckPosition> batch) {
        insert(batch);
        var moved = moveTrucks(batch);
        var fresh =
                batch.stream()
                        .filter(p -> moved.containsKey(p.truckId()))
                        .filter(p -> p.at().isAfter(moved.get(p.truckId())))
                        .sorted(Comparator.comparing(TruckPosition::at))
                        .toList();
        if (!fresh.isEmpty()) {
            trips.follow(fresh);
        }
    }

    private void insert(List<TruckPosition> batch) {
        withArrays(
                batch,
                """
                INSERT INTO position (truck_id, at, latitude, longitude)
                SELECT * FROM unnest(?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """,
                statement -> null);
    }

    /** Returns where each truck that moved was in time before, the beginning of time if new. */
    private Map<String, Instant> moveTrucks(List<TruckPosition> batch) {
        return withArrays(
                batch,
                """
                INSERT INTO truck (truck_id, last_at, latitude, longitude)
                SELECT DISTINCT ON (truck_id) * FROM unnest(?, ?, ?, ?) AS p (truck_id, at, latitude, longitude)
                -- always in the same order, so two batches cannot wait for each other
                ORDER BY truck_id, at DESC
                ON CONFLICT (truck_id) DO UPDATE
                SET last_at = excluded.last_at, latitude = excluded.latitude, longitude = excluded.longitude
                WHERE truck.last_at < excluded.last_at
                RETURNING truck_id, old.last_at
                """,
                rows -> {
                    Map<String, Instant> moved = new HashMap<>();
                    try {
                        while (rows.next()) {
                            var before = rows.getObject(2, OffsetDateTime.class);
                            moved.put(
                                    rows.getString(1),
                                    before == null ? Instant.MIN : before.toInstant());
                        }
                    } catch (SQLException e) {
                        throw new IllegalStateException(e);
                    }
                    return moved;
                });
    }

    private <T> T withArrays(
            List<TruckPosition> batch, String sql, Function<java.sql.ResultSet, T> read) {
        return jdbc.execute(
                (ConnectionCallback<T>)
                        connection -> {
                            try (var statement = connection.prepareStatement(sql)) {
                                statement.setArray(
                                        1,
                                        array(connection, "text", batch, TruckPosition::truckId));
                                statement.setArray(
                                        2,
                                        array(
                                                connection,
                                                "timestamptz",
                                                batch,
                                                p -> p.at().atOffset(ZoneOffset.UTC)));
                                statement.setArray(
                                        3,
                                        array(
                                                connection,
                                                "float8",
                                                batch,
                                                TruckPosition::latitude));
                                statement.setArray(
                                        4,
                                        array(
                                                connection,
                                                "float8",
                                                batch,
                                                TruckPosition::longitude));
                                return statement.execute()
                                        ? read.apply(statement.getResultSet())
                                        : null;
                            }
                        });
    }

    private static Array array(
            Connection connection,
            String type,
            List<TruckPosition> batch,
            Function<TruckPosition, Object> value)
            throws SQLException {
        return connection.createArrayOf(type, batch.stream().map(value).toArray());
    }
}
