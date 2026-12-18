"""生成对照 CatalogMapper 的只读 SQL，送入隔离 MySQL 8.4 客户端执行。"""

print("USE bench; SET NAMES utf8mb4;")
visible = """
 FROM product_spu p
 JOIN category c ON c.id=p.category_id AND c.enabled=1
 JOIN brand b ON b.id=p.brand_id AND b.enabled=1
 WHERE p.status='ONLINE' AND EXISTS
 (SELECT 1 FROM product_sku k WHERE k.spu_id=p.id AND k.enabled=1)
"""
for name, search, offset in [
    ("first", "", 0), ("deep", "", 8000), ("keyword", " AND INSTR(p.name,'音箱')>0", 0)
]:
    page = f"""SELECT v.id,v.name,v.categoryName,v.brandName,MIN(s.price_cent) minPriceCent FROM (
 SELECT p.id,p.name,c.name categoryName,b.name brandName {visible} {search}
 ORDER BY p.id DESC LIMIT 20 OFFSET {offset}) v
 JOIN product_sku s ON s.spu_id=v.id AND s.enabled=1
 GROUP BY v.id,v.name,v.categoryName,v.brandName ORDER BY v.id DESC"""
    count = "SELECT COUNT(*) " + visible + search
    for kind, sql in [("count", count), ("list", page)]:
        print(f"SELECT 'PLAN {name} {kind}'; EXPLAIN ANALYZE {sql};")
        for i in range(33):
            print(sql + ";")
            print(f"""SELECT 'MEASURE {name} {kind} {i}',ROWS_EXAMINED,TIMER_WAIT/1000000000
                FROM performance_schema.events_statements_history
                WHERE THREAD_ID=PS_CURRENT_THREAD_ID() AND EVENT_NAME='statement/sql/select'
                ORDER BY EVENT_ID DESC LIMIT 1;""")
