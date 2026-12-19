CREATE TABLE declaration (
    id uuid PRIMARY KEY,
    trader_id text NOT NULL,
    -- the trader's own reference: sending the same one twice creates one declaration
    client_ref text NOT NULL,
    status text NOT NULL CHECK (status IN ('DRAFT', 'LODGED', 'UNDER_REVIEW', 'ASSESSED', 'REJECTED', 'CANCELLED')),
    officer_id text,
    total_value numeric(19, 4) NOT NULL,
    total_duty numeric(19, 4),
    tariff_version bigint,
    version bigint NOT NULL,
    created_at timestamptz NOT NULL,
    lodged_at timestamptz,
    UNIQUE (trader_id, client_ref)
);

-- ids are time ordered (uuid v7), so this serves "my newest declarations"
CREATE INDEX declaration_by_trader ON declaration (trader_id, id DESC);

-- the officers' queue: only waiting declarations are in it
CREATE INDEX declaration_queue ON declaration (lodged_at) WHERE status = 'LODGED';

CREATE TABLE declaration_line (
    declaration_id uuid NOT NULL REFERENCES declaration,
    line_no integer NOT NULL,
    goods_code text NOT NULL,
    description text NOT NULL,
    origin varchar(2) NOT NULL,
    quantity numeric(19, 4) NOT NULL CHECK (quantity > 0),
    customs_value numeric(19, 4) NOT NULL CHECK (customs_value >= 0),
    duty_rate numeric(7, 4),
    duty_amount numeric(19, 4),
    PRIMARY KEY (declaration_id, line_no)
);

-- the audit trail: rows are only ever added
CREATE TABLE declaration_event (
    id uuid PRIMARY KEY,
    declaration_id uuid NOT NULL REFERENCES declaration,
    from_status text,
    to_status text NOT NULL,
    actor text NOT NULL,
    reason text,
    at timestamptz NOT NULL
);

CREATE INDEX declaration_event_by_declaration ON declaration_event (declaration_id, id);
