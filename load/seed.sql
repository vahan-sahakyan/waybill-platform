-- a million finished declarations, 200,000 of them from one big trader
-- his 20 rejected ones are among the oldest
-- not searched here, and a million entries would keep the indexer busy
ALTER TABLE declaration DISABLE TRIGGER declaration_changed;
INSERT INTO declaration (id, trader_id, client_ref, status, lane, risk_reasons, total_value, total_duty,
                         tariff_version, version, created_at, lodged_at)
SELECT uuidv7(age), trader, 'seed-' || n,
       CASE WHEN trader = 'trader' AND n > 999900 THEN 'REJECTED' ELSE 'RELEASED' END,
       'GREEN', '{}', 1000, 75, 1, 3, now() + age, now() + age
FROM (
    SELECT n, CASE WHEN n % 5 = 0 THEN 'trader' ELSE 'trader-' || n % 1000 END AS trader,
           make_interval(secs => -n * 30) AS age
    FROM generate_series(1, 1000000) n
) seed;

ALTER TABLE declaration ENABLE TRIGGER declaration_changed;

INSERT INTO declaration_line (declaration_id, line_no, goods_code, description, origin, quantity, customs_value, duty_rate, duty_amount)
SELECT id, line_no, '0901.21', 'seed', 'BR', 10, 500, 7.5, 37.5
FROM declaration, generate_series(1, 2) line_no
WHERE client_ref LIKE 'seed-%';

ANALYZE;
