#!/bin/bash
set -eu
docker compose up -d --wait
cat ../catalog-service/src/main/resources/db/mysql/*.sql seed.sql | bash db.sh
