ALTER TABLE order_items ADD COLUMN product_name varchar(100);

UPDATE order_items
SET product_name = products.name
FROM products
WHERE order_items.product_id = products.id;

ALTER TABLE order_items ALTER COLUMN product_name SET NOT NULL;
