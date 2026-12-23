-- Synthetic stock for load tests only. Run against inventory_db.
INSERT INTO stock_levels (id, sku, warehouse_id, available, updated_at)
SELECT gen_random_uuid(), 'BENCH-' || lpad(n::text, 6, '0'), w.id, 1000000, now()
FROM generate_series(1, 1000) AS n CROSS JOIN warehouses w
ON CONFLICT (sku, warehouse_id) DO NOTHING;
INSERT INTO stock_levels (id, sku, warehouse_id, available, reserved, updated_at)
SELECT gen_random_uuid(), 'BENCH-LIMITED', id, 50, 0, now() FROM warehouses ORDER BY code LIMIT 1
ON CONFLICT (sku, warehouse_id) DO UPDATE SET available = 50, reserved = 0;
VACUUM ANALYZE stock_levels;
