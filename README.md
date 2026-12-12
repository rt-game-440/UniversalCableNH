<div align="center">

# Universal Cable NH · GTNH 万用线缆

**专为 GTNH 2.9.x 打造的线电合一解决方案：零线损无限电流自适应变压 GTEU · 单频道无限设备 AE2 · 跨维度无线互联 · 四合一单频道 ME 万用 IO 仓**

**简体中文** | [English](README_EN.md)

[![Build and test](https://github.com/rt-game-440/UniversalCableNH/actions/workflows/build-and-test.yml/badge.svg)](https://github.com/rt-game-440/UniversalCableNH/actions/workflows/build-and-test.yml)
![Minecraft 1.7.10](https://img.shields.io/badge/Minecraft-1.7.10-62B47A?logo=minecraft&logoColor=white)
![GTNH 2.9.x](https://img.shields.io/badge/GTNH-2.9.x-F59E0B)
[![License: LGPL-3.0](https://img.shields.io/badge/License-LGPL--3.0-blue.svg)](LICENSE)

<br>

<img src="docs/images/cable-showcase.png" alt="Universal Cable NH 8 档半透明玻璃万用超导线缆展台" width="840">

</div>

---

## 目录

- [核心特性](#核心特性)
- [实机预览](#实机预览)
- [电压规格与合成配方](#电压规格与合成配方)
- [环境要求与安装](#环境要求与安装)
- [配置文件说明](#配置文件说明)
- [使用须知与已知边界](#使用须知与已知边界)
- [自行构建与开发测试](#自行构建与开发测试)
- [开源协议](#开源协议)

---

## 核心特性

### 1. 有线万用超导线缆（IV ~ UMV）

- **零线损 · 电流无限制**：覆盖 GTNH 全部 8 档超导线（`IV` 至 `UMV`），无额定电流上限与过流烧毁，实际吞吐仅受电源、负载与接收端接口能力约束。
- **内置有源自适应变压**：自动匹配任意下游接收端电压等级，无需额外变压器即可安全给低压机器供电，绝不因降压炸机；同时保留 GT 的**过压**与**混压直连烧毁**规则。
- **单频道 AE2 汇聚 + 自带 ME 补电**：
  - 相互连通的万用线缆整组仅占用上游 **1 个 AE2 频道**，可挂载**无限数量** ME 设备。
  - 线缆自带能源接收功能：供电剩余电量会按 AE2 换算比自动按缺口注入所在 ME 网络（纯供电线路不耗电）。
- **直接挂载 AE2 侧面部件**：基于 GT `MTECable` 宿主架构，可直接用任意支持线缆宿主的 AE2 侧面部件（终端、合成终端、样板终端、输入/输出/存储总线、平面接口、P2P 通道、标准发信器等，GTNH 2.9.0 实测支持 37 种）右键安装至线缆空闲面，潜行使用 AE 扳手拆卸。
- **半透明玻璃外观与原生 GT 交互**：采用 2/16 格电压色内芯 + 4/16 格半透明玻璃外壳静态渲染；遵循 GT 剪线钳九宫格控制连接面，支持喷漆染色与网络隔离。

### 2. 跨维度无线万用收发器与绑定器（IV ~ UMV）

- **跨维度双网无线互联**：同名无线频道自动跨维度同步传输 **GTEU（无电流限制、自适应变压）** 与 **AE2（单频道承载无限设备）**。
- **可选 RF 自适应输出**：默认支持向相邻 RF 设备按 GT 换算比自适应输出电力（可在配置中关闭）。
- **可视管理面板与权限隔离**：右键收发器打开 ModularUI 管理面板，支持编辑频道名、切换**公共 / 私有**权限，并实时查看吞吐量、在线节点数与 AE2 承载设备数。
- **无线万用网络绑定器**：IV 阶段即可制作；**潜行右键**收发器复制频道，**普通右键**粘贴绑定，快速铺设大规模无线节点。

### 3. 单频道 ME 万用 IO 仓（ME Universal IO Hatch）

- **四合一 · 仅占 1 频道**：将**进阶 ME 物品输入总线**、**进阶 ME 流体输入仓**、**ME 物品输出总线**、**ME 流体输出仓**整合进单个多方块仓室，四个角色共享同一个方块、节点与 **1 个 AE2 频道**。
- **三色独立控制**：在 ModularUI 2 主面板中，支持分别配置**物品输入组颜色**、**流体输入组颜色**与**外壳 / AE 接线颜色**（左键切换、右键反向、中键清除），异色输入互不混配，未染色默认共享。
- **灵活接线与断网保护**：支持在 GUI 或使用剪线钳切换**仅正面 / 六面** AE 接线；两路输出具备独立元件槽、过滤、缓存模式、空间检查与优先级（默认缓存 `1600` 件物品 / `128,000 L` 流体），断网暂存、重连续传，拆装与换盘不丢库存。
- **原生多方块接入**：按明确允许的角色自动登记，支持大型化反、蒸馏塔（逐层输出）等标准多方块结构，**无需安装 Twist Space Technology (TST)**。

### 4. 生态集成

- 完整支持 **WAILA**（实时展示线缆吞吐、ME 在线状态与承载设备数、无线频道/权限/节点数）与 **NEI** 合成查询。
- 全界面、工具提示与 WAILA 文本提供完整**简体中文 / English** 双语本地化。

---

## 实机预览

| 8 档半透明玻璃超导线缆展台 | 线缆直挂 AE2 部件与染色分支 |
| :---: | :---: |
| ![8 档万用超导线缆](docs/images/cable-showcase.png) | ![直挂 AE2 合成终端与分支](docs/images/cable-ae2-parts.png) |
| **无线万用收发器管理界面** | **ME 万用 IO 仓主面板（MUI2）** |
| ![无线万用收发器 GUI](docs/images/wireless-gui.png) | ![ME 万用 IO 仓主面板](docs/images/universal-io-hatch.png) |

---

## 电压规格与合成配方

### 电压档位一览（IV ~ UMV）

| 电压等级 | 最高承受电压 | 对应超导材料 | 组装机电压（有线） | 组装机电压（无线） |
| :---: | :---: | :--- | :---: | :---: |
| **IV** | `8,192 V` | `SuperconductorIV` | `2,048 EU/t` | `8,192 EU/t` |
| **LuV** | `32,768 V` | `SuperconductorLuV` | `8,192 EU/t` | `32,768 EU/t` |
| **ZPM** | `131,072 V` | `SuperconductorZPM` | `32,768 EU/t` | `131,072 EU/t` |
| **UV** | `524,288 V` | `SuperconductorUV` | `131,072 EU/t` | `524,288 EU/t` |
| **UHV** | `2,097,152 V` | `SuperconductorUHV` | `524,288 EU/t` | `2,097,152 EU/t` |
| **UEV** | `8,388,608 V` | `SuperconductorUEV` | `2,097,152 EU/t` | `8,388,608 EU/t` |
| **UIV** | `33,554,432 V` | `SuperconductorUIV` | `8,388,608 EU/t` | `33,554,432 EU/t` |
| **UMV** | `134,217,728 V` | `SuperconductorUMV` | `33,554,432 EU/t` | `134,217,728 EU/t` |

### 合成配方

| 物品 | 制作方式 | 配方材料 | 耗时 | 产出 |
| :--- | :---: | :--- | :---: | :---: |
| **各档万用超导线缆** | 组装机（电路 `1`） | 1× 同级 2x 超导线 + 2× AE2 透明致密线缆 + `144 mB` 熔融焊锡合金 | `5s` (`100t`) | `4×`（可配置） |
| **各档无线万用收发器** | 组装机（电路 `2`） | 2× 同级万用超导线缆 + 1× 同级发射器 + 1× 同级传感器 + 4× AE2 透明致密线缆 + `576 mB` 熔融焊锡合金 | `10s` (`200t`) | `1×` |
| **无线万用网络绑定器** | 组装机（电路 `3`） | 1× IV 发射器 + 1× IV 万用超导线缆 + 1× AE2 透明致密线缆 + `144 mB` 熔融焊锡合金（`1,920 EU/t`） | `5s` (`100t`) | `1×` |
| **ME 万用 IO 仓** | 工作台无序合成 | 进阶存储输入总线 (ME) + 进阶存储输入仓 (ME) + 输出总线 (ME) + 输出仓 (ME) 各 `1×` | 即时 | `1×` |

> [!TIP]
> 合成 **ME 万用 IO 仓** 时会自动校验原料 NBT：基础版仓室不可替代，且带有非空库存/配置数据的原料将被拒绝合成，防止误吞已存物品或流体。

---

## 环境要求与安装

- **Minecraft**：`1.7.10`（Forge `10.13.4.1614`）
- **目标整合包**：**GTNH 2.9.x**（已基于 GTNH 2.9.0：`GT5-Unofficial 5.09.54.265`、`AE2 rv3-beta-1095-GTNH`、`GTNHLib 0.12.18`、`ModularUI2 2.4.7` 完成全量 47 项实机验证）
- **必需前置**：`GregTech 5 Unofficial`、`Applied Energistics 2 (GTNH)`、`GTNHLib`、`UniMixins`
- **可选集成**：`ModularUI 2`（ME 万用 IO 仓面板）、`WAILA`

### 安装方式

1. 从 [GitHub Actions 构建产物](https://github.com/rt-game-440/UniversalCableNH/actions/workflows/build-and-test.yml)（或后续 [Releases](https://github.com/rt-game-440/UniversalCableNH/releases) 页面）获取正式模组包 `gtnhuniversalcable-<version>.jar`（**请勿**选择 `-dev.jar` 或 `-sources.jar`），或按下方步骤自行编译。
2. 将 JAR 文件放入客户端与服务端的 `mods/` 目录。
3. 启动游戏即可；首次运行会自动生成 `config/gtnhuniversalcable.cfg`。

---

## 配置文件说明

配置文件位于 `config/gtnhuniversalcable.cfg`：

| 配置项 | 分类 | 默认值 | 说明 |
| :--- | :---: | :---: | :--- |
| `cableRecipeOutputMultiplier` | `recipes` | `4` | 每根同级 2x 超导线可合成的万用线缆数量（`1–64`）。 |
| `enableBurnoutFireEffect` | `general` | `true` | 线缆或收发器因过压/混压烧毁时是否产生火焰与音效。 |
| `enableRFOutput` | `general` | `true` | 是否允许无线万用收发器向相邻 RF 设备自适应输出电力。 |
| `wirelessIdlePowerAE` | `wireless` | `2.0` | 每个无线万用收发器的基础 AE 静态耗电（`AE/t`）。 |
| `cableMteIdBase` | `general` | `32100` | 万用线缆在 GT MetaTileEntity 表中的起始 ID（连续占用 40 个，含旧规格兼容位）。 |
| `ioHatchId` | `general` | `32140` | ME 万用 IO 仓占用的 GT MetaTileEntity ID。 |

> [!WARNING]
> 若与其他魔改模组发生 GT ID 冲突，请在**首次放置方块前**修改 `cableMteIdBase` 或 `ioHatchId`；已有存档切勿修改，否则已放置的线缆或仓室会错位变为其他机器。

---

## 使用须知与已知边界

- **混压烧毁规则**：不同电压等级的万用线缆直连会烧毁低电压一侧线缆；烧毁时已安装的 AE2 部件及其内容物会按 AE2 规则安全掉落。
- **部件与直连互斥**：万用线缆的单个面不能同时安装 AE2 部件与开通 GT/ME 直连或 GT 覆盖板；若该面已有直连，请先用剪线钳断开后再安装部件。
- **旧版规格无缝兼容**：曾经放置过的 1x / 2x / 4x / 8x / 16x 旧 ID 线缆无需拆装即可继续运行，统一采用 6/16 格碰撞箱，拆下后自动掉落对应档位的正式万用线缆。
- **装配线双义末端**：在装配线同时允许输入总线与输出总线的可选末端位置，GT 原生逻辑会优先匹配输入总线；若需显式终止或固定输出角色，建议在该位保留原生输出总线。
- **GT 染色换算**：万用线缆与 ME 万用 IO 仓均按 GT 色表正确映射至 AE2 颜色；从早期版本升级且曾用反色连接的旧存档可能需要重新喷漆一次。

---

## 自行构建与开发测试

需要安装兼容 RetroFuturaGradle 的 JDK（见 `.java-version` / GTNH 构建规范）。

```bash
# 运行 JUnit 单元测试并构建正式混淆 JAR
./gradlew test reobfJar
```

构建完成后，正式模组位于 `build/libs/gtnhuniversalcable-<version>.jar`。

Windows 下如需对接本地 PrismLauncher GTNH 2.9.x 实例执行全自动实机验收，可指定 `PRISM_ROOT` 环境变量后运行：

```powershell
$env:PRISM_ROOT = "你的 PrismLauncher 根目录"
powershell -ExecutionPolicy Bypass -File scripts/run_fieldtest.ps1 -IOReport
```

更多阶段设计与代码评审记录可参阅 [plan.md](plan.md)、[docs/phase-3-review.md](docs/phase-3-review.md) 与 [docs/phase-4-review.md](docs/phase-4-review.md)。

---

## 开源协议

Copyright © 2026 [rt-game-440](https://github.com/rt-game-440)

本项目基于 **[GNU Lesser General Public License v3.0 (LGPL-3.0)](LICENSE)** 开源发布。致谢 [GTNewHorizons](https://github.com/GTNewHorizons) 社区与构建工具链支持。
