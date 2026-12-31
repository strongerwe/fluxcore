## ADDED Requirements

### Requirement: 已扣减订单整单回补

Inventory SHALL 按原确认预占明细一次性回补可售实物，保持原预占终态与预占数量。

#### Scenario: AC-2013 多规格回补
- **WHEN** 确认扣减的两个 SKU 分别为 1 件和 2 件，退款后收到相同回补命令两次
- **THEN** 实物仅分别增加 1 和 2，原预占保持 CONFIRMED，每个 SKU 仅有一笔回补流水

#### Scenario: AC-2014 拒绝部分入库
- **WHEN** 任一明细不符、库存超限、缺少扣减证据或最后一条流水落库失败
- **THEN** 无部分回补，业务冲突进入核对，瞬时异常回滚并有界重试
