# 工具链与转换边界

| 项目 | 固定版本或检验结果 |
| --- | --- |
| IBM CICS GENAPP | `f6f3f4b2580d31b7d8dcc31ce3e3676f4cceaaaa`，与 clone 的远端 HEAD 核对 |
| cobol2java | `710e839050ab9c5ea2a78c509e7a3e988eb7b879`，sppframe `595f8e70afe21143958e74df5e2a6f419316cd28`。从 Git 对象导出后在独立 scratch 构建。实测 JAR SHA-256 `4cd8c9ad308befd8af3c9d63e4f46f7c22e450d111e85b396f4cabe7b9e27ad0`。 |
| JDK | Eclipse Temurin 25.0.5.1+2 |
| Basic CLI | 本轮从 `051f15fbba42f18ef58dc5f483037ef42b12ac7d` 构建。实测 SHA-256 `dbfaad3303aa7b577d230c345cc5c0648aee7295534818410750db8ddfcdd5c7`。上一轮 CLI SHA-256 为 `ae7e00d52560c50d6525e959ad32d4ea2b17466040c22417f9511a80e66a8118`。 |
| 嵌入数据库 | H2 2.2.224，`MODE=LEGACY` 使 identity 行为可由 `SCOPE_IDENTITY()` 读取，JAR SHA-256 `b9d8f19358ada82a4f6eb5b174c6cfe320a375b5a9cb5a4fe456d623e6e55497`。 |
| Leadkit | `e23205239c5a6f85218dd1255255b6130a916b02`，从指定主 checkout 调用。 |
| Qwen | 系统 Ollama `qwen3-coder-spp-c:latest`，digest `27680c3ecdd95f3949cdb11e52826fc1023d902ce7d0d4bc8a9cffcb2be79d3b`。温度 0。Ollama 报告模型 19,445,013,544 bytes 全部驻留 GPU。 |
| APP | 原有 flow 和两个前台的四个 flow 均运行 `leadkit app`，通过各轮 Basic CLI 检查，0 个 accepted holes、0 个 rejected holes。使用一个共享 testing deployment。运行时 H2 表、查询和 VSAM 编解码由 Java APP 适配器提供。 |
| Native tests | 在手写差分用例前对九个既有入口以及 `LGTESTC1`、`LGTESTP1` 运行 `leadkit tests`。工具报告缺少 native binding 或 difftest descriptor，未生成 `.spptest`。 |
| Fakes | `leadkit fake-skeleton LGICUS01 LGSTSQ --fill` 因本地 package 路径而停止。添加工具期待的 roots 布局后，仍无法解析两个嵌套诊断 linkage 类型，未生成可填充 skeleton。 |
| Harvest | 交付位于本地 `feat/pilot`。Master 合入后再对 APP 和 fake 执行 harvest。 |

## Oracle 差分观察点

- 每个用例从独立 H2 schema 开始，并分别执行 compiled oracle 和 Basic SDK 服务。对比 32,500-byte COMMAREA backing image、CICS abend code、四张业务表和两张 VSAM 镜像表的有序行。VSAM 行保存原始 225-byte 和 64-byte 数据。生命周期在同一独立数据库连续执行八步，后一步从前一步的 COMMAREA 接收实际生成的 ID 和 revision。
- 本地定长字段使用 ASCII 数字和字符。合成尾部字节用于检查无关区域是否维持原样。业务数据与状态全部来自公开样例约定。覆盖范围为本地模拟的单事务 COMMAREA 与 H2 语义，z/OS EBCDIC 字节、CICS region 调度、真实 Db2 锁行为及性能留待目标环境验证。
- 22 个业务、Db2、VSAM 或前台模块生成 Java 并联编运行。转换副本适配了 CICS 关键字大小写、显式入口 paragraph、`PROCESS SQL`、host indicator 简短拼写、identity 查询和单视图形式的 motor join。同一 policy module 的其他险种分支留待验证。
- CICS linkage 的实际长度由 harness 注入。返回从当前程序展开到其 LINK caller。VSAM 的 KSDS 操作落到同一 H2 transaction，支持查找、写入、改写和删除。Named counter 模拟未配置 pool，客户新增走 Db2 identity fallback。
- `LGSTSQ` 的转换在 `No unique CICS local DATA identity`（`FILLER-X`）处停止。薄 stub 只消费诊断 LINK。所有 oracle 业务调用使用转换后的 Java。诊断路径的 `PIC +9(5)` SQLCODE 文本临时归零，CSMT 和 GENAERRS 消息、日期时间渲染、终端 SEND TEXT 保留为上游行为记录。
- 生成 Java 的修补只作用于 NVMe scratch。修补包括 COMMAREA host overlay、共享 copybook 绑定、H2 timestamp 和错误码适配、cursor 锁定与回填。S++ 的 revision 由持久化适配器提供，premium、payment 和 claim 相关字段没有引入 quantum transfers。 [源码适配](../tools/prepare-oracle.py) · [生成 Java 修补](../tools/patch-generated-oracle.py)

