#!/bin/bash
set -eu
export LOAD=$(mktemp -d)/bench
export BENCH_JAR=$(cat raw/jar.path)
export PERF_LIMIT=500
go build -o "$LOAD" bench.go
for i in 4 5 6 7; do bash start.sh "$i" bash shock.sh; done
