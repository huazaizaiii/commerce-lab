#!/bin/bash
set -eu
file=raw/shock-$STAGE.jsonl
"$LOAD" page 32 2 >"$file"
if [ "$STAGE" -lt 6 ]; then
 "$LOAD" many 32 2 >>"$file"
 # Compress the steady-state expiry schedule into a short reproducible test.
 docker compose exec -T redis redis-cli EVAL 'local n=0 for i=9900,9963 do local k=ARGV[1]..i local ttl=redis.call("pttl",k) if ttl>0 then local delay=3500 if ARGV[2]=="5" then delay=3500+(ttl-58000)/5 end redis.call("pexpire",k,math.floor(delay));n=n+1 end end return n' 0 "pt:$STAGE:100:" "$STAGE" |grep -x 64
 "$LOAD" many 64 8 >>"$file"
fi
if [ "$STAGE" -ge 5 ]; then
 "$LOAD" degrade 128 4 >>"$file"
fi
