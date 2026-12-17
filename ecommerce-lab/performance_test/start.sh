#!/bin/bash
set -eu
export STAGE=$1
jar=${BENCH_JAR:-../catalog-service/target/catalog-service.jar}
pool=10; threads=200
if [ "$STAGE" -ge 3 ]; then pool=24; threads=320; fi
java -Xms384m -Xmx768m -XX:ActiveProcessorCount=6 -jar "$jar" --server.address=127.0.0.1 --server.port=18381 --management.server.port=19381 --spring.profiles.active=mysql --spring.flyway.enabled=false --spring.datasource.url='jdbc:mysql://127.0.0.1:23316/ec_catalog?sslMode=DISABLED&allowPublicKeyRetrieval=true&socketTimeout=15000' --spring.datasource.username=ec_catalog --spring.datasource.password=perf-only-local --spring.data.redis.host=127.0.0.1 --spring.data.redis.port=26389 --spring.data.redis.timeout=2s --spring.datasource.hikari.maximum-pool-size=$pool --server.tomcat.threads.max=$threads --lab.api.delay-ms=20 >raw/java-$1.log 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true; wait "$pid" || true' EXIT
for i in {1..50}; do
 kill -0 "$pid" || exit 1
 if curl -fs --max-time 2 'http://127.0.0.1:18381/products/1' >/dev/null; then break; fi
 sleep 1
done
kill -0 "$pid"
curl -fsS 'http://127.0.0.1:18381/products/page?page=10000&size=100' >raw/page-$1.json
shift
"$@"
