package com.gtnh.universalcable.upgrade;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.gtnh.universalcable.network.CableTier;

/**
 * 生存/创造模式万用升级的纯逻辑原子事务引擎：
 * <ol>
 * <li>预检（只读）：统计背包与去重 ME 网络的可用目标物品；不足则精确报告缺口并拒绝执行；</li>
 * <li>扣除 + 回滚：优先扣背包，再按序扣 ME 网络；若实际扣除因并发变动不足，立即完整回滚并中止；</li>
 * <li>执行热升级回调；</li>
 * <li>返还旧等级物品：优先入背包 -> 溢出入可用 ME 网络 -> 仍溢出掉落在玩家脚下。</li>
 * </ol>
 */
public final class UpgradeTransactionEngine {

    public enum TargetItemType {
        CABLE,
        WIRELESS_TRANSCEIVER
    }

    public static final class UpgradeItemKey {

        private final TargetItemType type;
        private final CableTier tier;

        public UpgradeItemKey(TargetItemType type, CableTier tier) {
            this.type = type;
            this.tier = tier;
        }

        public TargetItemType type() { return type; }
        public CableTier tier() { return tier; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof UpgradeItemKey other)) return false;
            return type == other.type && tier == other.tier;
        }

        @Override
        public int hashCode() {
            return 31 * (type == null ? 0 : type.hashCode()) + (tier == null ? 0 : tier.hashCode());
        }
    }

    public static final class PreviewStock {

        private final int required;
        private final int inInventory;
        private final int inMe;
        private final int missing;

        public PreviewStock(int required, int inInventory, int inMe, int missing) {
            this.required = required;
            this.inInventory = inInventory;
            this.inMe = inMe;
            this.missing = missing;
        }

        public int required() { return required; }
        public int inInventory() { return inInventory; }
        public int inMe() { return inMe; }
        public int missing() { return missing; }
    }

    public enum Status {
        SUCCESS,
        NO_OP,
        INSUFFICIENT_MATERIALS,
        CONCURRENT_EXTRACT_FAILED
    }

    public static final class TransactionResult {

        private final Status status;
        private final int required;
        private final int takenFromInventory;
        private final int takenFromMe;
        private final int missing;
        private final int returnedToInventory;
        private final int returnedToMe;
        private final int dropped;
        private final Map<CableTier, Integer> returnedByTier;

        public TransactionResult(Status status, int required, int takenFromInventory, int takenFromMe, int missing,
            int returnedToInventory, int returnedToMe, int dropped, Map<CableTier, Integer> returnedByTier) {
            this.status = status;
            this.required = required;
            this.takenFromInventory = takenFromInventory;
            this.takenFromMe = takenFromMe;
            this.missing = missing;
            this.returnedToInventory = returnedToInventory;
            this.returnedToMe = returnedToMe;
            this.dropped = dropped;
            this.returnedByTier = returnedByTier;
        }

        public Status status() { return status; }
        public int required() { return required; }
        public int takenFromInventory() { return takenFromInventory; }
        public int takenFromMe() { return takenFromMe; }
        public int missing() { return missing; }
        public int returnedToInventory() { return returnedToInventory; }
        public int returnedToMe() { return returnedToMe; }
        public int dropped() { return dropped; }
        public Map<CableTier, Integer> returnedByTier() { return returnedByTier; }

        public boolean isSuccess() {
            return status == Status.SUCCESS;
        }
    }

    private UpgradeTransactionEngine() {}

    /** 只读预检库存与缺口。 */
    public static PreviewStock preview(UpgradeItemKey targetKey, int requiredCount, boolean creativeMode,
        InventoryAdapter adapter) {
        if (requiredCount <= 0) {
            return new PreviewStock(0, 0, 0, 0);
        }
        int inInv = Math.max(0, adapter.countInventory(targetKey));
        int inMe = Math.max(0, adapter.simulateExtractFromMe(targetKey, requiredCount));
        if (creativeMode) {
            return new PreviewStock(requiredCount, inInv, inMe, 0);
        }
        long available = (long) inInv + inMe;
        int missing = available >= requiredCount ? 0 : (int) (requiredCount - available);
        return new PreviewStock(requiredCount, inInv, inMe, missing);
    }

    /** 执行原子升级事务。 */
    public static TransactionResult execute(boolean creativeMode, UpgradeItemKey targetKey,
        Map<CableTier, Integer> oldTierCounts, InventoryAdapter adapter, Runnable hotSwapAction) {
        EnumMap<CableTier, Integer> returns = new EnumMap<>(CableTier.class);
        int required = 0;
        if (oldTierCounts != null) {
            for (Map.Entry<CableTier, Integer> entry : oldTierCounts.entrySet()) {
                int count = entry.getValue() == null ? 0 : entry.getValue();
                if (count > 0 && entry.getKey() != null && entry.getKey() != targetKey.tier()) {
                    returns.merge(entry.getKey(), count, Integer::sum);
                    required += count;
                }
            }
        }
        if (required <= 0) {
            return new TransactionResult(
                Status.NO_OP,
                0,
                0,
                0,
                0,
                0,
                0,
                0,
                Collections.emptyMap());
        }

        if (creativeMode) {
            hotSwapAction.run();
            return new TransactionResult(
                Status.SUCCESS,
                required,
                0,
                0,
                0,
                0,
                0,
                0,
                Collections.emptyMap());
        }

        // 阶段 1：只读预检
        PreviewStock stock = preview(targetKey, required, false, adapter);
        if (stock.missing() > 0) {
            return new TransactionResult(
                Status.INSUFFICIENT_MATERIALS,
                required,
                0,
                0,
                stock.missing(),
                0,
                0,
                0,
                Collections.emptyMap());
        }

        // 阶段 2：优先从背包扣除，不足再从 ME 网络提取（含并发失败回滚）
        int wantFromInv = Math.min(stock.inInventory(), required);
        int takenFromInv = wantFromInv > 0 ? adapter.extractFromInventory(targetKey, wantFromInv) : 0;
        int stillNeeded = required - takenFromInv;

        List<InventoryAdapter.MeExtractionRecord> meRecords = stillNeeded > 0
            ? adapter.extractFromMe(targetKey, stillNeeded)
            : Collections.emptyList();
        int takenFromMe = 0;
        for (InventoryAdapter.MeExtractionRecord r : meRecords) {
            takenFromMe += r.extractedCount();
        }

        if (takenFromInv + takenFromMe < required) {
            int shortBy = required - (takenFromInv + takenFromMe);
            // 完整回滚：先尽量原路退回 ME，再把剩余退回背包/掉落，最后把背包扣掉的退回背包/掉落
            int meUnreturned = takenFromMe > 0 ? Math.max(0, takenFromMe - adapter.rollbackMe(targetKey, meRecords)) : 0;
            int toRefundPlayer = takenFromInv + meUnreturned;
            if (toRefundPlayer > 0) {
                int putBack = adapter.insertToInventory(targetKey, toRefundPlayer);
                int overflow = toRefundPlayer - putBack;
                if (overflow > 0) {
                    adapter.dropAtPlayer(targetKey, overflow);
                }
            }
            adapter.syncInventory();
            return new TransactionResult(
                Status.CONCURRENT_EXTRACT_FAILED,
                required,
                0,
                0,
                shortBy,
                0,
                0,
                0,
                Collections.emptyMap());
        }

        // 阶段 3：执行原地零中断热升级
        hotSwapAction.run();

        // 阶段 4：返还旧等级物品（背包 -> ME 网络 -> 掉落脚下）
        int returnedInv = 0;
        int returnedMe = 0;
        int dropped = 0;
        for (Map.Entry<CableTier, Integer> entry : returns.entrySet()) {
            UpgradeItemKey oldKey = new UpgradeItemKey(targetKey.type(), entry.getKey());
            int rem = entry.getValue();

            int intoInv = adapter.insertToInventory(oldKey, rem);
            returnedInv += intoInv;
            rem -= intoInv;

            if (rem > 0) {
                int intoMe = adapter.insertToMe(oldKey, rem);
                returnedMe += intoMe;
                rem -= intoMe;
            }
            if (rem > 0) {
                adapter.dropAtPlayer(oldKey, rem);
                dropped += rem;
            }
        }
        adapter.syncInventory();

        return new TransactionResult(
            Status.SUCCESS,
            required,
            takenFromInv,
            takenFromMe,
            0,
            returnedInv,
            returnedMe,
            dropped,
            Collections.unmodifiableMap(returns));
    }
}
