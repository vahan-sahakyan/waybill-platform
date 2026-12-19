CREATE TABLE tariff_version (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    valid_from date NOT NULL UNIQUE,
    -- null until published: a tariff can be prepared in advance
    published_at timestamptz
);

CREATE TABLE tariff_rate (
    version_id bigint NOT NULL REFERENCES tariff_version,
    goods_code text NOT NULL,
    -- null means any origin
    origin varchar(2),
    rate_percent numeric(7, 4) NOT NULL CHECK (rate_percent >= 0),
    UNIQUE NULLS NOT DISTINCT (version_id, goods_code, origin)
);
