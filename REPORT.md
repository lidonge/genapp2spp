# IBM CICS GENAPP → S++ pilot

本地 `feat/pilot` 覆盖客户新增、查询和更新，Motor、House、Endowment 保单 CRUD，以及 Commercial 保单新增、查询和删除。Headless 前台包括 `LGTESTC1`、`LGTESTP1`、`LGTESTP3`、`LGTESTP2`、`LGTESTP4`。**714 个独立用例加四条各 8 步的连续生命周期，共 746 次操作，零差异。** 固定版 31 个 COBOL 程序均有对应的 SPEC 和 S++。Oracle 运行由 cobol2java 生成的 Java。候选侧运行由 Basic SDK 生成的 S++ 服务，由 Java APP 适配器执行 COMMAREA 编解码、H2 存取和 VSAM 记录操作。每次比较完整的 32,500-byte COMMAREA、abend code，以及 H2 中七张业务表和两张 VSAM 镜像表。五个前台另比较响应字段，客户前台还比较控制队列。`LGASTAT1` 比较启动队列和计数器。 [运行复现](README.md) · [Motor 生命周期](evidence/motor-lifecycle.json) · [House 生命周期](evidence/house-lifecycle.json) · [Endowment 生命周期](evidence/endowment-lifecycle.json) · [Commercial 生命周期](evidence/commercial-lifecycle.json)

## 范围、来源和许可

