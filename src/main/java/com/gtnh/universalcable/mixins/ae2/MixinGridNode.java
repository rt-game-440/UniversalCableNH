package com.gtnh.universalcable.mixins.ae2;

import java.util.List;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnh.universalcable.ae2.IGridConnectionAccessor;
import com.gtnh.universalcable.ae2.IUniversalChannelNode;
import com.gtnh.universalcable.ae2.IUniversalPathNode;

import appeng.api.networking.IGridBlock;
import appeng.me.GridConnection;
import appeng.me.GridNode;
import appeng.me.pathfinding.IPathItem;

/**
 * <ul>
 * <li>寻路设定父节点时 O(1) 继承万用入口，取代逐设备沿整条路径回溯到控制器；</li>
 * <li>万用节点向上游汇报的频道数恒为 0 或 1；</li>
 * <li>万用入口下游的原版线缆可承载任意数量设备，不触发 AE2 的频道超限报错。</li>
 * </ul>
 */
@Mixin(value = GridNode.class, remap = false)
public abstract class MixinGridNode implements IUniversalPathNode {

    @Shadow
    private int usedChannels;

    @Shadow
    @Final
    private List<GridConnection> connections;

    @Shadow
    public abstract IGridBlock getGridBlock();

    @Unique
    private GridNode uc$universalEntry;

    @Unique
    private Object uc$groupKey;

    @Override
    public GridNode uc$getUniversalEntry() {
        return uc$universalEntry;
    }

    @Override
    public int uc$getPendingChannels() {
        return usedChannels;
    }

    @Override
    public void uc$setPendingChannels(int channels) {
        usedChannels = channels;
    }

    @Override
    public Object uc$getGroupKey() {
        return uc$groupKey;
    }

    @Override
    public void uc$setGroupKey(Object groupKey) {
        uc$groupKey = groupKey;
    }

    @Inject(method = "setControllerRoute", at = @At("TAIL"))
    private void uc$inheritUniversalEntry(IPathItem fast, CallbackInfo ci) {
        // 控制器在寻路开始时即被标记已访问、从不经过此处，其入口恒为 null，子节点据此从头判定
        GridNode inherited = ((IUniversalPathNode) fast.getControllerRoute()).uc$getUniversalEntry();
        if (inherited == null && getGridBlock() instanceof IUniversalChannelNode) inherited = (GridNode) (Object) this;
        uc$universalEntry = inherited;
    }

    @Inject(method = "propagateChannelsUpwards", at = @At("HEAD"), cancellable = true)
    private void uc$propagateInUniversalDomain(boolean consumesChannel, CallbackInfoReturnable<Integer> cir) {
        // 万用入口之外的节点完全走原版逻辑（含超限报错）
        if (uc$universalEntry == null) return;
        int used = consumesChannel ? 1 : 0;
        for (GridConnection connection : connections) {
            if (connection.getControllerRoute() == (Object) this) {
                used += ((IGridConnectionAccessor) connection).uc$getPendingUsedChannels();
            }
        }
        // 万用节点读取本轮实时 usedChannels，向上游只汇报 0 或 1
        if (getGridBlock() instanceof IUniversalChannelNode) used = used > 0 ? 1 : 0;
        this.usedChannels = used;
        cir.setReturnValue(used);
    }
}