用新固定版本重新生成 oracle 后，原有 224 个独立用例和 8 步生命周期的七份 JSON 报告均通过逐字节 `cmp`。客户更新使用相同观察契约，补齐 SQL UPDATE 零行的 Db2 +100，绑定九个 contact host overlay 和 KSDSCUST 225-byte REWRITE。客户更新的 SQL/CICS 诊断文本沿用诊断路径边界。

客户前台复从同一固定 Git 对象构建了 converter，实测 JAR SHA-256 为 `fb35e8a209e4779d6363f1352d01358c9ffde948519fb2fc58d0f2a1526b5ee8`。先为 trace 提供隔离的公开 copybook，再由 BMS 生成 symbolic map 给 converter 使用。Oracle patch 将生成的两个 RECEIVE 接到输入、将业务 SEND 接到响应，并修复 group INSPECT 和伪会话 RETURN 的展开。CICS grammar 无法解析 READQ `NEXT` 和 WRITEQ `NOSUSPEND`。隔离 oracle 以显式 ITEM 递增运行相同循环，单连接顺序模拟 GENACNTL。六条业务消息字面值在 APP locale resource 中保留，屏幕属性、终端 AID、MAPFAIL、会话控制及并发排队时序在测试范围之外。新增 42 例零差异，既有 312 例和 8 步的 JSON 复跑均与提交证据逐字节一致。

Motor 前台沿用该 converter 和 headless symbolic map。Oracle 保留原程序的分支、两次 RECEIVE、重复删除 SEND 和连到真实后端的 LINK。生成 Java 对八字符 engine capacity 的 MOVE 需要按 numeric receiving 规则保留低四位。Motor 的查询无数据、客户缺失、新增／更新／删除成功、新增／更新／删除失败和无效选项共九种业务文本来自 APP locale resource。Terminal AID、MAPFAIL 和屏幕属性沿用客户前台的验证范围。Motor 前台新增 42 例零差异，旧报告和新报告均逐字节复跑一致。

House 使用相同固定版本的新构建。实测 cobol2java JAR SHA-256 `ad9e5eed182f92f5c14dfd8e6860052c4fee6e27e906be4ca92bbbcf357692e1`，Basic CLI JAR SHA-256 `b8277ff1ee2076e383b6886997fdccc8017703328773751d4108b28ef1f118f2`。Oracle 运行完整生成的 House 前台及共享 Db2、VSAM 路由。H2 JOIN view 保留固定版的两键筛选及列投影。APP review 对 LGTESTP3、LGAPDB01、LGIPDB01、LGUPDB01 均为 0 accepted / 0 rejected holes。Leadkit tests 找不到 LGTESTP3 native difftest descriptor。验证使用 42 个独立差分和 8 步生命周期。

