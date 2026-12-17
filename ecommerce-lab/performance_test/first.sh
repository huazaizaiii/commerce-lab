#!/bin/bash
set -eu
export LOAD=$(mktemp -d)/bench
go build -o "$LOAD" bench.go
bash start.sh 0 bash baseline.sh
echo 'CREATE INDEX perf_price_id ON products(price_cents DESC,id DESC); ANALYZE TABLE products;' |bash db.sh
bash start.sh 1 bash baseline.sh
