#!/bin/bash
set -eu
dest=raw/crud-$STAGE.jsonl
: >"$dest"
for mode in read update create delete; do
 if [ "$mode" = delete ]; then
 echo "DELETE FROM products WHERE id>1213254; INSERT INTO products(id,name,price_cents,sku) SELECT id+2000000,'Delete',1,CONCAT('DELETE-',id) FROM products WHERE id<=150000;"|bash db.sh
 fi
 for c in 8 64 160 320; do "$LOAD" $mode $c 2 >> "$dest"; done
done
echo "DELETE FROM products WHERE id>1213254; UPDATE products SET name=CONCAT('Product ',id),price_cents=1+MOD(id*7919,100000) WHERE id<=320; SELECT COUNT(*) FROM products;" |bash db.sh
