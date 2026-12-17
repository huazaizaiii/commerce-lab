INSERT INTO orders (id,user_id,product_id,quantity,status,product_name,unit_price_cents,note,created_at,updated_at)
SELECT id,1+MOD(id,100000),id,1+MOD(id,10),'PENDING',name,price_cents,'lab',created_at,updated_at FROM products WHERE id<=1000000 ORDER BY id;
INSERT INTO stock(product_id,quantity,warehouse_code,reserved_quantity,reorder_point,version,updated_at)
SELECT id,100+MOD(id,500),'MAIN',0,10,0,updated_at FROM products WHERE id<=1000000 ORDER BY id;
ANALYZE TABLE stock,orders;
