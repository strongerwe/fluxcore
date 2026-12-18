"""在隔离的 MySQL 8.4 临时实例中校验 Product V1 迁移，不连接项目数据库。"""

import argparse
import os
import tempfile
from pathlib import Path
import secrets
import subprocess
import time


ROOT = Path(__file__).resolve().parents[1]
MIGRATION = ROOT / "fluxcore-product/src/main/resources/db/migration/V1__product_catalog.sql"


def verify(container, service):
    def query(sql, error=None):
        result = subprocess.run(
            ["docker", "exec", "-i", container, "sh", "-c",
             'export MYSQL_PWD="$MYSQL_ROOT_PASSWORD"; exec mysql -uroot -NB'],
            input=sql + "\n", capture_output=True, text=True, timeout=15,
        )
        if error is not None:
            if result.returncode == 0 or f"ERROR {error} " not in result.stderr:
                raise RuntimeError(f"Expected MySQL error {error} for {sql[:100]}: {result.stderr}")
        elif result.returncode:
            raise RuntimeError(result.stderr)
        return result.stdout.strip()

    # 初始化期间临时 mysqld 仅监听 socket，等待正式进程启动。
    for _ in range(90):
        ready = subprocess.run(
            ["docker", "exec", container, "sh", "-c",
             'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -h127.0.0.1 -uroot -e "SELECT 1"'],
            capture_output=True, timeout=10,
        )
        if ready.returncode == 0:
            break
        time.sleep(1)
    else:
        raise TimeoutError("Temporary MySQL did not start")

    use = "USE catalog_check;\n"
    ddl = MIGRATION.read_text(encoding="utf-8")
    query("CREATE DATABASE catalog_check;\n" + use + ddl)
    audit = """INSERT INTO product_audit
        (target_type,target_id,actor_id,action,trace_id,changes,version,created_at)
        VALUES ('SPU',1,1,'CREATE','m1','{}',0,NOW());"""
    sku = """INSERT INTO product_sku(code,spu_id,specs,spec_key,price_cent,created_at,updated_at)
        VALUES ('S1-A',1,'{}',X'',1,NOW(),NOW());"""
    initial = query(use + """
        INSERT INTO category(code,name,created_at,updated_at) VALUES ('C1','Audio',NOW(),NOW());
        INSERT INTO brand(code,name,created_at,updated_at) VALUES ('B1','Sound',NOW(),NOW());
        INSERT INTO product_spu(code,name,category_id,brand_id,created_at,updated_at)
            VALUES ('S1','Speaker',1,1,NOW(),NOW());
        """ + sku + audit + """
        UPDATE product_sku SET price_cent=999999999 WHERE id=1;
        SELECT version,status FROM product_spu;
        """)
    if initial != "0\tDRAFT":
        raise RuntimeError(f"Unexpected draft defaults: {initial}")

    cases = [
        (1062, "INSERT INTO category(code,name,created_at,updated_at) VALUES ('C2','audio',NOW(),NOW())"),
        (1062, sku.replace("S1-A", "S1-B")),
        (1062, audit),
        (1452, "UPDATE product_spu SET brand_id=100"),
        (1451, "DELETE FROM category WHERE id=1"),
    ]
    cases.extend((3819, "UPDATE " + change) for change in [
        "category SET code='ab'",
        "category SET enabled=2",
        "brand SET version=-1",
        "product_spu SET version=9007199254740992",
        "product_spu SET status='online'",
        "product_sku SET price_cent=0",
        "product_sku SET price_cent=1000000000",
        "product_sku SET specs='[]'",
        "product_audit SET action='SAVE'",
    ])
    for error, statement in cases:
        query(use + statement, error)
    query(use + ddl, 1050)
    print(f"Product V1 passed: draft defaults, price bounds, {len(cases)} rejections, duplicate DDL")

    if service:
        check_service(container, query, ddl)


def check_service(container, query, ddl):
    """使用独立的非管理账号，限定 JDBC 连接到本次临时容器。"""
    name = "catalog_service_test"
    password = secrets.token_hex(32)
    query(f"CREATE DATABASE {name};\nUSE {name};\n" + ddl)
    query(f"CREATE USER 'catalog_test'@'%' IDENTIFIED BY '{password}';")
    for table, columns in {
        "category": "name,enabled,version,updated_at",
        "brand": "name,enabled,version,updated_at",
        "product_spu": "name,category_id,brand_id,status,version,updated_at",
        "product_sku": "price_cent,enabled,updated_at",
        "product_audit": None,
    }.items():
        insert = query("SELECT GROUP_CONCAT(column_name ORDER BY ordinal_position) "
                       "FROM information_schema.columns "
                       f"WHERE table_schema='{name}' AND table_name='{table}' AND column_name<>'id';")
        rights = f"INSERT ({insert})"
        if columns:
            rights += f", SELECT, UPDATE ({columns})"
        query(f"GRANT {rights} ON {name}.{table} TO 'catalog_test'@'%';")
    address = subprocess.check_output(["docker", "port", container, "3306/tcp"], text=True).strip()
    host, port = address.split(":")
    if host != "127.0.0.1" or not port.isdigit():
        raise RuntimeError("Unexpected Docker binding")
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / "test.properties"
        path.write_text(f"spring.datasource.url=jdbc:mysql://{address}/{name}?sslMode=REQUIRED"
                        "&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true\n"
                        f"spring.datasource.username=catalog_test\nspring.datasource.password={password}\n")
        env = {k: v for k, v in os.environ.items() if not k.startswith("SPRING_")}
        env.update(FLUXCORE_PRODUCT_TEST="isolated", FLUXCORE_PRODUCT_SETTINGS=str(path))
        subprocess.run(["mvn", "-o", "-pl", "fluxcore-product", "-am",
                        "-Dtest=CatalogDatabaseTest", "-Dsurefire.failIfNoSpecifiedTests=false",
                        "test"], cwd=ROOT, env=env, check=True)
    # 用隔离实例的管理连接核对竞争结果，业务账号仍只有追加审计权限。
    result = query(f"""USE {name};
        SELECT p.status, GROUP_CONCAT(CONCAT(a.version, ':', a.action, ':', a.actor_id)
                                      ORDER BY a.version)
        FROM product_spu p JOIN product_audit a ON a.target_type='SPU' AND a.target_id=p.id
        WHERE p.code='S5' GROUP BY p.id,p.status;""")
    if result not in (
        "ONLINE\t0:CREATE:42,1:PUBLISH:42,2:EDIT:42",
        "OFFLINE\t0:CREATE:42,1:PUBLISH:42,2:UNPUBLISH:43",
    ):
        raise RuntimeError(f"Unexpected price edit / unpublish audit: {result}")
    print("Race audit passed:", result)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--service", action="store_true", help="同时通过 MockMvc 验证服务和真实 MySQL 事务")
    args = parser.parse_args()
    network = ["-p", "127.0.0.1::3306"] if args.service else ["--network", "none"]
    container = subprocess.check_output(
        ["docker", "run", "--rm", "-d", "--pull=never", *network,
         "--tmpfs", "/var/lib/mysql:rw,size=768m", "-e", "MYSQL_ROOT_PASSWORD", "mysql:8.4"],
        env={**os.environ, "MYSQL_ROOT_PASSWORD": secrets.token_hex(32)}, text=True,
    ).strip()
    try:
        verify(container, args.service)
    finally:
        subprocess.run(["docker", "stop", container], check=True, stdout=subprocess.DEVNULL)


if __name__ == "__main__":
    main()
