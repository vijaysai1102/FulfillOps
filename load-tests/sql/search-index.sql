-- Compares the product search with and without idx_products_search. The index is dropped inside a transaction that is
-- rolled back, so the database does not change. Run against catalog_db after benchmark-catalog.sql.
\set QUIET on
\pset footer off
CREATE FUNCTION pg_temp.measure(label text) RETURNS TABLE (variant text, runs int, average_ms numeric, p95_ms numeric) LANGUAGE plpgsql AS $$
DECLARE
    started timestamptz; durations double precision[] := '{}'; pattern text;
BEGIN
    FOR run IN 1..105 LOOP
        pattern := '%bench-' || lpad(((run * 463) % 5000)::text, 5, '0') || '%';
        started := clock_timestamp();
        EXECUTE 'SELECT p.*, c.name FROM products p JOIN categories c ON c.id = p.category_id
                 WHERE lower(p.sku || '' '' || p.name) LIKE $1 ESCAPE ''\'' ORDER BY p.name, p.id LIMIT 20' USING pattern;
        -- The first runs only warm the buffers.
        IF run > 5 THEN durations := durations || extract(epoch FROM clock_timestamp() - started) * 1000; END IF;
    END LOOP;
    RETURN QUERY SELECT label, count(*)::int, round(avg(d)::numeric, 3), round((percentile_cont(0.95) WITHIN GROUP (ORDER BY d))::numeric, 3) FROM unnest(durations) d;
END $$;
SELECT count(*) AS products FROM products;
SELECT * FROM pg_temp.measure('with index');
\echo Plan with index
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT p.* FROM products p WHERE lower(p.sku || ' ' || p.name) LIKE '%bench-01234%' ESCAPE '\' ORDER BY p.name, p.id LIMIT 20;
BEGIN;
DROP INDEX idx_products_search;
SELECT * FROM pg_temp.measure('without index');
\echo Plan without index
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF) SELECT p.* FROM products p WHERE lower(p.sku || ' ' || p.name) LIKE '%bench-01234%' ESCAPE '\' ORDER BY p.name, p.id LIMIT 20;
ROLLBACK;
