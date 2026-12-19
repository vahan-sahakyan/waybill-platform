-- set by the risk service, empty until it answers
ALTER TABLE declaration ADD COLUMN lane text CHECK (lane IN ('GREEN', 'YELLOW', 'RED'));
ALTER TABLE declaration ADD COLUMN risk_reasons text[];

-- lodged before there were lanes: an officer looks at them, as before
UPDATE declaration SET lane = 'YELLOW', risk_reasons = '{}' WHERE status = 'LODGED';

-- two queues now: officers take yellow and red, green needs nobody
DROP INDEX declaration_queue;
CREATE INDEX declaration_officer_queue ON declaration (lodged_at)
    WHERE status = 'LODGED' AND lane IN ('YELLOW', 'RED');
CREATE INDEX declaration_green_queue ON declaration (lodged_at)
    WHERE status = 'LODGED' AND lane = 'GREEN';

-- events to send, deleted once kafka has them
CREATE TABLE outbox (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    topic text NOT NULL,
    key text NOT NULL,
    payload text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
