# IBM CICS GENAPP / before → after

客户新增、查询和更新，以及 Motor、House 和 Endowment 出单、查询、更新和删除，以及 Commercial 出单、查询和删除均可通过 headless 请求完成。每一步比较完整 32,500-byte COMMAREA、abend 与 H2/VSAM 状态。前台另比较普通响应字段，客户前台还比较 `GENACNTL` 队列。 **714 个独立用例和四条各 8 步的连续生命周期，746 次操作均匹配。** [生命周期](evidence/motor-lifecycle.json) · [独立差分](REPORT.md#差分成绩)

| Program | COBOL 物理行 | S++ 物理行 |
| --- | ---: | ---: |
| LGACUS01 | 179 | 8 |
| LGACDB01 | 328 | 7 |
| LGACDB02 | 225 | 14 |
| LGACVS01 | 121 | 16 |
| LGICUS01 | 166 | 8 |
| LGICDB01 | 245 | 32 |
| LGUCUS01 | 172 | 18 |
| LGUCDB01 | 222 | 21 |
| LGUCVS01 | 136 | 27 |
| LGTESTC1 | 347 | 73 |
| LGAPOL01 | 169 | 15 |
| LGAPDB01 | 595 | 27 |
| LGAPVS01 | 188 | 14 |
| LGIPOL01 | 139 | 7 |
| LGIPDB01 | 1,030 | 40 |
| LGUPOL01 | 201 | 21 |
| LGUPDB01 | 535 | 17 |
| LGUPVS01 | 206 | 19 |
| LGDPOL01 | 186 | 23 |
| LGDPDB01 | 245 | 7 |
| LGDPVS01 | 132 | 14 |
| LGTESTP1 | 318 | 85 |
| LGTESTP3 | 299 | 16 |
| LGTESTP2 | 300 | 12 |
| LGTESTP4 | 318 | 52 |
| LGASTAT1 | 140 | 57 |
| LGICVS01 | 230 | 67 |
| LGIPVS01 | 149 | 40 |
| LGSETUP | 533 | 22 |
| LGSTSQ | 126 | 31 |
| LGWEBST5 | 802 | 40 |
| **合计** | **8,982** | **850** |

另有 73 行共享 S++、7 行 APP 声明和 58 行前台 locale resources，另有 77 行计数器与统计队列配置。候选侧 Java adapter 与 harness 共 1,763 行，用于迁移期绑定 COMMAREA、模拟 VSAM 和 Db2 并运行对照。Oracle 侧 Java adapter 另计 1,184 行。COBOL 按完整文件计，包含 pilot 范围外的险种分支和 BMS 终端控制。S++ 按对应文件计。 [范围与工具链](evidence/toolchain.md)

**业务流程**　客户和三类支持更新的保单覆盖新增、查询及更新，四类保单均覆盖删除。差分生命周期复用真实生成的键。 [试点报告](REPORT.md)

**兼容行为**　Motor stale revision 保留原 Db2 行，VSAM 仍可改写。House 与 Endowment 新增失败保留空的前台消息。Commercial 的 25 行 fixture 中，客户游标返回第 21 行，邮编游标返回第 25 行。 [Motor 差分](evidence/LGUPOL01-difftest.json) · [Commercial 差分](evidence/LGTESTP4-difftest.json)

**统计刷新**　一次刷新比较 71 条 TSQ 记录以及一条 60 秒刷新请求。 [统计刷新差分](evidence/LGWEBST5-difftest.json)
