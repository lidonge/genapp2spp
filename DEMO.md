# IBM CICS GENAPP / before → after

客户新增、查询和更新，以及 Motor、House 和 Endowment 出单、查询、更新和删除，以及 Commercial 出单、查询和删除均可通过 headless 请求完成。每一步比较完整 32,500-byte COMMAREA、abend 与 H2/VSAM 状态。前台另比较普通响应字段，客户前台还比较 `GENACNTL` 队列。 **682 个独立用例和四条各 8 步的连续生命周期，714 次操作均匹配。** [生命周期](evidence/motor-lifecycle.json) · [独立差分](REPORT.md#差分成绩)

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
| **合计** | **8,180** | **810** |

另有 73 行共享 S++、7 行 APP 声明和 58 行前台 locale resources。候选侧 Java adapter 与 harness 共 1,686 行，用于迁移期绑定 COMMAREA、模拟 VSAM 和 Db2 并运行对照。Oracle 侧 Java adapter 另计 1,070 行。COBOL 按完整文件计，包含 pilot 范围外的险种分支和 BMS 终端控制。S++ 按对应文件计。 [范围与工具链](evidence/toolchain.md)

**兼容边界**　客户 Db2 无匹配行时返回 01，KSDSCUST 仍可写入。客户 VSAM REWRITE 失败时产生 82 / LGV2，并回滚已经成功的 Db2 UPDATE。Motor 的陈旧 revision 仍阻止 Db2 更新，成功 CLOSE 将返回码改为 00，随后 VSAM 镜像被改写。 [客户更新](evidence/LGUCUS01-difftest.json) · [Motor 更新](evidence/LGUPOL01-difftest.json)

**客户前台**　更新先读取联系人，再提交独立的编辑字段。Email 保留 BMS 的 27 字节输入宽度，新增和更新将 postcode 转为大写。客户新增成功后更新 `GENACNTL`，保留原程序从第二条开始查找 high-customer 记录的行为。 [客户前台差分](evidence/LGTESTC1-difftest.json)

**Motor 前台**　更新沿用首次查询取得的 policy number 和 revision。删除成功产生两条相同的响应，清除原程序指定的字段并保留请求中的 premium 与 accidents。 [Motor 前台差分](evidence/LGTESTP1-difftest.json)

**House 前台**　同一数据库依次执行客户新增、查询及 House 出单、查询、更新、回查、删除和缺行查询。删除成功仅发送一次，House 新增失败的响应消息为空。 [House 生命周期](evidence/house-lifecycle.json)

**Endowment 前台**　新增和查询保留 2,348 字节的 VARCHAR padding，更新仅写固定业务字段，随后回查验证 padding 和新 fund name。 [Endowment 生命周期](evidence/endowment-lifecycle.json)

**Commercial 前台**　按双键、保单号、客户号或邮编查询。25 行 fixture 中，客户游标返回第 21 行，邮编游标返回第 25 行。 [Commercial 差分](evidence/LGTESTP4-difftest.json)

**交易统计**　按事件或 COMMAREA 归类，不改变 COMMAREA。差分确认缺失的启动队列初始化，并且只有已配置的 counter 增量。 [交易统计差分](evidence/LGASTAT1-difftest.json)

**客户 VSAM 查询**　同一抽样输入在两个实现中返回相同客户键，校验 84-byte 链接响应或 24-byte plain response，以及 GENACNTL 后像。 [客户 VSAM 差分](evidence/LGICVS01-difftest.json)

**保单 VSAM 查询**　检查部分客户键匹配、同客户多张保单的先后顺序、险种跨界和末尾缺行。 [保单 VSAM 差分](evidence/LGIPVS01-difftest.json)

**初始化**　比较四张队列和 37 个预定义计数器的完整后像。保留其他命名计数器和所有 COMMAREA 字节。 [初始化差分](evidence/LGSETUP-difftest.json)

**诊断队列**　比较 CSMT 和 TSQ 的记录字节、默认与指定队列，以及队列空间不足时仍保留的 CSMT 输出。 [诊断差分](evidence/LGSTSQ-difftest.json)
