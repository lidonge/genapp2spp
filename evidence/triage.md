# 差异复核

| 用例 | Leadkit 提议 | 人工复核及验证 |
| --- | --- | --- |
| LGUPOL01 正常更新 | S++ bug fixed，认为日期字段的文本与数值格式不同 | Converter defect。生成代码把数字返回码 0 与文本 `00` 比较，错误进入 child-failure 的 CLOSE 和 RETURN。修正比较后继续更新 POLICY 与 KSDSPOLY，回复使用数据库时间戳。 |
| LGAPOL01 缺客户 | S++ bug fixed，认为客户字段写入空格 | Harness limit。第一个不同的字节是返回码中的 `9` 和 `7`。H2 SQLSTATE 23506 未映射到 Db2 SQLCODE -530。映射补齐后返回 70，三份策略记录均未写入。 |
| LGICUS01 十位 DISPLAY 客户号 | Oracle 执行中止，转换代码抛出 NumberFormatException | Converter defect。由 JCL 默认的 TRUNC(STD) 和九位 COMP 接收字段确定取低九位。修改 generated host 赋值与 S++ 查找键。差分同时覆盖截断后命中和未命中。 |
| LGUPOL01 陈旧 revision | 零差异，源程序缺陷验证 | Db2 的 POLICY 和 MOTOR 保持原样。CLOSE 成功将 02 改回 00，随后 VSAM 以请求中的字段重写。差分断言保留该行为。 |
| LGTESTC1 新增碰撞 | Harness limit，推测 oracle 缺少 rollback 模拟 | 保留 harness 分类，修正原因。已播种的 Db2 customer 行推进了 identity，实际生成的键未命中预置 VSAM 键。移除这条 Db2 seed 后稳定触发 80 / LGV0，新增客户与队列副作用均未落盘。 |
| LGTESTP1 `generated-01` | Converter defect，推测清除了较长的 COMMAREA 区域 | 保留 converter 分类，定位到 offset 151 的四字节 engine capacity。生成 Java 对八字符 `00001600` 执行左对齐截取，得到 `0000`。按 numeric receiving MOVE 对齐后保留 `1600`，H2 的 MOTOR.CC 和 COMMAREA 均匹配。 |

直接调用 `leadkit triage` 时缺 GENAPP descriptor。本地的临时 descriptor 让两个完整差异生成了上表提议。两项分类均经源程序、固定字节位置和 H2 记录复核。 [IBM Enterprise COBOL TRUNC 规则](https://www.ibm.com/docs/en/cobol-zos/6.4.0?topic=options-trunc)

前台沿用临时 descriptor。Numeric MOVE 依据 IBM Enterprise COBOL Language Reference 的 Elementary move rules 和 Alignment rules 核对。 [IBM Enterprise COBOL 6.4 语言参考](https://publibfp.dhe.ibm.com/epubs/pdf/igy6lr40.pdf#page=430)

## LGWEBST5

初次有 28 个用例的 GENAMETRIC 汇总行不同。Leadkit triage 报缺少 native descriptor，人工定位为候选 APP mapping 将独立的 GENAOTHER 查询错误并入 Inquiry。保留查询顺序并移除该汇总贡献后，32 例全部匹配。队列 fixture 中重复的 GENAX00V 项已按同一来源修正。
