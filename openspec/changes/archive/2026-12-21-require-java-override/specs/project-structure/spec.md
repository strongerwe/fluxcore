## ADDED Requirements

### Requirement: Java 重写方法显式标注

生产、测试、适配器和工具中的 Java 源码 SHALL 对显式重写父类方法或实现接口方法的声明添加 @Override。

#### Scenario: AC-010 全仓修复

- **WHEN** 检查 ReliableChannel.close()、其他接口实现、父类重写和匿名类
- **THEN** 漏标报告文件和行号，补齐后无遗漏，原有方法体与签名保持不变

#### Scenario: AC-011 防止误标

- **WHEN** 检查重载、静态方法、普通方法、已标注方法或无法解析的源码
- **THEN** 不要求重复标注或误标，无从解析时检查失败，生成和评审规则均包含此项
