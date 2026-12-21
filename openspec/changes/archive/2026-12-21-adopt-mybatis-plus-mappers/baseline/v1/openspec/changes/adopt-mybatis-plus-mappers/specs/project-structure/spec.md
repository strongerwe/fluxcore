## ADDED Requirements

### Requirement: 持久层 Mapper 使用 MyBatis-Plus

各服务的 MyBatis 持久层 Mapper SHALL 继承 BaseMapper<T>，T 是本域中映射目标表及主键的实体。常规操作优先使用内置方法及 Lambda 条件构造器，自定义 SQL 由同名 Mapper XML 管理。

#### Scenario: AC-012 生成与评审

- **WHEN** 创建或修改持久层 Mapper
- **THEN** 检查实体与表、主键策略一致，不用 DTO、Map 或无关实体作泛型，不通过注解或 Provider 编写 SQL，不重用内置语句名

#### Scenario: AC-013 自定义查询及写入

- **WHEN** 需要投影、联表、加锁、条件更新或数据库时间表达式
- **THEN** XML 的 namespace 与接口一致，语句与方法对应，参数绑定安全。查询只读所需字段，保留数据归属、状态、事务、行锁、版本条件和受影响行数检查
