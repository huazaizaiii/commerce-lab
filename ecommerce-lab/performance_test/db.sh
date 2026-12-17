#!/bin/bash
set -eu
docker compose exec -T db sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -uec_catalog ec_catalog'
