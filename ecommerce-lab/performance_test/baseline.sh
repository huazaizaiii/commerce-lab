#!/bin/bash
set -eu
dest=raw/v$STAGE.jsonl
: >"$dest"
bash db.sh >raw/plan-$STAGE.txt <<'SQL'
EXPLAIN ANALYZE SELECT COUNT(*) FROM products;
EXPLAIN ANALYZE SELECT * FROM products ORDER BY id DESC LIMIT 100 OFFSET 999900;
EXPLAIN ANALYZE SELECT * FROM products ORDER BY price_cents DESC,id DESC LIMIT 100;
SQL
"$LOAD" page 2 2 >raw/warm-$STAGE.json
for c in 1 2 4 8 16; do "$LOAD" page $c 5 >> "$dest"; done
for c in 1 4 8; do "$LOAD" price $c 4 >> "$dest"; done
python3 repeat.py "$dest" >raw/best-$STAGE.txt
for c in $(cat raw/best-$STAGE.txt); do "$LOAD" page $c 6 >>"$dest"; done
curl -fs localhost:19381/actuator/prometheus |grep '^commerce_stage_seconds_' >raw/v$STAGE.prom
bash crud.sh
