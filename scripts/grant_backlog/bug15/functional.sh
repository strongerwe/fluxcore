#!/bin/bash
# 在独立源码副本执行，不复用已有库或日常配置。
set -euo pipefail
umask 077
test ! -L .fluxcore
dir=$(cd "$(dirname "$0")" && pwd)
lab=.fluxcore/sku15-$(date +%Y%m%d%H%M%S)
mkdir "$lab"
git archive HEAD pom.xml adapters 'fluxcore-*' scripts/CheckJavaBraces.java scripts/CheckJavaOverrides.java | tar -x -C "$lab"
cd "$lab"
patch -p1 -F 0 <"$dir/functional.patch"
[[ $(docker context inspect --format '{{.Endpoints.docker.Host}}') == unix://* ]]
[[ -z ${DOCKER_HOST:-} ]]
export MYSQL_ROOT_PASSWORD=$(openssl rand -hex 24)
cid=$(docker run -d --pull never --name "fluxcore-${lab##*/}" -p 127.0.0.1::3306 -e MYSQL_ROOT_PASSWORD mysql:8.4)
echo "$cid" >container
trap 'docker stop "$cid" >/dev/null' EXIT
root_sql() {
    docker exec -i "$cid" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql --default-character-set=utf8mb4 -uroot "$@"' sh "$@"
}
for attempt in {1..60}; do
    if echo 'SELECT 1' | root_sql -h127.0.0.1 >/dev/null 2>&1; then break; fi
    sleep 1
done
addr=$(docker port "$cid" 3306/tcp)
[[ $addr =~ ^127\.0\.0\.1:[0-9]+$ ]]
export SKU_VARIANT=B SKU_TIMING=on SKU_LAB_KEY=$(openssl rand -hex 32) SKU_EVIDENCE="$PWD"
for svc in order inventory product; do
    case "$svc" in
        product) db=catalog_service_test ;;
        inventory) db=inventory_service_test ;;
        order) db=day3_order_test2 ;;
    esac
    pw=$(openssl rand -hex 24)
    echo "CREATE DATABASE $db; CREATE USER '${svc}_test'@'%' IDENTIFIED BY '$pw'; GRANT SELECT,INSERT,UPDATE,DELETE ON $db.* TO '${svc}_test'@'%';" | root_sql
    for sql in fluxcore-"$svc"/src/main/resources/db/migration/V*.sql; do root_sql "$db" <"$sql"; done
    printf 'spring.datasource.url=jdbc:mysql://%s/%s?sslMode=REQUIRED&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true\nspring.datasource.username=%s_test\nspring.datasource.password=%s\n' "$addr" "$db" "$svc" "$pw" >"$svc.properties"
done
unset MYSQL_ROOT_PASSWORD pw
export FLUXCORE_ORDER_SETTINGS="$PWD/order.properties" FLUXCORE_ORDER_TEST=isolated
export FLUXCORE_PRODUCT_SETTINGS="$PWD/product.properties" FLUXCORE_PRODUCT_TEST=isolated
export FLUXCORE_INVENTORY_SETTINGS="$PWD/inventory.properties" FLUXCORE_ISOLATED_INVENTORY=true
mvn -o -pl fluxcore-order -am test >order.log 2>&1
mvn -o -pl fluxcore-product,fluxcore-inventory -am test >other.log 2>&1
mvn -o -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt >compile.log 2>&1
sources=( $(find fluxcore-*/src adapters scripts -name '*.java') )
java scripts/CheckJavaBraces.java "${sources[@]}"
java scripts/CheckJavaOverrides.java "${sources[@]}"
