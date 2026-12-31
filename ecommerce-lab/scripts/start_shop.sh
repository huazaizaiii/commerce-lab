#!/bin/sh
# Launch the disposable shop from a fresh checkout. Do not touch running Docker stacks.
set -eu
cd "$(dirname "$0")/.."
bundled="/Applications/IntelliJ IDEA.app/Contents/plugins/maven-plugin/lib/maven3/bin/mvn"
if command -v mvn >/dev/null 2>&1; then
    maven=mvn
elif [ -x "$bundled" ]; then
    maven=$bundled
else
    echo "需要 Maven 3.9+ 和 JDK 21+" >&2
    exit 1
fi
"$maven" -q -DskipTests package
if [ ! -f ../ecommerce-web/node_modules/vite/bin/vite.js ]; then
    (cd ../ecommerce-web && npm ci)
fi
exec python3 -B scripts/shop_demo.py
