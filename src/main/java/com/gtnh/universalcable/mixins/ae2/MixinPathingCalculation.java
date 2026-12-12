package com.gtnh.universalcable.mixins.ae2;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnh.universalcable.ae2.IUniversalChannelNode;
import com.gtnh.universalcable.ae2.IUniversalPathNode;
import com.gtnh.universalcable.ae2.UniversalChannelStats;

import appeng.api.networking.GridFlags;
import appeng.me.GridNode;
import appeng.me.pathfinding.PathingCalculation;

/**
 * 介入 AE2 PathingCalculation：
 * <ul>
 *   <li>每条连通的万用线缆（或同一个无线万用网络）向上游主网/控制器仅消耗 1 个频道</li>
 *   <li>挂载在该万用线缆/无线网络后的任意数量 AE 设备均可直接获得频道在线</li>
 *   <li>所有设备处于同一个原生 AE IGrid 中，自动合成/存储/终端 100% 兼容</li>
 * </ul>
 * 设备所属的万用入口由 {@link MixinGridNode} 在广度优先遍历时逐层继承，每台设备的分配为 O(1)。
 */
@Mixin(value = PathingCalculation.class, remap = false)
public abstract class MixinPathingCalculation {

    @Shadow
    @Final
    private Set<GridNode> channelNodes;

    @Shadow
    private boolean tryUseChannel(GridNode start) {
        throw new AssertionError();
    }

    @Unique
    private final Set<Object> uc$allocatedGroups = new HashSet<>();

    @Unique
    private final Set<Object> uc$failedGroups = new HashSet<>();

    @Unique
    private final Map<Object, Integer> uc$groupDeviceCounts = new HashMap<>();

    @Unique
    private boolean uc$allocatingEntry = false;

    @Inject(method = "tryUseChannel", at = @At("HEAD"), cancellable = true)
    private void uc$onTryUseChannel(GridNode start, CallbackInfoReturnable<Boolean> cir) {
        if (uc$allocatingEntry || start == null) {
            return;
        }
        if (start.hasFlag(GridFlags.COMPRESSED_CHANNEL) && !start.getSubtreeAllowsCompressedChannels()) {
            return;
        }

        // 离控制器最近的万用入口（不含设备自身）
        GridNode entry = ((IUniversalPathNode) start).uc$getUniversalEntry();
        if (entry == null || entry == start) {
            return;
        }
        Object key = ((IUniversalChannelNode) entry.getGridBlock()).getUniversalChannelGroupKey();
        Object groupKey = key != null ? key : entry;

        if (uc$failedGroups.contains(groupKey)) {
            cir.setReturnValue(false);
            return;
        }

        // 首次有下游设备通过该万用组申请频道时，仅向上游申请 1 个频道
        if (!uc$allocatedGroups.contains(groupKey)) {
            uc$allocatingEntry = true;
            boolean granted;
            try {
                granted = tryUseChannel(entry);
            } finally {
                uc$allocatingEntry = false;
            }

            if (!granted) {
                uc$failedGroups.add(groupKey);
                cir.setReturnValue(false);
                return;
            }
            // 入口节点本身只作为 1 个频道载体，不额外把自己算作需要频道的终端设备
            channelNodes.remove(entry);
            uc$allocatedGroups.add(groupKey);
        }

        // 已为整组分配到 1 个上游频道，直接放行下游设备，不再向上游累加任何频道
        ((IUniversalPathNode) entry).uc$setGroupKey(groupKey);
        channelNodes.add(start);
        uc$groupDeviceCounts.merge(groupKey, 1, Integer::sum);
        cir.setReturnValue(true);
    }

    @Inject(method = "compute", at = @At("TAIL"))
    private void uc$afterCompute(CallbackInfo ci) {
        for (Map.Entry<Object, Integer> entry : uc$groupDeviceCounts.entrySet()) {
            UniversalChannelStats.recordDeviceCount(entry.getKey(), entry.getValue());
        }
    }
}
