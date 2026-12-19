package io.waybill.transit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import io.waybill.transit.Route.Point;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RouteTest {

    // one degree north, then one degree east
    private static final Route ROUTE =
            new Route("r", List.of(new Point(0, 0), new Point(1, 0), new Point(1, 1)), 5);

    @ParameterizedTest
    @CsvSource({
        "0.5, 0, 0, false",
        "0.5, 0.01, 1.11, false",
        "0.5, 0.1, 11.13, true",
        // behind the start, not next to the endless line
        "-0.1, 0, 11.13, true",
        // at the corner
        "1.02, -0.02, 3.15, false",
        // next to the second piece
        "0.9, 0.5, 11.13, true",
    })
    void measuresToTheNearestPiece(double latitude, double longitude, double km, boolean off) {
        assertThat(ROUTE.distanceKm(latitude, longitude)).isCloseTo(km, within(0.05));
        assertThat(ROUTE.isOffRoute(latitude, longitude)).isEqualTo(off);
    }
}
