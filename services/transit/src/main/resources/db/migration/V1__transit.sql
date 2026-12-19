-- every position, one partition per day. Dropping a day is instant, deleting it would not be
CREATE TABLE position (
    truck_id text NOT NULL,
    at timestamptz NOT NULL,
    latitude double precision NOT NULL,
    longitude double precision NOT NULL,
    -- the same position sent twice is one row
    PRIMARY KEY (truck_id, at)
) PARTITION BY RANGE (at);

-- the newest position of each truck
CREATE TABLE truck (
    truck_id text PRIMARY KEY,
    last_at timestamptz NOT NULL,
    latitude double precision NOT NULL,
    longitude double precision NOT NULL
) WITH (fillfactor = 70); -- room to update a row in place, each changes once a minute

-- points from start to end, and how far a truck may stray
CREATE TABLE route (
    id text PRIMARY KEY,
    latitudes double precision[] NOT NULL,
    longitudes double precision[] NOT NULL,
    width_km double precision NOT NULL CHECK (width_km > 0),
    CHECK (cardinality(latitudes) = cardinality(longitudes) AND cardinality(latitudes) >= 2)
);

CREATE TABLE trip (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    truck_id text NOT NULL,
    route_id text NOT NULL REFERENCES route,
    started_at timestamptz NOT NULL DEFAULT now(),
    ended_at timestamptz,
    -- the last reading was off the route. The next one decides whether it was a mistake
    strayed boolean NOT NULL DEFAULT false
);

CREATE UNIQUE INDEX trip_one_per_truck ON trip (truck_id) WHERE ended_at IS NULL;

CREATE TABLE alert (
    id uuid PRIMARY KEY DEFAULT uuidv7(),
    trip_id uuid NOT NULL REFERENCES trip,
    kind text NOT NULL CHECK (kind IN ('OFF_ROUTE', 'SILENT')),
    opened_at timestamptz NOT NULL,
    closed_at timestamptz
);

-- one open alert per problem, however many positions say the same
CREATE UNIQUE INDEX alert_open ON alert (trip_id, kind) WHERE closed_at IS NULL;

-- an invented country, in the sea where both coordinates are about zero
INSERT INTO route VALUES
    ('north', '{0, 0.8, 1.5}', '{0, 0.3, 0.2}', 5),
    ('east', '{0, -0.2, 0.1}', '{0, 0.9, 1.8}', 5);
