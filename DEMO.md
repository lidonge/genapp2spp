# IBM CICS GENAPP / before → after

客户新增与查询 → Motor 出单 → 查询 → 更新 → 复查 → 删除 → 查询返回 01。每一步比较完整 32,500-byte COMMAREA、abend 与 H2/VSAM 状态。 **224 个独立用例和 8 步连续生命周期，232 次操作均匹配。** [生命周期](evidence/motor-lifecycle.json) · [独立差分](REPORT.md#差分成绩)

| Program | COBOL 物理行 | S++ 物理行 |
| --- | ---: | ---: |
| LGACUS01 | 179 | 8 |
| LGACDB01 | 328 | 7 |
| LGACDB02 | 225 | 14 |
| LGACVS01 | 121 | 16 |
| LGICUS01 | 166 | 8 |
| LGICDB01 | 245 | 32 |
| LGAPOL01 | 169 | 15 |
| LGAPDB01 | 595 | 23 |
| LGAPVS01 | 188 | 14 |
| LGIPOL01 | 139 | 7 |
| LGIPDB01 | 1,030 | 21 |
| LGUPOL01 | 201 | 21 |
| LGUPDB01 | 535 | 17 |
| LGUPVS01 | 206 | 19 |
| LGDPOL01 | 186 | 23 |
| LGDPDB01 | 245 | 7 |
| LGDPVS01 | 132 | 14 |
| **合计** | **4,890** | **266** |

另有 72 行共享 S++、7 行 APP 声明和 687 行 Java candidate、adapter 与 harness。分工：业务开发只需关注这 266 行 S++，它承载全部业务规则；COMMAREA 编解码、SQL 绑定和 VSAM 存取属于技术层，由技术人员一次性编写、可复用，业务人员不需要阅读。对外口径：业务代码 4,890 行 COBOL → 266 行 S++，技术适配另计 687 行（一次性）。COBOL 按完整文件计，其中包含 pilot 之外的险种分支。S++ 按右列对应文件计。 [范围与工具链](evidence/toolchain.md)

**可展示的兼容边界**　陈旧 revision 阻止 Db2 更新，成功 CLOSE 将返回码改为 00，随后 VSAM 镜像仍被改写。该用例比较了两套存储的最终状态。 [更新用例](evidence/LGUPOL01-difftest.json)
