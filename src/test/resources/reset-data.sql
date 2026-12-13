-- Restores the seed state before each integration test so tests do not
-- depend on execution order.
DELETE FROM reservations;
ALTER TABLE reservations ALTER COLUMN id RESTART WITH 1;
UPDATE items SET stock = 100 WHERE id = 1;
UPDATE items SET stock = 250 WHERE id = 2;
UPDATE items SET stock = 40  WHERE id = 3;
UPDATE items SET stock = 10  WHERE id = 4;
UPDATE items SET stock = 1   WHERE id = 5;
