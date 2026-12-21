# FluxCore OpenSpec 工作流说明

本文面向在 FluxCore 中提出需求、评审设计和实施变更的开发者。项目使用 `fluxcore-java` 工作流，交付物以中文编写。**先评审规格和设计，明确确认版本后再拆任务。任务通过验证后才能勾选，验收通过后再归档。**

## 1. 从一条需求开始

以下用首个计划变更 `initialize-project` 演示。每行是一个阶段的对话示例，按实际进展分次发送。示例本身不代表设计已获确认。

| 阶段 | 在 Agent 对话中输入 | 预期结果 |
| --- | --- | --- |
| 查现状 | `spec list` | 列出在途变更。已有同名变更时接续处理。 |
| 提需求 | `spec new initialize-project` | 根据路线图起草提案、规格和设计，列出待决问题，停在确认前。 |
| 评审 | `spec review initialize-project` | 检查范围、版本依据、风险、可验收性和缺失信息。 |
| 要求修订 | 请复用现有 Compose，补充健康检查失败时的诊断步骤。 | 更新受影响材料并展示差异，等待再次审阅。 |
| 确认设计 | 我确认刚才展示的 initialize-project 规格与设计，请记录版本并生成任务，暂不编码。 | 保存确认依据和基线，生成任务清单。 |
| 实施 | `spec apply initialize-project` | 核对确认版，按依赖顺序实施并记录验证结果。 |
| 验收 | `spec verify initialize-project` | 对照每个验收场景列出证据、缺口及评审结论。 |
| 归档 | `spec archive initialize-project` | 验收通过后同步主规格并归档，汇报遗留事项。 |

本例只涉及 Maven 多模块骨架、健康检查、公共基础和本地开发环境。先核对已有 [Compose 配置](../compose.yaml) 和[基础环境手册](local-infrastructure.md)，记录依赖版本依据与最小构建结果。订单、库存和支付的业务逻辑留给后续变更。

### 涉及前端业务时一起评审

在首次评审前交付完整的用户路径。以商品上架为例，先展示后台编辑和发布，再展示商城列表和详情，说明发布失败、撤权、下架后各页如何响应。对照每个页面动作核对所需的 API、权限、存储和验收场景。若只涉及一端，说明另一端为何无需变更。

使用 design.md 汇总本版范围和待决问题，将前端方案、示意图或原型、接口契约以及适用的数据设计一并呈现。确认后记录同一版材料，随后拆任务。无需按端分别批准。变更范围发生变化时，集中展示差异及受影响场景。本约定沿用现有确认节点，纯后端变更不要求额外附件。

## 2. 工作流与产物

每个变更使用独立目录 `openspec/changes/<change>/`。下图中实线表示执行顺序，虚线表示按需补充的材料。

```mermaid
flowchart TD
    P[提案 proposal] --> S[增量规格 specs]
    P --> D[开发设计 design]
    D -.涉及前端业务.-> UI[各端页面与接口契约]
    UI -.纳入核对.-> C
    D -.涉及数据变更.-> DB[数据库设计与 SQL]
    S --> C{当前版本已明确确认？}
    D --> C
    DB -.纳入核对.-> C
    C -->|待确认| W[展示待审文件与问题，等待答复]
    W --> C
    C -->|已确认| B[记录确认版本与依据]
    B --> T[拆分任务 tasks]
    T --> A[实施与验证]
    A --> R{验收与评审通过？}
    R -->|需修复| F[补充修复、回归与复审任务]
    F --> A
    R -->|通过| X[同步主规格并归档]
```

| 变更目录中的文件 | 编写与检查要点 |
| --- | --- |
| [proposal.md](../openspec/schemas/fluxcore-java/templates/proposal.md) | 写清需求来源、现状、目标、非目标、新增或修改的能力及影响范围。 |
| [specs/能力名/spec.md](../openspec/schemas/fluxcore-java/templates/spec.md) | 每个能力一份增量规格。新增能力以小写短横线命名，修改能力沿用主规格名称。 |
| [design.md](../openspec/schemas/fluxcore-java/templates/design.md) | 说明方案取舍、模块边界、接口与事件、失败处理、验证、回滚和待确认事项。 |
| [frontend-design.md](../openspec/schemas/fluxcore-java/templates/frontend-design.md) | 涉及前端业务时生成。按端列出页面、示意、交互、权限、API、异常状态及验收。由 design.md 引用并纳入同版基线。 |
| [database-design.md](../openspec/schemas/fluxcore-java/templates/database-design.md) | 涉及表、索引、约束或迁移时按需生成，由设计引用。核对 MySQL 8.4、SQL、执行计划和数据恢复方式。 |
| [design-confirmation.md](../openspec/schemas/fluxcore-java/templates/design-confirmation.md) | 仅在明确批准后记录确认依据、范围、文件版本、受影响场景和未验证项。 |
| [tasks.md](../openspec/schemas/fluxcore-java/templates/tasks.md) | 按依赖拆分，逐项写明模块、验收编号、验证方式和预期结果。 |
| `review.md`、`review-v2.md` 等 | 按轮次保留评审报告，复用原问题编号，跟踪修复、回归和复审结果。 |

