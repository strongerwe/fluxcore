"""在隔离的 MySQL 8.4 临时实例中校验 Product V1 迁移，不连接项目数据库。"""

import os
from pathlib import Path
import secrets
import subprocess
import time


ROOT = Path(__file__).resolve().parents[1]
MIGRATION = ROOT / "fluxcore-product/src/main/resources/db/migration/V1__product_catalog.sql"


def verify(container):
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


def main():
    container = subprocess.check_output(
        ["docker", "run", "--rm", "-d", "--pull=never", "--network", "none",
         "--tmpfs", "/var/lib/mysql:rw,size=768m", "-e", "MYSQL_ROOT_PASSWORD", "mysql:8.4"],
        env={**os.environ, "MYSQL_ROOT_PASSWORD": secrets.token_hex(32)}, text=True,
    ).strip()
    try:
        verify(container)
    finally:
        subprocess.run(["docker", "stop", container], check=True, stdout=subprocess.DEVNULL)


if __name__ == "__main__":
    main()
