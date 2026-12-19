INSERT INTO tariff_version (valid_from, published_at)
VALUES ('2025-01-01', now()), ('2026-07-01', now());

INSERT INTO tariff_rate (version_id, goods_code, origin, rate_percent)
SELECT v.id, r.goods_code, r.origin, r.rate_percent
FROM tariff_version v
JOIN (VALUES
    (DATE '2025-01-01', '0901.21', NULL, 10),
    (DATE '2025-01-01', '0901.21', 'BR', 7.5),
    (DATE '2025-01-01', '6403.59', NULL, 17),
    (DATE '2025-01-01', '8471.30', NULL, 0),
    (DATE '2025-01-01', '8703.23', NULL, 22),
    (DATE '2026-07-01', '0901.21', NULL, 12),
    (DATE '2026-07-01', '0901.21', 'BR', 7.5),
    (DATE '2026-07-01', '6403.59', NULL, 15),
    (DATE '2026-07-01', '8471.30', NULL, 2.5),
    (DATE '2026-07-01', '8703.23', NULL, 22)
) AS r (valid_from, goods_code, origin, rate_percent) ON r.valid_from = v.valid_from;
