#!/bin/bash
set -eu
cd "$(dirname "$0")"
mkdir -p .build
for stage in "$@"; do
 (python3 build.py "$stage" && python3 run.py "$stage") >".build/$stage.log" 2>&1 || { tail -20 ".build/$stage.log"; exit 1; }
 tail -1 ".build/$stage.log"
done
