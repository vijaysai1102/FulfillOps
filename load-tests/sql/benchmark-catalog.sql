-- Synthetic products for load tests only. Run against catalog_db.
INSERT INTO products (id, sku, name, description, category_id, price, status, created_at, updated_at)
SELECT gen_random_uuid(), 'BENCH-' || lpad(n::text, 6, '0'),
       (ARRAY['Steel','Compact','Heavy-Duty','Portable','Industrial'])[1 + n % 5] || ' '
         || (ARRAY['Scanner','Pallet','Shelf','Cart','Label Roll','Sensor','Cabinet'])[1 + n % 7] || ' ' || n,
       'Benchmark product', (SELECT id FROM categories ORDER BY name LIMIT 1), 5 + n % 500, 'ACTIVE', now(), now()
FROM generate_series(1, 50000) AS n
ON CONFLICT (sku) DO NOTHING;
INSERT INTO products (id, sku, name, category_id, price, status, created_at, updated_at)
SELECT gen_random_uuid(), 'BENCH-LIMITED', 'Limited Stock Item', (SELECT id FROM categories ORDER BY name LIMIT 1), 10, 'ACTIVE', now(), now()
ON CONFLICT (sku) DO NOTHING;
VACUUM ANALYZE products;