IBM 公开源码固定在 `f6f3f4b2580d31b7d8dcc31ce3e3676f4cceaaaa`。按固定格式列和 Git 跟踪物理行统计，共 31 个 COBOL 程序、8,982 行、500 条有效 EXEC CICS、56 条有效 EXEC SQL。另有 13 个 copybooks 共 417 行，29 个 JCL、1 个 688 行 BMS。Db2 JCL 定义 8 张表、9 个索引和 8 个 tablespaces。旧 survey 的文本扫描将一条注释中的 EXEC SQL 纳入计数。 [逐文件清单](evidence/inventory.md) · [固定版 IBM 源码](https://github.com/cicsdev/cics-genapp/tree/f6f3f4b2580d31b7d8dcc31ce3e3676f4cceaaaa)

按 EPL-2.0 的 Modified Works 定义，将转换后的 S++、派生的 oracle patches、DDL 与训练对按 EPL-2.0 交付。若分发这些派生文件，保留 IBM notices 和 LICENSE，并按 EPL-2.0 第 3 节提供对应源码或指明源码取得方式。独立文件需按其内容和依赖关系判断是否属于 Program。交付仅存本地。 [LICENSE](LICENSE) · [NOTICE](NOTICE) · [EPL-2.0 原文](https://www.eclipse.org/legal/epl-2.0/)

## 差分成绩

| 入口程序 | Generated | Edge | 差异 | 证据 |
| --- | ---: | ---: | ---: | --- |
| LGACUS01 | 24 | 8 | 0 | [客户新增](evidence/LGACUS01-difftest.json) |
| LGICUS01 | 64 | 13 | 0 | [客户查询](evidence/LGICUS01-difftest.json) |
| LGUCUS01 | 24 | 8 | 0 | [客户更新入口](evidence/LGUCUS01-difftest.json) |
| LGUCDB01 | 24 | 6 | 0 | [客户 Db2 更新](evidence/LGUCDB01-difftest.json) |
| LGUCVS01 | 24 | 2 | 0 | [客户 VSAM 改写](evidence/LGUCVS01-difftest.json) |
| LGTESTC1 | 32 | 10 | 0 | [Headless 客户前台](evidence/LGTESTC1-difftest.json) |
| LGAPOL01 | 24 | 5 | 0 | [车险新增](evidence/LGAPOL01-difftest.json) |
| LGIPOL01 | 24 | 4 | 0 | [车险查询](evidence/LGIPOL01-difftest.json) |
| LGUPOL01 | 24 | 4 | 0 | [车险更新](evidence/LGUPOL01-difftest.json) |
| LGDPOL01 | 24 | 6 | 0 | [车险删除](evidence/LGDPOL01-difftest.json) |
| LGTESTP1 | 32 | 10 | 0 | [Headless Motor 前台](evidence/LGTESTP1-difftest.json) |
| LGTESTP3 | 32 | 10 | 0 | [Headless House 前台](evidence/LGTESTP3-difftest.json) |
| LGTESTP2 | 32 | 10 | 0 | [Headless Endowment 前台](evidence/LGTESTP2-difftest.json) |
| LGTESTP4 | 32 | 10 | 0 | [Headless Commercial 前台](evidence/LGTESTP4-difftest.json) |
| LGASTAT1 | 24 | 8 | 0 | [交易统计](evidence/LGASTAT1-difftest.json) |
| LGICVS01 | 24 | 8 | 0 | [客户 VSAM 抽样查询](evidence/LGICVS01-difftest.json) |
| LGIPVS01 | 24 | 8 | 0 | [保单 VSAM 键查询](evidence/LGIPVS01-difftest.json) |
| LGSETUP | 24 | 8 | 0 | [初始化](evidence/LGSETUP-difftest.json) |
| LGSTSQ | 24 | 8 | 0 | [诊断队列](evidence/LGSTSQ-difftest.json) |
| LGWEBST5 | 24 | 8 | 0 | [统计刷新](evidence/LGWEBST5-difftest.json) |

生命周期将实际生成的客户号和保单号传给后续步骤。支持更新的险种使用查询得到的 revision 更新并回查。四条生命周期均在删除后查询，验证缺行响应。独立用例覆盖零长度、短缓冲区、非法日期、无客户外键、NULL host 无 indicator、过期 revision、VSAM 缺失和 child-insert backout。CICS 屏幕、生产 Db2 并发语义及外部 named counter 留在 pilot 范围外。 [工具链与范围](evidence/toolchain.md)

## 源行为与修补

- **源缺陷**。LGUPDB01 的 CLOSE 成功会覆盖 stale 状态。边界用例断言 POLICY 与 MOTOR 保持原值，同时 KSDSPOLY 接受请求中的新字段。
- **客户更新兼容行为**。LGUCUS01 以精确大小写识别 `01UCUS`，正长度请求没有下限。LGUCDB01 按低九位键更新 Db2，按完整十位键链接 VSAM。Db2 无行或日期非法时分别保留 01、90，成功的 VSAM REWRITE 仍然生效。两个 VSAM 失败用例分别验证 81 / LGV1 和 82 / LGV2，以及 Db2 回滚。
- **客户前台**。选项 4 在查询成功后才接收编辑字段，编辑请求可以指定不同客户号。选项 2 成功后从 `GENACNTL` 第二条起查找 high-customer，找到时原位改写，找不到时追加 header、low、high。Oracle 保留 COBOL 分流、字段 MOVE、LINK 和队列循环。APP locale resource 保留客户新增成功、更新成功、查询无数据、新增失败、更新失败和无效选项六种文本，以及三个 TSQ 记录前缀。 [客户前台差分](evidence/LGTESTC1-difftest.json)
- **Motor 前台**。更新保留首次查询的 policy number 和 revision，采用编辑请求的客户号和业务字段。删除成功连续生成两条相同的响应，并按原程序保留 premium 和 accidents。九种业务消息由 APP locale resource 渲染。Numeric MOVE 的 converter 修补保留 engine capacity 的低四位。 [Motor 前台差分](evidence/LGTESTP1-difftest.json) · [IBM COBOL Language Reference](https://publibfp.dhe.ibm.com/epubs/pdf/igy6lr40.pdf#page=430)
- **House 前台**。新增失败会回滚，原代码将错误文本写到 Motor 字段，House 回复中的消息为空。删除成功清除选项与 House 请求字段，仅发送一次回复。Db2 持久化全部 House 属性。64-byte KSDSPOLY 镜像保存 postcode 和房名的前 9 字节。 [House 前台差分](evidence/LGTESTP3-difftest.json)
- **Endowment 前台**。新增失败也把文本写到 Motor 字段，House 与 Endowment 回复均保留各自空消息。更新保留 Db2 VARCHAR padding。32,500-byte LINK 计算的 32,348 在 IBM 默认 TRUNC(STD) 的 S9(4) COMP 接收字段截为 2,348，SQL 绑定保留这些空格。Inquiry 重新读出 padding 后再写 FINAL。 [Endowment 前台差分](evidence/LGTESTP2-difftest.json) · [IBM TRUNC](https://www.ibm.com/docs/en/cobol-zos/6.4.0?topic=ecco-trunc)
- **Commercial 前台**。根据双键、保单号、客户号、邮编顺序选择查询。客户游标最多处理 21 行，邮编游标读至末尾。两个游标仅返回最后一行，空游标保持成功。删除保留 issue date 并清除其他指定字段及选项。Option 4 返回无效选项。 [Commercial 前台差分](evidence/LGTESTP4-difftest.json)
- **交易统计**。第二个 event container 成功即选择事件路径。失败时，只有正长度 COMMAREA 才触发统计。S++ 合并客户新增和 Commercial 查询的别名，将返回码归入 00 或 99。APP 模拟 CICS start queue 和预置 named counters。 [差分](evidence/LGASTAT1-difftest.json)
- **客户 VSAM 抽样查询**。从 GENACNTL 第二项起读取范围，最后一个同类记录生效。缺失范围用 1000001。使用注入的均匀样本，读出大于等于抽样键的第一条 VSAM 记录，缺行则原样返回抽样键。 [差分](evidence/LGICVS01-difftest.json)
- **保单 VSAM 键查询**。用保单类型和十位客户号查找首个大于等于部分键的记录。若返回其他险种或不存在，回复 `Policy Bad=` 和 `X` 类型，客户与保单号均为 13。 [差分](evidence/LGIPVS01-difftest.json)
- **初始化**。清空四个固定队列，重建客户控制记录，并重置 37 个指定计数器。客户号计数器用输入低八位或默认 11，其他值归零。pool 不可用时队列仍重建，计数器保持原值。 [差分](evidence/LGSETUP-difftest.json)
- **统计刷新**。`LGWEBST5` 每次写 24 个 metric TSQ，共 71 个定长记录，另记录一次 `SSST` 的 60 秒刷新请求。保留源程序在查询缺失时沿用工作值的行为、非负定长差值及跨午夜计算。 [统计刷新差分](evidence/LGWEBST5-difftest.json)
- **转换器**。捕获九位 COMP 接收字段上的十位号码溢出，以及数字状态 0 对文本 `00` 的比较错误。修补后的 oracle 使用 COMP 接收宽度和数值状态比较。生成 Java 还需补齐 CICS 长度、copybook overlay 及 cursor 锁定与回填。
- **H2 适配**。缺父行时将 H2 SQLSTATE 23506 映射为 Db2 SQLCODE -530。客户新增以 named counter 不可用的路径执行。时间戳通过 H2 存储后读回。
- **诊断队列**。`LGSTSQ` 现在转换为 Java，原先的诊断 stub 已移除。独立用例比较 CSMT、默认 GENAERRS、指定 TSQ 的定长记录及终端等价回执。业务链的差分仍按原观察范围比较 COMMAREA、abend 与业务表。Premium 和 payment 继续作为保单属性持久化。 [诊断队列差分](evidence/LGSTSQ-difftest.json)

[差分 triage](evidence/triage.md) · [Qwen review](evidence/qwen-review.md) · [行数与一页演示](DEMO.md)

## Handoff

交接范围覆盖清单中的 31 个程序。私有分支发布目标待配置。后续补充 Leadkit native binding 以生成 `.spptest`，合入 master 后运行 `leadkit harvest`。31 条训练对保存在 `~/sppj/lora-data/genapp-pairs/`，含 SPEC、目标 S++、EPL 归属及 Qwen review。 [工具链及 gate 记录](evidence/toolchain.md)

## A-369 语法迁移

`feat/pilot-a369` 用 Basic main 5e34bb28 的 `spp-migrate` 把 `spp/` 迁到 A-369/A-371 写法（枚举大写、参与者短名、单 calculate 场景别名），无手工修改、无业务逻辑变化。迁移结果与 spp-examples `demos/genapp/spp` 逐字节一致。在 Basic main 上重跑 20 个独立差分和四条生命周期，24 份报告均与已提交证据逐字节一致，746 次操作、零差异。
