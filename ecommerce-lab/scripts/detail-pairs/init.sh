#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
docker compose up -d --wait
query(){ docker compose exec -T db sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -uec_pairs ec_pairs' ; }
if ! echo 'SELECT 1 FROM products LIMIT 1' | query >/dev/null 2>&1; then
 cat ../../catalog-service/src/main/resources/db/mysql/*.sql ../../order-service/src/main/resources/db/mysql/*.sql ../../order-service/src/main/resources/db/migration/*.sql ../../inventory-service/src/main/resources/db/migration/*.sql ../../performance_test/seed.sql seed.sql | query
fi
for pair in 'catalog products id 1213254' 'order orders id 1000000' 'inventory stock product_id 1000000'; do
 set -- $pair
 dir=../../$1-service/performance-test/pairs
 mkdir -p "$dir"
 echo "SELECT VERSION(),COUNT(*),MIN($3),MAX($3) FROM $2; EXPLAIN SELECT * FROM $2 WHERE $3=42;" | query | tee "$dir/seed.txt"
 awk -v n="$4" 'NR==2{ok=($2==n && $3==1 && $4==n)} END{exit !ok}' "$dir/seed.txt"
done
