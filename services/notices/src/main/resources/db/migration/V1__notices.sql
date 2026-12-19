CREATE TABLE address (
    trader_id text PRIMARY KEY,
    email text NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE notice (
    declaration_id uuid NOT NULL,
    kind text NOT NULL CHECK (kind IN ('TO_PAY', 'RELEASED')),
    trader_id text NOT NULL,
    total_duty numeric(19, 4) NOT NULL,
    happened_at timestamptz NOT NULL,
    sent_at timestamptz,
    -- the same event twice is one notice
    PRIMARY KEY (declaration_id, kind)
);

CREATE INDEX notice_unsent ON notice (trader_id) WHERE sent_at IS NULL;
