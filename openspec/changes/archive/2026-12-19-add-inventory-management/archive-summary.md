# 库存中心 v1 验收归档

2026-12-19 用户验收通过，BUG-004 关闭。[任务](tasks.md) 11/11 完成，[评审](review.md)覆盖 AC-001 至 AC-012，[入口复审](review-v2.md)与[导航评审](../2026-12-19-group-admin-navigation/review.md)覆盖工作台与业务导航。

[库存规格](../../../specs/inventory-management/spec.md)新增 3 条需求、10 个场景。[后台授权](../../../specs/admin-access/spec.md)新增 1 条需求、2 个场景。Admin 和 Mall 接口契约随变更保留。

依据[验证记录](verification.md)，库存模块 14 项通过，关联构建中 6 项 User 条件用例未启用。隔离库验证并发预占、终态竞争、回滚与 Outbox 落库。尚未接入真实订单、支付及消息投递。最后一次商城回归使用单规格商品，未做真机测试。

回退归档仅需撤销归档文档提交，保留库存数据和事件。确认快照和校验清单沿用归档前的路径。
