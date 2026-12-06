# SPEC 与 Qwen review

22 份 SPEC 使用 Leadkit 生成的结构骨架，再从固定版公开源核对和补完。初始调用统一为 `leadkit draft --from-spec SPEC --skeleton SPP --temp 0`，不含原 COBOL 源段。下表记录草稿采用和人工修正。训练对标记 `lead-corrected`。

| Unit | 从草稿采用 | 人工修正 |
| --- | --- | --- |
| LGACUS01 | 先检查零长度，再检查 90 bytes | 零长度保留原 COMMAREA，其他路径清保单计数 |
| LGICUS01 | 90-byte guard | 清保单计数，保留 request ID |
| LGAPOL01 | 默认正常委派 | 补零长度和 28-byte guard |
| LGIPOL01 | 零长度 abend | 移除草稿的短长度 gate、保单计数和 request 改写 |
| LGUPOL01 | 零长度 abend | 补三个使用不同长度的路由；未知请求仍可进入 legacy link |
| LGDPOL01 | 28-byte guard、识别请求的 uppercase | 零长度无写入，保留未知请求的 99 |
| LGACDB01 | 仅成功路径进入后续工作 | 用实际 insert 结果分支，数据库分配 customer identity，写 VSAM 再 link security |
| LGACDB02 | 识别独立 security 调用的正常完成 | 使用 98 映射 SQL 失败，内部状态不传到客户回复 |
| LGICDB01 | 查询正常和结束分支 | 补 SQL status、NULL host、COMP 键宽和 contact 投影 |
| LGAPDB01 | Motor request 和长度概念 | 校验顺序、外键映射、分配 identity、子表失败回滚 |
| LGIPDB01 | 区分 no row 和 SQL error | 由 LINK 长度决定 Db2 写入空间，uppercased request 留在工作区 |
| LGUPDB01 | 比对 revision 后允许更新 | 保留 CLOSE 覆写和 stale 后 VSAM 重写；支付额和佣金原值 |
| LGDPDB01 | SQL 成功后才调用 VSAM | 保留区分 Db2 行数和 VSAM 未找到的处理 |
| LGACVS01 | 文件失败分支 | 去掉 SQL 依赖，写失败使用 80 / LGV0 |
| LGAPVS01 | 文件写失败 | 正常 CICS 返回 80 |
| LGUPVS01 | 文件读失败和异常终止 | 分开 read-for-update 81 / LGV3 和 rewrite 82 / LGV4 |
| LGDPVS01 | 检查 VSAM 删除结果 | 文件未找到和其他失败均正常返回 81 |
| LGUCUS01 | 仅在正常继续时检查精确的 CustomerUpdate 请求，拒绝返回 99 | 补非零长度清保单计数并组合共用入口初始化 |
| LGUCDB01 | 区分零长度 abend 和正常继续 | 复用入口初始化，补 +100 / 01、其他 SQL 失败 / 90，并继续 VSAM |
| LGUCVS01 | 读失败后 abend | 所有读失败用 81 / LGV1，补 REWRITE 的 82 / LGV2，成功时保留 Db2 状态 |
| LGTESTC1 | 按 1、2、4 分流，查询失败重置工作区 | 修正 Role 引用、默认分支和成功消息。仅新增失败触发菜单级 rollback，新增成功记录客户号，更新失败保留后端原有事务语义。 |
| LGTESTP1 | 按 1、2、3、4 分流 | 草稿只生成分流。修正 Role 引用和未知选项，补充成功与失败消息、rollback、重置和重复删除响应。 |

规范化后的 S++ 使用自己的角色名和语义 Enum，并将定长显示、VSAM 编解码和 SQL 绑定交由 APP 适配器。 [运行业务证据](../REPORT.md)

`LGTESTP3` 的 SPEC 先通过 Leadkit render。Qwen 草稿采用成功删除需要清理字段的分支。人工复用了已验证的菜单分类，修正草稿的失败回滚范围、成功状态和响应次数。House 新增失败文本写入 Motor 字段，House 响应具有空的消息。SPEC 及 S++ 对记录为 `lead-corrected`。

`LGTESTP2` 的 Qwen 草稿识别了新增失败需要 rollback 与 reset。草稿没有区分其他失败路径。人工复用共享分类和 Endowment 的清理范围，保留成功删除后的选项及新增失败的空响应消息。训练对标记 `lead-corrected`。

`LGTESTP4` 采用 Qwen 草稿中的双键、保单号、客户号、邮编优先级。人工修正生成的角色引用，复用已验证的选项分流，并将 4 归为无效选项。响应分类验证回滚、清理范围和响应次数。训练对标记 `lead-corrected`。

`LGASTAT1` 的草稿提供了事件优先级、计数资格、别名及 00/99 分类。人工修正角色引用和常量名，显式保留队列初始化条件。训练对标记 `lead-corrected`。

`LGICVS01` 的草稿采用低八位抽样键与缺失范围默认值。人工去掉草稿新增的范围拒绝、无效参与者和协议字段复制，按原程序保留反向范围、尾数及缺行结果。训练对标记 `lead-corrected`。

`LGIPVS01` 采用 Qwen 草稿的「VSAM 命中且类型相同」分支。人工修正 S++ 类型及角色引用，补齐固定的失败键事实和 APP locale。训练对标记 `lead-corrected`。

`LGSETUP` 草稿采用默认首尾客户号和低八位接收规则。人工修正角色引用，通过本地 APP 配置和 H2 验证全部 37 个计数器和四张队列。训练对标记 `lead-corrected`。

`LGSTSQ` 草稿采用队列覆盖、去掉七字节和普通请求回执的条件。人工补齐五字节公共前缀，并校验同一固定长度记录送入 CSMT 和 TSQ。训练对标记 `lead-corrected`。

`LGWEBST5` 采用 Qwen 草稿的成功总数和分组累加结构。人工修正 S++ 绑定、COMP 接收位宽以及下降计数的无符号差值。Oracle 验证刷新顺序、缺失值与跨午夜行为。训练对标记 `lead-corrected`。
