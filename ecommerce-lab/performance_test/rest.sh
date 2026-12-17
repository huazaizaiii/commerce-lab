#!/bin/bash
set -eu
export LOAD=$(mktemp -d)/bench
export BENCH_JAR=$(cat raw/jar.path)
export PERF_LIMIT=2500
go build -o "$LOAD" bench.go
if [ "$1" = 2 ]; then bash db.sh <anchors.sql >raw/anchors.txt; fi
for i in $(seq "$1" "$2"); do
 echo "V$i $(date)"
 bash start.sh "$i" bash fast.sh
done
