# 商品中心 v1 代码评审 · 2026-12-18

**结论：建议进入验收。** 核对 [v1 确认记录](design-confirmation.md)、05568a96 至 11351320 的实现及本轮测试差异。工作文件、快照各 18 项摘要匹配，V1 迁移摘要与 M1 一致。未发现阻塞本地验收的业务缺陷。本轮补齐两处测试缺口，保持运行权限、契约及业务代码不变。

## 逐项核对

下表 M1–M4 引用[分阶段验证记录](verification.md)，M5 为本次复测。数据库测试使用真实 MySQL 和模拟授权，双入口鉴权以 M4 的真实身份验证交叉核对。

| 条件 | 主要实现与依据 | 评审结果 |
| --- | --- | --- |
| AC-001 | CatalogInput、CatalogService.saveLabel、唯一索引 | M4 同名并发为 201/409。M5 上架与停用互斥，在售引用停用被拒。 |
| AC-002 | CatalogInput.change、specKey、CatalogStore | 属性按 UTF-8 排序并编码长度，规格去重，价格只接受范围内整数分。输入测试与临时库约束通过。 |
| AC-003 | CatalogService.locked、edit、publish、finish | 按类目、品牌、商品、规格锁定，复核版本并同事务写审计。M5 同版本竞争只提交一次，M4 注入审计冲突后整款回滚。 |
| AC-004 | CatalogService.publish、edit | M5 验证无启用规格、停用品牌、关闭在线最后一款均返回 409。下架后详情 404，列表总数同步变化。 |
| AC-005 | CatalogMapper.VISIBLE、visible、publicVariants | 共用可见条件，先按款分页再取启用规格最低价。M5 同名草稿未进入总数，公开投影无库存、内部编码。 |
| AC-006 | CatalogRoute、AdminGateway、CatalogAccess | 登记 11 项后台操作与 2 项商城读取。M4 双入口只读写入 403，跨端令牌、无效凭据与伪造身份均为 401。 |
| AC-007 | CatalogController、ProductEditor、LabelPanel、PublishButton | M4 数据库不可用返回 503，丢弃创建响应体后按编码查得唯一记录，重提 409。写结果未知时先核对，不自动重发。 |
| AC-008 | ProductView、publicProducts | M3 双宽度页面检查，M4 实际键盘选款、下架后清空旧值及返回列表，见[手机提示](evidence/m4/unavailable.png)。 |
| AC-009 | User 权限扩展、CatalogAccess.Actor.recheck | M4 等锁降级两端均为 403，版本和审计不变。关闭商品配置仍保留人员权限。 |
| AC-010 | CatalogAccess.confirm、CatalogAccessTest | 校验主体及当前权限，异常拒绝写入。M4 超时分别为 1642、1630 ms，均返回 503 并回滚。 |
| AC-011 | Admin model.cents、Mall money 和 pick | 十进制拆分转分，超两位小数被拒。M4 停用橙色款后起价从 199 元变为 229 元。 |
| AC-012 | Admin session.catalogRequest、ProductEditor.check | M3 模拟 403 刷新权限并清表单。M4 真实 409 保留本地 218 元与服务端 209 元供比对。 |
| AC-013 | ProductView.load、路由监听及卸载处理 | 成功、异常和焦点恢复均复核请求序号。M4 延迟放行旧搜索响应后最新结果保持不变。 |

## 发现与处理

- R-01 已关闭。此前只有同版本通用竞争证据。新增 [priceEditAndUnpublishShareOneVersion](../../../../fluxcore-product/src/test/java/io/fluxcore/product/catalog/CatalogDatabaseTest.java)，两个操作者竞争版本 1，检查成功方与 409、状态、两款价格、公开查询及审计。首次在业务连接读取审计被拒，改由[隔离验证脚本](../../../../scripts/check-product-schema.py)核对。复测下架成功，版本 2，价格不变，审计依次为 CREATE、PUBLISH、UNPUBLISH，末次操作者为 43。测试接受任一合法胜方，本次只观察到下架获胜。
- R-02 已关闭。补充 publishingRequiresEnabledVariantsAndReferences，分别验证无启用规格及品牌已停用的草稿。两次拒绝后重新读取完整聚合，均与原值一致。

## 验收边界和回退

锁后授权复核成功到 Product 提交仍有跨库时间窗。单机 SQL 样本不能代表端到端并发性能，深分页仍需处理大量候选行。M4 的断响应测试只丢弃响应体。未测生产部署及跨机网络。库存、交易、ES 均在本期之外。

回退按[本地说明](../../../../doc/local-infrastructure.md)关闭页面和 Gateway 商品路由，停止 Product 写入，再关闭 User 商品权限，保留表和审计。M4 已验证回退。验收后新建 product-catalog 主规格并合入 admin-access 增量，本轮未归档。
