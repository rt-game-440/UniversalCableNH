package com.gtnh.universalcable.upgrade;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

import com.gtnh.universalcable.network.CableTier;

/**
 * 一次万用升级操作的只读预览快照，供 ModularUI2 面板展示与服务端校验共用。
 */
public final class UpgradePlan {

    public enum TargetKind {
        CABLE_LINE,
        WIRELESS_CHANNEL,
        WIRELESS_SINGLE
    }

    public final TargetKind kind;
    public final String channelName;
    public final CableTier currentTier;
    public final CableTier targetTier;
    public final int onlineNodes;
    public final int unloadedNodes;
    public final int totalNodes;
    public final int requiredCount;
    public final Map<CableTier, Integer> returnCounts;
    public final int inInventory;
    public final int inMe;
    public final int missingCount;
    public final boolean hasAccess;
    public final boolean creativeMode;
    public final int connectedMeCount;

    public UpgradePlan(TargetKind kind, String channelName, CableTier currentTier, CableTier targetTier,
        int onlineNodes, int unloadedNodes, int requiredCount, Map<CableTier, Integer> returnCounts, int inInventory,
        int inMe, int missingCount, boolean hasAccess, boolean creativeMode, int connectedMeCount) {
        this.kind = kind;
        this.channelName = channelName == null ? "" : channelName;
        this.currentTier = currentTier;
        this.targetTier = targetTier;
        this.onlineNodes = onlineNodes;
        this.unloadedNodes = unloadedNodes;
        this.totalNodes = onlineNodes + unloadedNodes;
        this.requiredCount = requiredCount;
        EnumMap<CableTier, Integer> copy = new EnumMap<>(CableTier.class);
        if (returnCounts != null) copy.putAll(returnCounts);
        this.returnCounts = Collections.unmodifiableMap(copy);
        this.inInventory = inInventory;
        this.inMe = inMe;
        this.missingCount = missingCount;
        this.hasAccess = hasAccess;
        this.creativeMode = creativeMode;
        this.connectedMeCount = connectedMeCount;
    }

    public UpgradeTransactionEngine.TargetItemType itemType() {
        return kind == TargetKind.CABLE_LINE
            ? UpgradeTransactionEngine.TargetItemType.CABLE
            : UpgradeTransactionEngine.TargetItemType.WIRELESS_TRANSCEIVER;
    }

    public boolean isSameTier() {
        return requiredCount <= 0;
    }

    public boolean isDowngrade() {
        return currentTier != null && targetTier != null && targetTier.ordinal() < currentTier.ordinal();
    }

    public boolean canExecute() {
        return hasAccess && requiredCount > 0 && (creativeMode || missingCount <= 0);
    }
}
