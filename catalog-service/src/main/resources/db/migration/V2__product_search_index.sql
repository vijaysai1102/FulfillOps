-- Separate migration so the benchmark can compare the same query with and without this index.
-- A trigram index serves "contains" searches, which a B-tree cannot.
CREATE INDEX idx_products_search ON products USING gin ((lower(sku || ' ' || name)) gin_trgm_ops);
