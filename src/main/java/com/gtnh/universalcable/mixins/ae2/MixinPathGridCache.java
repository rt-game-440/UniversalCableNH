package com.gtnh.universalcable.mixins.ae2;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.gtnh.universalcable.ae2.IUniversalPathingCache;
import com.gtnh.universalcable.ae2.UniversalIncrementalPathing;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.networking.events.MENetworkBootingStatusChange;
import appeng.api.networking.pathing.ControllerState;
import appeng.me.GridConnection;
import appeng.me.cache.PathGridCache;

/**
 * 在万用频道域内挂上/拆下叶子设备时，用 {@link UniversalIncrementalPathing} 只更新受影响的节点，
 * 跳过原版的整网 PathingCalculation 与 ChannelFinalizer 全网遍历；启动事件、成就与频道功耗的处理顺序与原版一致。
 * 无法确认为局部变化时完全走原版逻辑。
 */
@Mixin(value = PathGridCache.class, remap = false)
public abstract class MixinPathGridCache implements IUniversalPathingCache {

    @Shadow
    @Final
    private IGrid myGrid;

    @Shadow
    private int channelsInUse;

    @Shadow
    private int channelsByBlocks;

    @Shadow
    private boolean recalculateControllerNextTick;

    @Shadow
    private boolean updateNetwork;

    @Shadow
    private boolean booting;

    @Shadow
    private ControllerState controllerState;

    @Shadow
    private void achievementPost() {
        throw new AssertionError();
    }

    @Shadow
    private void setChannelPowerUsage(double channelPowerUsage) {
        throw new AssertionError();
    }

    @Unique
    private final UniversalIncrementalPathing uc$incremental = new UniversalIncrementalPathing();

    /** 正处于已知触发点（节点增删、连接增删）内部时为正，其余来源的 repath 一律视为非局部变化。 */
    @Unique
    private int uc$knownTrigger;

    /** repath() 会把 channelsByBlocks 清零，因此另存上一次更新后的总数作为增量基线。 */
    @Unique
    private int uc$baseChannelsInUse, uc$baseChannelsByBlocks;

    @Unique
    private long uc$updateStart;

    @Unique
    private int uc$incrementalUpdates, uc$fullUpdates;

    @Unique
    private long uc$lastUpdateNanos;

    @Inject(method = "repath", at = @At("HEAD"))
    private void uc$onRepath(CallbackInfo ci) {
        if (uc$knownTrigger == 0) uc$incremental.markExternalRepath();
    }

    @Inject(method = "addNode", at = @At("HEAD"))
    private void uc$beforeAddNode(IGridNode node, IGridHost machine, CallbackInfo ci) {
        uc$knownTrigger++;
        uc$incremental.nodeAdded(node);
    }

    @Inject(method = "addNode", at = @At("RETURN"))
    private void uc$afterAddNode(IGridNode node, IGridHost machine, CallbackInfo ci) {
        uc$knownTrigger--;
    }

    @Inject(method = "removeNode", at = @At("HEAD"))
    private void uc$beforeRemoveNode(IGridNode node, IGridHost machine, CallbackInfo ci) {
        uc$knownTrigger++;
        uc$incremental.nodeRemoved(node);
    }

    @Inject(method = "removeNode", at = @At("RETURN"))
    private void uc$afterRemoveNode(IGridNode node, IGridHost machine, CallbackInfo ci) {
        uc$knownTrigger--;
    }

    @Override
    public void uc$onConnectionAdded(GridConnection connection) {
        uc$incremental.connectionAdded(connection);
        uc$repathKnown();
    }

    @Override
    public void uc$onConnectionRemoved(GridConnection connection) {
        uc$incremental.connectionRemoved(connection);
        uc$repathKnown();
    }

    @Unique
    private void uc$repathKnown() {
        uc$knownTrigger++;
        try {
            ((PathGridCache) (Object) this).repath();
        } finally {
            uc$knownTrigger--;
        }
    }

    @Inject(method = "onUpdateTick", at = @At("HEAD"), cancellable = true)
    private void uc$incrementalUpdate(CallbackInfo ci) {
        uc$updateStart = 0;
        if (!updateNetwork) return;
        uc$updateStart = System.nanoTime();
        uc$incremental.beginProcessing();
        boolean eligible = !recalculateControllerNextTick && controllerState == ControllerState.CONTROLLER_ONLINE
            && !myGrid.isEmpty();
        // apply 失败时可能已改动部分节点的实时频道数，随后的原版完整重算会全部重置
        if (!eligible) {
            uc$incremental.discardPending("控制器状态变化或无控制器");
            return;
        }
        if (!uc$incremental.apply(myGrid)) return;

        // 与原版 onUpdateTick 相同的事件与收尾顺序，仅以增量结果替代整网计算与全网定稿
        updateNetwork = false;
        booting = true;
        myGrid.postEvent(new MENetworkBootingStatusChange(true));
        channelsInUse = uc$baseChannelsInUse + uc$incremental.getChannelsInUseDelta();
        channelsByBlocks = uc$baseChannelsByBlocks + uc$incremental.getChannelsByBlocksDelta();
        achievementPost();
        booting = false;
        setChannelPowerUsage(channelsByBlocks / 128.0);
        uc$incremental.finalizeTouched();
        myGrid.postEvent(new MENetworkBootingStatusChange(false));

        uc$incrementalUpdates++;
        uc$finishUpdate(false);
        ci.cancel();
    }

    @Inject(method = "onUpdateTick", at = @At("RETURN"))
    private void uc$afterFullUpdate(CallbackInfo ci) {
        if (uc$updateStart == 0) return;
        uc$fullUpdates++;
        uc$finishUpdate(true);
    }

    @Unique
    private void uc$finishUpdate(boolean full) {
        boolean online = controllerState == ControllerState.CONTROLLER_ONLINE && !myGrid.isEmpty();
        uc$baseChannelsInUse = channelsInUse;
        uc$baseChannelsByBlocks = channelsByBlocks;
        uc$incremental.endProcessing(full, online);
        uc$lastUpdateNanos = System.nanoTime() - uc$updateStart;
        uc$updateStart = 0;
    }

    @Override
    public int uc$getChannelsInUse() {
        return channelsInUse;
    }

    @Override
    public int uc$getChannelsByBlocks() {
        return channelsByBlocks;
    }

    @Override
    public int uc$getIncrementalUpdates() {
        return uc$incrementalUpdates;
    }

    @Override
    public int uc$getFullUpdates() {
        return uc$fullUpdates;
    }

    @Override
    public String uc$getFallbackReason() {
        return uc$incremental.getFallbackReason();
    }

    @Override
    public long uc$getLastUpdateNanos() {
        return uc$lastUpdateNanos;
    }
}
