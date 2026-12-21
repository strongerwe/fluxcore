# MyBatis-Plus Mapper 约定 v1

参考 fdps-system 的 SysUserInfoMapper、SysUserInfo 实体与 SysUserInfoGatewayImpl，使用当前 BOM 的 MyBatis-Plus 3.5.16。沿用各服务已有扫描和事务，不引入其他工程的父 POM、Gateway 层或额外插件。防复发清单中 BUG-006 适用于新增的 Java 重写方法。

## AC-012 表与实体

每个表使用本域持久化实体，显式标注表名、主键及生成策略。账号、商品使用自增主键，库存使用传入的 sku_id。员工凭据查询只选择必要字段，默认查询排除密码散列。实体不直接对外返回。常规按主键查询、计数、存在性判断优先使用 BaseMapper 及 Lambda 条件。禁止无实际映射的泛型占位或与内置语句重名。

## AC-013 SQL 与验证

自定义 SQL 使用 src/main/resources/mapper 下同名 XML，按接口全名设置 namespace。投影明确列顺序或结果映射，使用绑定变量。数据库 UTC 时间、版本递增、FOR UPDATE、分页及商品可见性条件必须保留。评审核对 XML 装载、内置语句注入、敏感字段及受影响行数。按改动范围执行静态检查、模块构建和隔离库回归，记录未验证项。

不涉及前端、外部 API、消息、权限策略或表结构。回滚时一并恢复对应 Mapper、调用点与映射文件，无需回滚数据。

## 存量核对与迁移边界

基线 8ac20e80。合计 29 处 SQL 注解。以下为迁移时的检查依据。

| Mapper | 注解数 | 主表 | 需要保持的行为 |
| --- | ---: | --- | --- |
| StaffMapper | 9 | staff_account | 登录名过滤、行锁顺序、会话撤销与审计同事务。自定义 insert、update 须更名，避免覆盖通用语句 |
| StaffCredentialMapper | 3 | staff_account | 与人员管理共用表实体，凭据与列表查询继续隔离，校验启用状态及会话版本 |
| CustomerMapper | 3 | customer_account | 注册使用数据库 UTC 时间，凭据查询与本人资料投影分离 |
| CatalogMapper | 10 | product_spu | 管理端锁定商品与规格，商城按款分页后取启用规格最低价，保留类目、品牌及上下架过滤 |
| StockMapper | 4 | stock | 普通读取与加锁读取分开，更新同时校验商品、版本及预占上下界 |
