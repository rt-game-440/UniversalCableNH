<div align="center">

# Universal Cable NH

**All-in-one power & ME networking for GTNH 2.9.x: lossless unlimited-current adaptive GTEU, 1-channel unlimited AE2, cross-dimensional wireless links & a 1-channel ME Universal IO Hatch.**

[简体中文](README.md) | **English**

[![Build and test](https://github.com/rt-game-440/UniversalCableNH/actions/workflows/build-and-test.yml/badge.svg)](https://github.com/rt-game-440/UniversalCableNH/actions/workflows/build-and-test.yml)
![Minecraft 1.7.10](https://img.shields.io/badge/Minecraft-1.7.10-62B47A?logo=minecraft&logoColor=white)
![GTNH 2.9.x](https://img.shields.io/badge/GTNH-2.9.x-F59E0B)
[![License: LGPL-3.0](https://img.shields.io/badge/License-LGPL--3.0-blue.svg)](LICENSE)

<br>

<img src="docs/images/cable-showcase.png" alt="Universal Cable NH 8-tier translucent glass superconductor cables showcase" width="840">

</div>

---

## Table of Contents

- [Features](#features)
- [Screenshots](#screenshots)
- [Tiers & Recipes](#tiers--recipes)
- [Requirements & Installation](#requirements--installation)
- [Configuration](#configuration)
- [Notes & Known Boundaries](#notes--known-boundaries)
- [Building from Source](#building-from-source)
- [License](#license)

---

## Features

### 1. Wired Universal Superconductor Cables (IV – UMV)

- **Lossless & Unlimited Current**: Covers all 8 GTNH superconductor tiers (`IV` through `UMV`) with zero cable loss and no current cap or over-amperage burnout—throughput is bounded only by your generators, demand, and receiver interfaces.
- **Built-in Active Transformer**: Automatically adapts voltage to any lower-tier receiver without exploding machines, while preserving GregTech's **over-voltage** and **mixed-tier burnout** rules.
- **1-Channel AE2 Aggregation + Automatic ME Powering**:
  - Any connected run of universal cables consumes only **1 upstream AE2 channel** while hosting an **unlimited number** of ME devices.
  - Acts as a built-in energy acceptor: surplus power automatically tops up the connected ME network according to actual demand (pure power-only runs draw zero idle AE).
- **Native AE2 Cable Part Hosting**: Built directly on GT `MTECable`. Right-click any free side with any AE2 cable part supporting `BusSupport.CABLE` (terminals, crafting/pattern terminals, buses, flat interfaces, P2P tunnels, level emitters—37 part types verified in GTNH 2.9.0) to attach it, and sneak + AE wrench to remove it.
- **Translucent Glass Aesthetics & GT Interactions**: 2/16 tier-colored core inside a 4/16 translucent glass jacket; follows GT Wire Cutter side toggling and GT paint color isolation.

### 2. Cross-Dimensional Wireless Universal Transceivers & Linker (IV – UMV)

- **Cross-Dimensional GTEU + AE2**: Transceivers bound to the same channel automatically link across dimensions for both **unlimited-current adaptive GTEU** and **1-channel unlimited AE2**.
- **Optional Adaptive RF Output**: Can feed adjacent RF consumers using GT's EU-to-RF conversion ratio (configurable).
- **ModularUI Management & Access Control**: Right-click to configure channel names, toggle **Public / Private** permissions, and inspect live EU/t throughput, online node count, and hosted AE2 devices.
- **Wireless Universal Linker**: Craftable at IV tier; **Sneak + Right-Click** a transceiver to copy its channel and **Right-Click** another to bind.

### 3. 1-Channel ME Universal IO Hatch

- **4-in-1 on a Single Channel**: Combines **Advanced Stocking Input Bus (ME)**, **Advanced Stocking Input Hatch (ME)**, **Output Bus (ME)**, and **Output Hatch (ME)** into one multiblock hatch sharing a single block, grid node, and **1 AE2 channel**.
- **Independent 3-Color Controls**: Configure separate color groups for **Item Input**, **Fluid Input**, and **Casing / AE Connection** directly in the ModularUI 2 hub (Left-click: next, Right-click: previous, Middle-click: clear). Mismatched colors never mix; unpainted slots remain shared.
- **Flexible Side Connection & Offline Buffering**: Toggle **Front-only / All-sides** AE connection in GUI or via Wire Cutter. Item and fluid outputs have independent storage cell slots, filters, cache modes, space checks, and priorities (default buffer: `1,600` items / `128,000 L` fluid), safely retaining contents across disconnects, cell swaps, and wrenching.
- **Native Multiblock Support**: Registers per explicitly allowed hatch role (e.g. Large Chemical Reactor, Distillation Tower layer outputs) with **no Twist Space Technology (TST) required**.

### 4. Mod Integration

- Full **WAILA** tooltips (EU/t throughput, ME online status & hosted devices, wireless channel/mode/nodes) and **NEI** recipe integration.
- Complete **English** and **Simplified Chinese (`zh_CN`)** localization across items, tooltips, GUIs, and WAILA.

---

## Screenshots

| 8-Tier Translucent Glass Superconductor Cables | Direct AE2 Part Mounting & Dyed Branches |
| :---: | :---: |
| ![8-tier universal cables](docs/images/cable-showcase.png) | ![AE2 crafting terminal mounted on cable](docs/images/cable-ae2-parts.png) |
| **Wireless Universal Transceiver GUI** | **ME Universal IO Hatch Hub (MUI2)** |
| ![Wireless transceiver GUI](docs/images/wireless-gui.png) | ![ME Universal IO Hatch GUI](docs/images/universal-io-hatch.png) |

---

## Tiers & Recipes

### Voltage Tiers (IV – UMV)

| Tier | Max Voltage | Superconductor Material | Assembler EU/t (Cable) | Assembler EU/t (Wireless) |
| :---: | :---: | :--- | :---: | :---: |
| **IV** | `8,192 V` | `SuperconductorIV` | `2,048 EU/t` | `8,192 EU/t` |
| **LuV** | `32,768 V` | `SuperconductorLuV` | `8,192 EU/t` | `32,768 EU/t` |
| **ZPM** | `131,072 V` | `SuperconductorZPM` | `32,768 EU/t` | `131,072 EU/t` |
| **UV** | `524,288 V` | `SuperconductorUV` | `131,072 EU/t` | `524,288 EU/t` |
| **UHV** | `2,097,152 V` | `SuperconductorUHV` | `524,288 EU/t` | `2,097,152 EU/t` |
| **UEV** | `8,388,608 V` | `SuperconductorUEV` | `2,097,152 EU/t` | `8,388,608 EU/t` |
| **UIV** | `33,554,432 V` | `SuperconductorUIV` | `8,388,608 EU/t` | `33,554,432 EU/t` |
| **UMV** | `134,217,728 V` | `SuperconductorUMV` | `33,554,432 EU/t` | `134,217,728 EU/t` |

### Recipes

| Item | Method | Ingredients | Duration | Output |
| :--- | :---: | :--- | :---: | :---: |
| **Universal Superconductor Cable** | Assembler (Circuit `1`) | 1× matching 2x Superconductor Wire + 2× AE2 Dense Cable (Fluix/Transparent) + `144 mB` Molten Soldering Alloy | `5s` (`100t`) | `4×` (configurable) |
| **Wireless Universal Transceiver** | Assembler (Circuit `2`) | 2× matching Universal Cable + 1× matching Emitter + 1× matching Sensor + 4× AE2 Dense Cable + `576 mB` Molten Soldering Alloy | `10s` (`200t`) | `1×` |
| **Wireless Universal Linker** | Assembler (Circuit `3`) | 1× IV Emitter + 1× IV Universal Cable + 1× AE2 Dense Cable + `144 mB` Molten Soldering Alloy (`1,920 EU/t`) | `5s` (`100t`) | `1×` |
| **ME Universal IO Hatch** | Shapeless Crafting | 1× Adv. Stocking Input Bus (ME) + 1× Adv. Stocking Input Hatch (ME) + 1× Output Bus (ME) + 1× Output Hatch (ME) | Instant | `1×` |

> [!TIP]
> Crafting the **ME Universal IO Hatch** validates ingredient NBT: basic ME buses/hatches are not accepted, and ingredients containing stored items/fluids or machine configuration NBT are rejected to prevent accidental data loss.

---

## Requirements & Installation

- **Minecraft**: `1.7.10` (Forge `10.13.4.1614`)
- **Target Modpack**: **GTNH 2.9.x** (verified on GTNH 2.9.0 with `GT5-Unofficial 5.09.54.265`, `AE2 rv3-beta-1095-GTNH`, `GTNHLib 0.12.18`, `ModularUI2 2.4.7` across 47 automated in-game field tests)
- **Required Dependencies**: `GregTech 5 Unofficial`, `Applied Energistics 2 (GTNH)`, `GTNHLib`, `UniMixins`
- **Optional Integrations**: `ModularUI 2` (ME Universal IO Hatch UI), `WAILA`

### Installation

1. Download the obfuscated mod JAR (`gtnhuniversalcable-<version>.jar`, **not** `-dev.jar` or `-sources.jar`) from [GitHub Actions artifacts](https://github.com/rt-game-440/UniversalCableNH/actions/workflows/build-and-test.yml) (or future [Releases](https://github.com/rt-game-440/UniversalCableNH/releases)), or build it from source below.
2. Place the JAR into the `mods/` directory on both client and server.
3. Launch the game; `config/gtnhuniversalcable.cfg` is generated automatically on first run.

---

## Configuration

Settings live in `config/gtnhuniversalcable.cfg`:

| Key | Category | Default | Description |
| :--- | :---: | :---: | :--- |
| `cableRecipeOutputMultiplier` | `recipes` | `4` | Universal cables produced per matching 2x superconductor wire (`1–64`). |
| `enableBurnoutFireEffect` | `general` | `true` | Spawn fire and sound effects when cables or transceivers burn out. |
| `enableRFOutput` | `general` | `true` | Allow wireless transceivers to adaptively power adjacent RF blocks. |
| `wirelessIdlePowerAE` | `wireless` | `2.0` | Base idle AE drain per wireless transceiver (`AE/t`). |
| `cableMteIdBase` | `general` | `32100` | Starting GT MetaTileEntity ID for cables (reserves 40 consecutive IDs, including legacy slots). |
| `ioHatchId` | `general` | `32140` | GT MetaTileEntity ID for the ME Universal IO Hatch. |

> [!WARNING]
> If an ID conflicts with another custom mod, change `cableMteIdBase` or `ioHatchId` **before placing any blocks in your world**. Never change these IDs in an existing save.

---

## Notes & Known Boundaries

- **Mixed-Tier Burnout**: Directly connecting different voltage tiers burns the lower-tier cable; attached AE2 parts and their contents drop safely according to AE2 rules.
- **Per-Side Exclusivity**: A single cable side cannot hold both an AE2 part and an active GT/ME connection or GT cover. Disconnect the side with a Wire Cutter first before placing a part.
- **Legacy Cable ID Compatibility**: Previously placed 1x / 2x / 4x / 8x / 16x cables remain functional without world migration, share the unified 6/16 hitbox, and drop the canonical tier cable when broken.
- **Assembly Line Ambiguous End Slot**: Where an optional Assembly Line slot accepts both an input bus and an output bus, GT's native registration prioritizes input. Keep a standard Output Bus if you need an explicit output-only termination there.
- **GT-to-AE Color Mapping**: Cable and hatch colors follow GT's dye-index-to-AEColor mapping; saves upgraded from early builds that relied on inverted colors may need repainting.

---

## Building from Source

Requires a JDK compatible with RetroFuturaGradle (see `.java-version`).

```bash
# Run JUnit tests and build the obfuscated mod JAR
./gradlew test reobfJar
```

The built mod JAR will be output to `build/libs/gtnhuniversalcable-<version>.jar`.

On Windows, automated in-game field testing against a local PrismLauncher GTNH 2.9.x instance can be triggered via:

```powershell
$env:PRISM_ROOT = "C:\Path\To\PrismLauncher"
powershell -ExecutionPolicy Bypass -File scripts/run_fieldtest.ps1 -IOReport
```

---

## License

Copyright © 2026 [rt-game-440](https://github.com/rt-game-440)

Licensed under the **[GNU Lesser General Public License v3.0 (LGPL-3.0)](LICENSE)**. Built on the [GTNewHorizons](https://github.com/GTNewHorizons) modding toolchain and ecosystem.
