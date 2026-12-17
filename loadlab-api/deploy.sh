#!/bin/sh
set -eu
cd "$(dirname "$0")"
arch=$(docker version --format '{{.Server.Arch}}')
CGO_ENABLED=0 GOOS=linux GOARCH="$arch" go build -o loadlab-linux .
(cd ../loadlab-web && npm ci --prefer-offline --no-audit --no-fund && npm run build)
set -- -f compose.yaml
if docker network inspect commerce-lab_default >/dev/null 2>&1; then
  set -- "$@" -f commerce.yaml
fi
docker compose "$@" up -d --build
