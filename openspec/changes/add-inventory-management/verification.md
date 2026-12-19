# 库存中心 v1 验证

2026-12-19，JDK 25.0.2、Maven 3.9.9。单独的回环 MySQL 8.4.13 容器执行 V1__inventory.sql 建立 7 表。设置 FLUXCORE_ISOLATED_INVENTORY=true，FLUXCORE_INVENTORY_SETTINGS 仅指向隔离实例的私有配置，执行 mvn -o -pl fluxcore-inventory -am test。首次时间函数被注释模板替换导致语法错误，修复生产 SQL 与测试夹具后 6/6 事务用例通过，共享模块 4/4。覆盖 AC-001 至 007 的事务部分，含 100 单争 1 件仅 1 单成功、终态竞争、Outbox 唯一键故障回滚。故障夹具在隔离库留下独立 DEAD 事件，不可用于发布。
