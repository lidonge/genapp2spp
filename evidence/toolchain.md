# 工具链与转换边界

| 项目 | 固定版本或检验结果 |
| --- | --- |
| IBM CICS GENAPP | `f6f3f4b2580d31b7d8dcc31ce3e3676f4cceaaaa`，与 clone 的远端 HEAD 核对 |
| cobol2java | `convertor-1.0-SNAPSHOT.jar`，SHA-256 `4c9e624337ecfbf2e9c0e17465bc68f807e01d633d35c8a82a0897febfe6925d`。只读来源 checkout 当时为 `fa554aa977bd1ce9d2ca8d915639d6c64118790f`。JAR 是预建产物，以二进制哈希为准。 |
| JDK | Eclipse Temurin 25.0.5.1+2 |
| Basic CLI | `1.0-SNAPSHOT`，SHA-256 `ae7e00d52560c50d6525e959ad32d4ea2b17466040c22417f9511a80e66a8118` |
| 嵌入数据库 | H2 2.2.224，`MODE=LEGACY` 使 identity 行为可由 `SCOPE_IDENTITY()` 读取，JAR SHA-256 `b9d8f19358ada82a4f6eb5b174c6cfe320a375b5a9cb5a4fe456d623e6e55497`。 |
| Leadkit | `e23205239c5a6f85218dd1255255b6130a916b02`，从指定主 checkout 调用。 |
| Qwen | 系统 Ollama `qwen3-coder-spp-c:latest`，digest `27680c3ecdd95f3949cdb11e52826fc1023d902ce7d0d4bc8a9cffcb2be79d3b`。温度 0。Ollama 报告模型 19,445,013,544 bytes 全部驻留 GPU。 |
| APP | 六个 flow 运行 `leadkit app`，均通过 Basic CLI 检查，0 个 accepted holes、0 个 rejected holes。使用一个共享 testing deployment。运行时 H2 表、查询和 VSAM 编解码由 Java APP 适配器提供。 |
| Native tests | `leadkit tests` 在 Leadkit 主 checkout 找不到 GENAPP descriptor。对六个入口提供本地描述符后，工具确认没有已提交的 native binding，未生成 `.spptest`。先执行工具，再实现对应的合成和边界差分。 |
| Fakes | `leadkit fake-skeleton LGICUS01 LGSTSQ --fill` 因本地 package 路径而停止。添加工具期待的 roots 布局后，仍无法解析两个嵌套诊断 linkage 类型，未生成可填充 skeleton。 |
| Harvest | 交付位于本地 `feat/pilot`。Master 合入后再对 APP 和 fake 执行 harvest。 |

## Oracle 差分观察点

- 每个用例从独立 H2 schema 开始，并分别执行 compiled oracle 和 Basic SDK 服务。对比 32,500-byte COMMAREA backing image、CICS abend code、四张业务表和两张 VSAM 镜像表的有序行。VSAM 行保存原始 225-byte 和 64-byte 数据。生命周期在同一独立数据库连续执行八步，后一步从前一步的 COMMAREA 接收实际生成的 ID 和 revision。
- 本地定长字段使用 ASCII 数字和字符。合成尾部字节用于检查无关区域是否维持原样。业务数据与状态全部来自公开样例约定。覆盖范围为本地模拟的单事务 COMMAREA 与 H2 语义，z/OS EBCDIC 字节、CICS region 调度、真实 Db2 锁行为及性能留待目标环境验证。
- 17 个业务、Db2 和 VSAM 模块生成 Java 并联编运行。转换副本适配了 CICS 关键字大小写、显式入口 paragraph、`PROCESS SQL`、host indicator 简短拼写、identity 查询和单视图形式的 motor join。同一 policy module 的其他险种分支不在 pilot 范围。
- CICS linkage 的实际长度由 harness 注入，补齐编译产物的 `EIBCALEN=0` 占位。返回从当前程序展开到其 LINK caller。VSAM 的 KSDS 操作落到同一 H2 transaction，支持本试点的查找、写入和删除。Named counter 模拟未配置 pool，客户新增走 Db2 identity fallback。
- `LGSTSQ` 的转换在 `No unique CICS local DATA identity`（`FILLER-X`）处停止。薄 stub 只消费诊断 LINK。所有 oracle 业务调用使用转换后的 Java。诊断路径的 `PIC +9(5)` SQLCODE 文本临时归零，CSMT 和 GENAERRS 消息、日期时间渲染、终端 SEND TEXT 保留为上游行为记录。
- 生成 Java 的修补只作用于 NVMe scratch。修补包括 COMMAREA host overlay、共享 copybook 绑定、H2 timestamp 和错误码适配、cursor 锁定与回填。S++ 的 revision 由持久化适配器提供，premium、payment 和 claim 相关字段没有引入 quantum transfers。 [源码适配](../tools/prepare-oracle.py) · [生成 Java 修补](../tools/patch-generated-oracle.py)

从固定源码和工具重新生成两边产物，重跑 224 个独立用例和 8 步生命周期，七份 JSON 报告均通过逐字节 `cmp`。
