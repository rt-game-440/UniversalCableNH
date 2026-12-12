# 万用线缆第三期 · 代码评审与修复

2026-12-12，使用 GPT-6.3 Astra、low 推理强度，按 code-review 分成两路独立只读评审。基于本次工作开始前的 `f16101a051d6742df26b127369ebbaec5a8ad246`，比较工作区中的源码、脚本、规格与新增渲染器。以下发现对应评审时的版本，最后一列记录后续处理。

## Standards

未发现违反仓库明确编码规则的问题。以下四项均为维护性建议。

| 位置 | 评审发现 | 处理 |
|---|---|---|
| GlassCableRenderer.Icon | Primitive Obsession。`ordinal() < GLASS_H.ordinal()` 依赖图标的声明顺序。 | 图标显式指定通道 0 或 1。 |
| GlassCableRenderer.Layer.quadrant | Mysterious Name。`h` 和 `verticalOpen` 命名不对称。 | 改用 `horizontalOpen` 和 `verticalOpen`。 |
| ClientAutoTestTrigger 与 FieldTestRunner | Primitive Obsession。`-2` 和 `-1` 会被报告成 NEI 的负数物品计数，难以定位故障。 | 分别说明旧 ID、重复 ID、缺少档位及读取失败原因。 |
| FieldTestRunner | Duplicated Code / Data Clumps。展台与高电流测试的原点散落在搭建、拍摄和重进逻辑中。 | 在场景初始化时统一计算两个原点，后续使用相对坐标。 |

## Spec

未发现明确的范围扩张。两项需求问题均为 P2。

| 需求 | 评审发现 | 处理 |
|---|---|---|
| 中英文无线界面和 Waila | TileEntityWirelessTransceiver 的标题、频道、权限、节点、提示和 Waila 的未绑定状态仍使用中文常量。 | 补齐两份语言资源，使用 ModularUI 动态翻译和 Waila 翻译键。T38 打开管理页并截图。 |
| ME 补电仅受供电、需求和接收端能力限制 | WorldEndpointAdapters.GridFeedEndpoint 仍按 `Integer.MAX_VALUE` 查询和发送，可能截断大额充电。 | 从本地 AE2 确认 IEnergyGrid 使用 double，查询时传入本次可用电量并按 1 EU 结算，防止大整数转 double 时向上舍入。T37 使用临时扩容的 AE2 控制器核对单次 2³² EU 补电。直接连接 AE2 GTPowerSink 仍遵守该设备自身的 int 接口限制。 |

[原始实机报告](../logs/latest-fieldtest-result.txt) · [展台](../logs/screenshots/cable-150.png) · [近照](../logs/screenshots/cable-220.png) · [背包](../logs/screenshots/cable-180.png) · [无线管理页](../logs/screenshots/cable-260.png)

Standards 共 4 条建议，重点是 NEI 故障诊断。Spec 共 2 项，重点是大额 ME 补电的 32 位上限。六项均已修改。
