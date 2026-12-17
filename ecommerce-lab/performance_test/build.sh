#!/bin/bash
set -eu
work=$(mktemp -d)
python3 prepare.py "$work"
mvncmd=$(command -v mvn || echo '/Applications/IntelliJ IDEA.app/Contents/plugins/maven-plugin/lib/maven3/bin/mvn')
"$mvncmd" -o -f "$work/pom.xml" -pl catalog-service -am package >raw/build.log 2>&1
echo "$work/catalog-service/target/catalog-service.jar" >raw/jar.path
