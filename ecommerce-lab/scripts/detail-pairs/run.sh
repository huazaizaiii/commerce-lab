#!/bin/bash
set -eu
cd "$(dirname "$0")"
for stage in "$@"; do
 python3 build.py "$stage"
 python3 run.py "$stage"
done
