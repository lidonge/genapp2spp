# IBM CICS GENAPP / before → after

客户新增、查询和更新可通过 headless 请求完成。Motor 生命周期覆盖出单 → 查询 → 更新 → 复查 → 删除 → 查询返回 01。每一步比较完整 32,500-byte COMMAREA、abend 与 H2/VSAM 状态。客户前台另比较普通响应字段和 `GENACNTL` 队列。 **354 个独立用例和 8 步连续生命周期，362 次操作均匹配。** [生命周期](evidence/motor-lifecycle.json) · [独立差分](REPORT.md#差分成绩)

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
| **合计** | **5,767** | **405** |

另有 72 行共享 S++、7 行 APP 声明和 12 行客户前台 locale resource。候选侧 Java adapter 与 harness 共 957 行，用于迁移期绑定 COMMAREA、模拟 VSAM 和 Db2 并运行对照。Oracle 侧 Java adapter 另计 547 行。COBOL 按完整文件计，包含 pilot 范围外的险种分支和 BMS 终端控制。S++ 按对应文件计。 [范围与工具链](evidence/toolchain.md)

**兼容边界**　客户 Db2 无匹配行时返回 01，KSDSCUST 仍可写入。客户 VSAM REWRITE 失败时产生 82 / LGV2，并回滚已经成功的 Db2 UPDATE。Motor 的陈旧 revision 仍阻止 Db2 更新，成功 CLOSE 将返回码改为 00，随后 VSAM 镜像被改写。 [客户更新](evidence/LGUCUS01-difftest.json) · [Motor 更新](evidence/LGUPOL01-difftest.json)

**客户前台**　更新先读取联系人，再提交独立的编辑字段。Email 保留 BMS 的 27 字节输入宽度，新增和更新将 postcode 转为大写。客户新增成功后更新 `GENACNTL`，保留原程序从第二条开始查找 high-customer 记录的行为。 [客户前台差分](evidence/LGTESTC1-difftest.json)
