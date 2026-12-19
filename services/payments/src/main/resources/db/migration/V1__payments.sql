-- what a trader owes, one row per assessed declaration
CREATE TABLE due (
    declaration_id uuid PRIMARY KEY,
    trader_id text,
    amount numeric(19, 4) NOT NULL CHECK (amount >= 0),
    paid_at timestamptz
);

-- what the bank told us. no foreign key: the bank can be faster than our own event
CREATE TABLE bank_payment (
    -- the bank's reference: telling us twice changes nothing
    bank_ref text PRIMARY KEY,
    declaration_id uuid NOT NULL,
    amount numeric(19, 4) NOT NULL CHECK (amount > 0),
    paid_at timestamptz NOT NULL,
    source text NOT NULL CHECK (source IN ('CALLBACK', 'STATEMENT')),
    received_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX bank_payment_by_declaration ON bank_payment (declaration_id);
CREATE INDEX bank_payment_by_day ON bank_payment (paid_at);

-- events to send, deleted once kafka has them
CREATE TABLE outbox (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    topic text NOT NULL,
    key text NOT NULL,
    payload text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
