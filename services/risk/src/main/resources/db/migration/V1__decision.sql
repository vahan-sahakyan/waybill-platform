-- one decision per declaration: the same event twice finds the first one
CREATE TABLE decision (
    declaration_id uuid PRIMARY KEY,
    lane text NOT NULL CHECK (lane IN ('GREEN', 'YELLOW', 'RED')),
    reasons text[] NOT NULL,
    decided_at timestamptz NOT NULL DEFAULT now()
);
