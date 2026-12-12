# Universal Cable NH — Agent Notes

- **JDK 8 via Jabel**: 编译目标为 Java 8 字节码；标准库仅使用 JDK 8 API（集合用 `Arrays.asList` / `Collections.*`，文件读取用 `Files.readAllBytes`），值对象使用 `final class`（或在 `record` 上标注 `@Desugar`）。
- **Forge 1.7.10 右键交互**: `Item.onItemUseFirst` 在 `world.isRemote == true` 时返回 `false` 以便客户端发送 `C08PacketPlayerBlockPlacement`，仅在服务端拦截并返回 `true`；客户端挥手反馈放在 `onItemUse`。（由 `ModGuardrailsTest` 自动校验。）
- **查依赖 API**: 优先运行 `scripts/javap_dep.ps1 <ClassName> [-Filter <Regex>] [-Bytecode]`（复用 `build/classes/java/patchedMc` 与 `dependencies.gradle` 精确缓存）；源码参考见 `build/gt-src.jar` 与 `build/ae-src.jar`。
- **构建与验证**:
  - 最小构建与单测：`.\gradlew.bat test build --no-daemon`
  - 实机自动化回归：`scripts/run_fieldtest.ps1`（需先关闭运行中的测试客户端）
  - 实机性能剖析：`scripts/run_fieldtest.ps1 -ExtraJvmArgs "-XX:StartFlightRecording=filename=<路径>.jfr,settings=profile,dumponexit=true"`，再用实例 JRE 的 `jfr print --events jdk.ExecutionSample` 汇总；T50 为 AE2 寻路耗时基准（万用 vs 原版致密，耗时比上限 1.5）
  - AE2 寻路性能复测：`scripts/run_pathing_bench.ps1 [-Rounds 3] [-SkipBuild] [-Jfr]`，多轮跑实机回归并汇总 T50（完整寻路，万用 vs 原版致密）与 T52（叶子设备增量更新 vs 完整重算）到 `logs/pathing-bench/<时间>.md`；结论与历史数据见 `docs/ae2-pathing-performance.md`
  - 部署并启动试玩客户端：`scripts/launch_client.ps1`
- **历史审查记录**: 架构与审查基线见 `docs/phase-3-review.md`、`docs/phase-4-review.md`。