表中链接指向模板。数据库设计是开发设计的按需附件。OpenSpec 直接跟踪提案、规格、设计、确认记录与任务清单这五类产物。

## 3. 如何确认、修订与恢复

1. **交付设计。** 提案完成后，规格和开发设计可并行编写。交付前核对两者的验收编号，列出待审路径和影响实施范围的未决问题。请求生成或评审设计不代表批准。
2. **保留确认版本。** 能从 Git 还原原文时，记录提交号和路径。尚未提交的材料按原相对路径保存在当前变更的 `baseline/v1/`，包括适用的前端设计、示意图、各端 API 契约、数据库设计和 SQL。不要用空确认文件提前解锁任务。
3. **恢复或修改。** 生成任务、开始实施、恢复工作前都要与确认版比较。内容变化时先列明差异和受影响的验收场景，重新确认后保存 `baseline/v2/` 等新版本。保留人工修订及有效勾选，重新验证受影响的完成项。
4. **同步外部副本。** 如果另有需求目录下的任务清单，以上次发布的 `baseline/tasks-published.md` 为基准比较双方改动，澄清冲突后同步。没有独立副本时直接维护 `tasks.md`。

OpenSpec 根据产物是否存在判断依赖状态。即使 CLI 显示可实施，Agent 仍需核对实际确认依据和当前文件内容。

## 4. 从验收场景追踪到测试

AC 是验收标准编号，在同一变更内保持唯一。下面是健康检查的示例，具体路径和返回值以评审后的规格为准。

```markdown
## ADDED Requirements

### Requirement: 服务健康检查

服务 SHALL 提供可查询的健康状态。

#### Scenario: AC-001 服务就绪

- **GIVEN** 服务已启动且必要依赖可用
- **WHEN** 请求 GET /actuator/health
- **THEN** HTTP 状态码为 200，响应中的 status 为 UP
```

在设计的验收表、任务、测试记录和评审中沿用 `AC-001`。任务格式示例：

```markdown
## 1. 健康检查

- [ ] 1.1 [示例服务] [AC-001] 配置健康端点并验证服务可以启动。
- [ ] 1.2 [示例服务] [AC-001] 请求健康端点，断言 HTTP 200 和 UP，记录测试结果。
```

实施时记录实际命令、环境、用例数、失败项和证据位置。Maven 使用 JDK 25。中间件使用替代环境时注明差异。构建成功只覆盖实际运行过的检查，未测试的场景保持待验证。

## 5. 终端命令速查

在仓库根目录执行。对话里的 `spec new` 等指令由 Agent 处理，终端中的 `openspec new change` 只创建变更目录与元数据。以下命令按需选用。

```sh
# 查看项目工作流、已有规格和在途变更
openspec schemas
openspec schema validate fluxcore-java
openspec list --specs
openspec list

# 仅当尚无同名变更且需要开始规划时执行
openspec new change initialize-project --schema fluxcore-java

# 查看依赖状态及各阶段的编写指引
openspec status --change initialize-project
openspec instructions proposal --change initialize-project
openspec instructions specs --change initialize-project
openspec instructions design --change initialize-project
openspec instructions design-confirmation --change initialize-project
openspec instructions tasks --change initialize-project
openspec instructions apply --change initialize-project

# 校验变更结构与规格格式，业务验收另行核对
openspec validate initialize-project --strict
```

### 归档前检查

