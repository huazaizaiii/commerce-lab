CREATE TABLE digits(n int primary key);
INSERT INTO digits VALUES (0),(1),(2),(3),(4),(5),(6),(7),(8),(9);
INSERT INTO products(id,name,price_cents,sku,brand,category,description,status,created_at,updated_at)
SELECT i,CONCAT('Product ',i),1+MOD(i*7919,100000),CONCAT('TEST-ITEM-',LPAD(i,12,'0')),CONCAT('Brand',MOD(i,50)),'tools',REPEAT('ab',40),IF(MOD(i,10)=0,'DRAFT','ACTIVE'),1700000000000+i,1700000000000+i
FROM (SELECT 1+a.n+10*b.n+100*c.n+1000*d.n+10000*e.n+100000*f.n+1000000*g.n i
FROM digits a CROSS JOIN digits b CROSS JOIN digits c CROSS JOIN digits d CROSS JOIN digits e CROSS JOIN digits f CROSS JOIN digits g WHERE g.n<2) t
WHERE i<=1213254 ORDER BY i;
ANALYZE TABLE products;
SELECT COUNT(*), MIN(id), MAX(id) FROM products;
