package com.gtnh.universalcable.mixins.ae2;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.gtnh.universalcable.ae2.IGridConnectionAccessor;
import com.gtnh.universalcable.ae2.IUniversalChannelNode;

import appeng.api.networking.IGridBlock;
import appeng.me.GridNode;

/**
 * 防止万用线缆在挂载超过 32 台 AE 设备时，向父节点向上传播超过 1 个频道或触发 AE2 频道超限报错日志。
 */
@Mixin(value = GridNode.class, remap = false)
public abstract class MixinGridNode {

    @Shadow
    private int usedChannels;

    @Shadow
    public abstract IGridBlock getGridBlock();

    @Inject(method = "propagateChannelsUpwards", at = @At("HEAD"), cancellable = true)
    private void uc$capUniversalUpwardChannels(boolean consumesChannel, CallbackInfoReturnable<Integer> cir) {
        if (!(this.getGridBlock() instanceof IUniversalChannelNode)) {
            return;
        }
        // 万用线缆节点向上游汇报的频道数恒为 0 或 1（读取本轮实时 usedChannels，而非上一轮 lastUsedChannels）
        GridNode self = (GridNode) (Object) this;
        int childSum = 0;
        for (var connection : self.getConnections()) {
            if (connection instanceof appeng.me.GridConnection gc && gc.getControllerRoute() == self) {
                childSum += ((IGridConnectionAccessor) gc).uc$getPendingUsedChannels();
            }
        }
        int effective = (childSum > 0 || consumesChannel) ? 1 : 0;
        this.usedChannels = effective;
        cir.setReturnValue(effective);
    }
}