Endowment oracle 保留实际 CICS LINK、COBOL 分支和生成的 SQL。Db2 varying host 经生成绑定传入与长度字段匹配的 VARCHAR 字符段，LENGTH 由 H2 view 返回，保留 NULL indicator 和尾部空格。上游 JCL 没有设置 TRUNC，按 IBM 默认 TRUNC(STD) 修补生成 Java 对 S9(4) COMP 的接收行为，32,348 截为 2,348。使用 NULL、短值、3,900 字节和尾部空格的 padding 用例验证已有记录。试点没有验证现场站点自定义编译默认值或外部写入超过 3,900 字节的 padding。APP review 记录 0 accepted / 0 rejected holes，Leadkit tests 缺少 LGTESTP2 descriptor。 [证据](LGTESTP2-difftest.json) · [生命周期](endowment-lifecycle.json) · [IBM TRUNC](https://www.ibm.com/docs/en/cobol-zos/6.4.0?topic=ecco-trunc)

Commercial oracle 使用生成的单行查询、OPEN、FETCH 和 CLOSE。隔离预处理将源声明降为仅向前的 cursor，两个源循环均只使用向前 FETCH。源 SQL 没有 ORDER BY，本地 oracle 和候选为可复查的多行 fixture 均按 policy number 升序。两者对比 25 行用例、空 cursor、正常及错误回复，范围覆盖 SQL 正常执行、no-row 和已有交易回滚。Commercial 前台还验证完整的两种单行键路径。生成 Java 绑定 postcode reference、修复具有前导零的缺省键比较，并保留连到公共后端的 LINK。APP review 为 0 accepted / 0 rejected holes，Leadkit tests 缺少 LGTESTP4 descriptor。 [独立差分](LGTESTP4-difftest.json) · [生命周期](commercial-lifecycle.json)

`LGASTAT1` 的原始 converter probe 拒绝 CICS GET CONTAINER，既有 converter 也不支持 GET COUNTER。隔离 COBOL 引入三个标记，让生成 Java 绑定两个容器读取和一个计数器调用。业务分流、TSQ 路径及别名仍在生成代码中执行。时钟冻结到 2024-02-29 03:04:05，比较 16-byte 启动队列记录、预置计数器和完整 COMMAREA。计数器缺失和 pool 不可用时保持计数不变。覆盖本地单任务模拟。APP review 为 0 accepted / 0 rejected holes，Leadkit tests 缺少 LGASTAT1 descriptor。 [差分](LGASTAT1-difftest.json) · [IBM GET COUNTER](https://www.ibm.com/docs/en/cics-ts/6.x?topic=summary-get-counter-get-dcounter)

`LGICVS01` 保留生成程序的队列扫描、分流和 VSAM 路径。Oracle 绑定 INVOKINGPROG、STARTCODE、GENACNTL NEXT、GTEQ 及固定宽度字段，修补生成 Java 中丢失的 FUNCTION INTEGER 算式、引用字段和关联记录初始化。候选以 S++ 定点运算实现相同的 floor 与八位接收逻辑。两侧注入相同的四位小数抽样值，验证选择规则，不覆盖 z/OS RANDOM 的伪随机数流。APP review 的 0 holes 已通过 Basic CLI，Leadkit tests 缺少 descriptor。 [差分](LGICVS01-difftest.json)

`LGIPVS01` 在生成 COBOL 逻辑中保留键类型校验和成功／失败分流。Oracle 通过 H2 模拟 generic GTEQ 的首个大于等于记录，绑定 partial key 和定长记录。APP 将终端输入替换为普通 partial-policy-key 字段。比较 90-byte 链接回复、80-byte 平面回复及 H2 状态。APP review 的 0 holes 通过 Basic CLI，Leadkit tests 缺少 descriptor。 [差分](LGIPVS01-difftest.json)

`LGSETUP` 原始 converter probe 拒绝 WRITEQ NOSUSPEND。隔离副本去掉无竞争 fixture 中的 NOSUSPEND，绑定原有 37 对 EXEC DELETE/DEFINE COUNTER 到本地 H2。保留原 COBOL 调用顺序、名称、接收长度和默认值。比较 GENACNTL、GENASTRT、GENAERRS、GENASTAT、GENACOUNT 和业务原始 COMMAREA。APP review 为 0 accepted / 0 rejected holes，Leadkit tests 缺少 LGSETUP descriptor。 [证据](LGSETUP-difftest.json)

`LGSTSQ` 的原始失败是 FILLER-X 用作 SEND TEXT 源。隔离 oracle 用等价的一字节空格绑定，并适配 INVOKINGPROG、SYSID 与本地无竞争 WRITEQ。CSMT、默认 GENAERRS 和按 Q= 头指定的 TSQ 全部进独立 suite，包含 NOSPACE 情况。业务 oracle LINK 现执行该转换程序，原业务证据仍保留各自观察点。APP review 为 0 accepted / 0 rejected holes，Leadkit tests 缺少 LGSTSQ descriptor。 [诊断差分](LGSTSQ-difftest.json)

`LGWEBST5` 绑定 36 个 QUERY COUNTER 和一个 START 到本地 H2。修正生成 Java 的 symbol-list 名称、固定宽度输出及 COMP 接收值。两个实现在同一 frozen clock 上比较 24 个 TSQ 的 71 个记录和待触发的 SSST 60 秒刷新记录。运行实际定时任务留在 CICS 环境。APP review 为 0 accepted / 0 rejected holes，Leadkit tests 缺少 LGWEBST5 descriptor。 [统计刷新证据](LGWEBST5-difftest.json)

终轮从固定源码重新生成 31 个 COBOL 程序，converter 返回码全部为 0。Basic CLI 重新生成并编译 41 个 scenarios。20 个独立差分报告和四个生命周期报告逐字节复现，合计 746 次操作、零差异。31 份 SPEC 均通过 Leadkit render。
