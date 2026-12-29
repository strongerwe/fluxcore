from base import *

assert sql("SELECT COUNT(*) FROM customer_account", udb) == "1"
sql(
    "INSERT INTO customer_account(login,display_name,password_hash,created_at,updated_at) "
    + " UNION ALL ".join(
        f"SELECT 'p2member{i}','P2',password_hash,NOW(),NOW() FROM customer_account WHERE login='p2member0'"
        for i in range(1, 65)
    ),
    udb,
)
sql(
    """INSERT INTO category VALUES(1,'P2','P2',1,1,NOW(),NOW());
INSERT INTO brand VALUES(1,'P2','P2',1,1,NOW(),NOW());
INSERT INTO product_spu VALUES(21,'P2','P2',1,1,'ONLINE',1,NOW(),NOW());
INSERT INTO product_sku VALUES(31,'P2',21,'{"颜色":"橙色"}','orange',22900,1,NOW(),NOW());""",
    "day3_product_test",
)
sql("INSERT INTO stock VALUES(31,21,5000,0,1,NOW())", "day3_inventory_test")
ids = [str(uuid.uuid4()) for _ in range(220)]
(m / "ids").write_text("\n".join(ids))
sql(
    "INSERT INTO campaign(id,kind,title,stage,start_at,end_at,quota,rule_version,creator_id,editor_id,created_at,updated_at,published_at,product_id,sku_id,sale_cent) VALUES "
    + ",".join(
        f"('{k}','FLASH','P2-{i}','PUBLISHED',UTC_TIMESTAMP()-INTERVAL 1 MINUTE,UTC_TIMESTAMP()+INTERVAL 2 HOUR,8,2,1,1,UTC_TIMESTAMP(),UTC_TIMESTAMP(),UTC_TIMESTAMP(),21,31,15900)"
        for i, k in enumerate(ids)
    ),
    mk,
)
print(sql("select count(*) from customer_account", udb))
