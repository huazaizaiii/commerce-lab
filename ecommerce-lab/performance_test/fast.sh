#!/bin/bash
set -eu
dest=raw/v$STAGE.jsonl
: >"$dest"
cmp raw/page-0.json raw/page-$STAGE.json
"$LOAD" page 32 3 >raw/warm-$STAGE.json
for c in 1 4 16 32 64 96 128 200 320 512 768; do
 "$LOAD" page $c 3 >> "$dest"
done
python3 repeat.py "$dest" >raw/best-$STAGE.txt
for c in $(cat raw/best-$STAGE.txt); do "$LOAD" page $c 4 >>"$dest"; done
curl -fs localhost:19381/actuator/prometheus |grep '^commerce_stage_seconds_' >raw/v$STAGE.prom
if [ "$STAGE" -ge 4 ]; then
 "$LOAD" empty 16 2 >>"$dest"
 "$LOAD" many 64 2 >>"$dest"
 docker compose exec -T redis redis-cli --raw EVAL 'local r={} for i=9900,9963 do table.insert(r,redis.call("pttl",ARGV[1]..i)) end return r' 0 "pt:$STAGE:100:" >raw/ttl-$STAGE.txt
 for j in 1 2 3; do
  docker compose exec -T redis redis-cli DEL "pt:$STAGE:100:10000" >/dev/null
  sleep 1.1
  "$LOAD" burst 128 0 >> "$dest"
 done
fi
bash crud.sh
