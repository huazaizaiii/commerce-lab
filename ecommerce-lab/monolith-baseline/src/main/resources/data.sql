INSERT INTO products (id, name, stock)
SELECT 1, 'Coffee Beans', 2000
WHERE NOT EXISTS (SELECT 1 FROM products WHERE id = 1);

INSERT INTO products (id, name, stock)
SELECT 2, 'Travel Mug', 50000
WHERE NOT EXISTS (SELECT 1 FROM products WHERE id = 2);
