## Why

BUG-006 来自用户的 IDEA 截图。ReliableChannel 实现 AutoCloseable，close() 缺少 @Override，普通编译允许遗漏，接口变化时可能静默成为普通方法。

## What Changes

补齐全仓 Java 手写重写方法的注解，将检查纳入生成及评审规则。仅改标注，保持签名、业务逻辑和依赖不变，无破坏性变更。

## Capabilities

### Modified Capabilities

- project-structure 增加重写标注及正反例检查。

## Impact

覆盖服务、公共模块、适配器、测试和工具。无接口、页面或数据迁移。以语义检查、差异复核和 Maven 验证为准。