- [ ] 规格、设计、适用的 SQL 与确认版本一致。
- [ ] 每个 AC 有对应验证结果，任务状态与实际证据一致。
- [ ] Java 改动已通过[控制语句检查](#java-控制语句检查)，嵌套分支与循环范围已经核对。
- [ ] 最近一次评审已覆盖实际差异，阻塞问题已解决，遗留风险已说明。
- [ ] 确认增量规格与 `openspec/specs/` 的同步范围，避免重复应用变更。

验收通过后执行 `openspec archive initialize-project`，核对主规格和 `openspec/changes/archive/` 下的归档结果。归档不自动提交或推送。需要保存到 Git 时，在对话中分别使用 `commit`、`push`，或使用 `cp` 连续执行两步。

## 6. 相关约定

- [项目上下文与产物规则](../openspec/config.yaml)和[工作流依赖定义](../openspec/schemas/fluxcore-java/schema.yaml)
- [Agent 协作约束](../AGENTS.md)和[操作快捷指令](Fluxcore-Agent操作快捷指令.md)
- [架构设计](../ARCHITECTURE.md)和[项目路线图](../ROADMAP.md)

## Java 控制语句检查

所有 Java 源码（含测试）统一给 `if`、`else if`、`else`、普通和增强 `for` 加大括号。即使分支只有一句 `return`、`throw` 或 `continue`，也要换行缩进。空语句写成显式空块。

```java
for (var item : items) {
    if (item == null) {
        continue;
    } else if (item.isReady()) {
        submit(item);
    } else {
        defer(item);
    }
}
```

使用 JDK 25 在仓库根目录执行 `java scripts/CheckJavaBraces.java`。检查器解析 Git 管理和未忽略的新 Java 文件，输出文件、行号和语句类型。发现遗漏时返回非零退出码，不会改写源码。检查独立于 Maven，在交付前与构建一起执行。

## Java 重写方法检查

生成代码时，显式实现接口方法或重写父类方法均要在声明上方单独一行添加 `@Override`。例如实现 `AutoCloseable` 的类需要标注 `close()`。重载的 `close(boolean force)` 只有在它也实现或重写了对应签名时才标注。遇到编译错误先检查父类型、参数和返回值。

在仓库根目录使用 JDK 25 依次执行，前一步失败时停止，避免使用旧类路径。

```sh
mvn -q test-compile dependency:build-classpath -Dmdep.outputFile=target/override-classpath.txt &&
java scripts/CheckJavaOverrides.java
```

检查器读取各模块 target 下的依赖路径，用编译器分析 Git 管理及未忽略的新 Java 源文件，覆盖生产、测试、适配器和工具。缺失时报告文件、行号及方法，源码无法解析或存在遗漏均返回非零。可追加源文件路径做独立样例验证。评审记录全仓结果及 Maven 验证结果，检查器不改写源码。

## MyBatis-Plus Mapper 检查

参考 fdps-system 的实体、Mapper 和 Lambda 查询方式。FluxCore 沿用服务内的包结构、事务边界与扫描配置。以下示例假设实体 `StockEntity` 已用 `@TableName("stock")` 和 `@TableId(value = "sku_id", type = IdType.INPUT)` 映射库存表。

```java
@Mapper
public interface StockMapper extends BaseMapper<StockEntity> {
    StockEntity lockBySkuId(@Param("skuId") long skuId);
}
```

- **先对照 DDL**。自增键使用 `IdType.AUTO`，业务传入的主键使用 `IdType.INPUT`。确认字段类型、空值、列名及时间精度。表实体留在所属服务，联表结果、对外 DTO 和鉴权投影独立定义。
- **先查内置能力**。例如普通主键读取使用 `selectById(skuId)`，条件查询优先 `Wrappers.<StockEntity>lambdaQuery()`。账号默认查询排除密码散列，认证查询显式选择必要列。避免为复用通用方法而丢失状态、数据归属或版本限制。
- **自定义 SQL 放 XML**。例如将加锁读取写入 `src/main/resources/mapper/StockMapper.xml`，在原事务中执行。namespace 等于接口全限定名，语句 id 对应唯一方法名，禁止重载或复用内置的 insert、update 等名称。使用 `#{skuId}` 绑定参数，不拼接客户端输入。接口不使用 `@Select`、`@Insert`、`@Update`、`@Delete` 及对应 Provider。纯内置操作无需空 XML。
- **验证实际装载**。检查打包资源、Mapper 扫描和语句注册，至少执行一个内置方法及每类自定义语句。用隔离库回归空结果、分页、字段投影、越权、版本冲突及事务回滚等适用场景。写入核对受影响行数。记录实际验证范围，编译通过不能代替数据库验证。
