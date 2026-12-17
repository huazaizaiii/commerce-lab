#!/bin/bash
set -eu
export LOAD=$(mktemp -d)/bench
go build -o "$LOAD" bench.go
echo 'DROP INDEX perf_price_id ON products;'|bash db.sh
for i in 0 1; do
 if [ "$i" = 1 ]; then echo 'CREATE INDEX perf_price_id ON products(price_cents DESC,id DESC); ANALYZE TABLE products;'|bash db.sh; fi
 mv raw/crud-$i.jsonl raw/excluded-$i.jsonl
 bash start.sh $i bash crud.sh
done
