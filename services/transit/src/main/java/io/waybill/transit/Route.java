package io.waybill.transit;

import java.util.List;

/** The way a truck has to take, as straight pieces, and how far from it is still fine. */
record Route(String id, List<Point> points, double widthKm) {

    record Point(double latitude, double longitude) {}

    private static final double KM_PER_DEGREE = 111.32;

    boolean isOffRoute(double latitude, double longitude) {
        return distanceKm(latitude, longitude) > widthKm;
    }

    double distanceKm(double latitude, double longitude) {
        double nearest = Double.MAX_VALUE;
        for (int i = 1; i < points.size(); i++) {
            nearest =
                    Math.min(
                            nearest,
                            distance(points.get(i - 1), points.get(i), latitude, longitude));
        }
        return nearest;
    }

    /**
     * Treats the ground as flat around the position, which is off by far less than a truck's GPS
     * over the length of a route.
     */
    private static double distance(Point a, Point b, double latitude, double longitude) {
        double kmPerLongitude = KM_PER_DEGREE * Math.cos(Math.toRadians(latitude));
        // kilometres from the position, which is at 0,0
        double ax = (a.longitude() - longitude) * kmPerLongitude;
        double ay = (a.latitude() - latitude) * KM_PER_DEGREE;
        double dx = (b.longitude() - longitude) * kmPerLongitude - ax;
        double dy = (b.latitude() - latitude) * KM_PER_DEGREE - ay;
        double length = dx * dx + dy * dy;
        // how far along the piece the nearest point is, 0 at its start and 1 at its end
        double along = length == 0 ? 0 : Math.clamp(-(ax * dx + ay * dy) / length, 0, 1);
        return Math.hypot(ax + along * dx, ay + along * dy);
    }
}
