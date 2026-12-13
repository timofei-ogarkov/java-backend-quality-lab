-- Synthetic seed data. Item 5 has a single unit on purpose: it is the
-- "last unit" used in the concurrency demo.
INSERT INTO items (id, sku, name, stock) VALUES (1, 'SKU-0001', 'Steel bolt M8',        100);
INSERT INTO items (id, sku, name, stock) VALUES (2, 'SKU-0002', 'Hex nut M8',           250);
INSERT INTO items (id, sku, name, stock) VALUES (3, 'SKU-0003', 'Washer 8 mm',           40);
INSERT INTO items (id, sku, name, stock) VALUES (4, 'SKU-0004', 'Cable tie 200 mm',      10);
INSERT INTO items (id, sku, name, stock) VALUES (5, 'SKU-0005', 'Torque wrench 1/2 in',   1);

ALTER TABLE items ALTER COLUMN id RESTART WITH 6;
