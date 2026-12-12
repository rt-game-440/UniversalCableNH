package com.gtnh.universalcable.upgrade;

import java.util.List;

/**
 * 背包与 ME 网络存储适配器抽象，隔离 Minecraft / AE2 实现，便于在纯 JUnit 中完整测试原子扣/退与回滚逻辑。
 */
public interface InventoryAdapter {

    final class MeExtractionRecord {

        private final int sourceIndex;
        private final int extractedCount;

        public MeExtractionRecord(int sourceIndex, int extractedCount) {
            this.sourceIndex = sourceIndex;
            this.extractedCount = extractedCount;
        }

        public int sourceIndex() { return sourceIndex; }
        public int extractedCount() { return extractedCount; }
    }

    /** 统计玩家背包内匹配物品的总数（只读）。 */
    int countInventory(UpgradeTransactionEngine.UpgradeItemKey key);

    /** 从玩家背包实际扣除最多 {@code amount} 个物品，返回实际扣除数量。 */
    int extractFromInventory(UpgradeTransactionEngine.UpgradeItemKey key, int amount);

    /** 尝试将 {@code amount} 个物品放入玩家背包，返回实际放入数量。 */
    int insertToInventory(UpgradeTransactionEngine.UpgradeItemKey key, int amount);

    /** 跨所有去重可用 ME 网络模拟提取，最多返回 {@code maxAmount}。 */
    int simulateExtractFromMe(UpgradeTransactionEngine.UpgradeItemKey key, int maxAmount);

    /** 跨所有去重可用 ME 网络实际提取最多 {@code amount} 个物品，按来源记录提取明细便于回滚。 */
    List<MeExtractionRecord> extractFromMe(UpgradeTransactionEngine.UpgradeItemKey key, int amount);

    /** 发生并发不足时回滚已从 ME 网络扣出的物品（无法退回原网络的部分由调用方兜底给玩家）。 */
    int rollbackMe(UpgradeTransactionEngine.UpgradeItemKey key, List<MeExtractionRecord> records);

    /** 尝试将 {@code amount} 个返还物品存入可用 ME 网络，返回实际存入数量。 */
    int insertToMe(UpgradeTransactionEngine.UpgradeItemKey key, int amount);

    /** 将溢出物品掉落在玩家脚下。 */
    void dropAtPlayer(UpgradeTransactionEngine.UpgradeItemKey key, int amount);

    /** 同步玩家背包状态到客户端。 */
    void syncInventory();
}
