-- 仅在隔离容器的空 bench 库执行。先在该库执行 Product V1 迁移。
USE bench;
SET SESSION cte_max_recursion_depth=10001;
CREATE TEMPORARY TABLE seq (n INT PRIMARY KEY);
INSERT INTO seq WITH RECURSIVE numbers AS
    (SELECT 1 n UNION ALL SELECT n+1 FROM numbers WHERE n < 10000)
    SELECT n FROM numbers;
INSERT INTO category(id,code,name,created_at,updated_at)
    SELECT n,CONCAT('C',n),CONCAT('类目',n),NOW(),NOW() FROM seq WHERE n<=1000;
INSERT INTO brand(id,code,name,created_at,updated_at)
    SELECT n,CONCAT('B',n),CONCAT('品牌',n),NOW(),NOW() FROM seq WHERE n<=1000;
INSERT INTO product_spu(id,code,name,category_id,brand_id,status,created_at,updated_at)
    SELECT n,CONCAT('P',n),CONCAT(IF(MOD(n,100)=1,'音箱','普通'),n),
        1+MOD(n,1000),1+MOD(n*17,1000),IF(MOD(n,10)=0,'OFFLINE','ONLINE'),NOW(),NOW()
    FROM seq;
INSERT INTO product_sku(code,spu_id,specs,spec_key,price_cent,enabled,created_at,updated_at)
    SELECT CONCAT('K',p.n,'_',k.n),p.n,JSON_OBJECT('n',CAST(k.n AS CHAR)),
        CONCAT(X'00016E',UNHEX(LPAD(HEX(LENGTH(k.n)),4,'0')),k.n),10000+k.n,k.n>1,NOW(),NOW()
    FROM seq p CROSS JOIN (SELECT 1 n UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4
        UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9 UNION ALL SELECT 10) k;
ANALYZE TABLE category,brand,product_spu,product_sku;
SELECT COUNT(*) AS products, SUM(status='ONLINE') AS visible FROM product_spu;
SELECT COUNT(*) AS skus FROM product_sku;
