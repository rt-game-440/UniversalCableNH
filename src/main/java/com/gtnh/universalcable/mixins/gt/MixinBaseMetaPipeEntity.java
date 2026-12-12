package com.gtnh.universalcable.mixins.gt;

import net.minecraftforge.common.util.ForgeDirection;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import com.gtnh.universalcable.cable.MTEUniversalCable;

import appeng.api.networking.IGridHost;
import appeng.api.networking.IGridNode;
import appeng.api.util.AECableType;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseMetaPipeEntity;

/**
 * 让 GT 管道方块实体对 AE2 可见：仅当内部 MetaTileEntity 是万用线缆时才返回节点，其余 GT 管道行为不变。
 */
@Mixin(value = BaseMetaPipeEntity.class, remap = false)
public abstract class MixinBaseMetaPipeEntity implements IGridHost {

    @Unique
    private MTEUniversalCable uc$cable() {
        return ((IGregTechTileEntity) this).getMetaTileEntity() instanceof MTEUniversalCable cable ? cable : null;
    }

    @Override
    public IGridNode getGridNode(ForgeDirection dir) {
        MTEUniversalCable cable = uc$cable();
        return cable == null ? null : cable.getGridNode(dir);
    }

    @Override
    public AECableType getCableConnectionType(ForgeDirection dir) {
        MTEUniversalCable cable = uc$cable();
        return cable == null ? AECableType.NONE : cable.getCableConnectionType(dir);
    }

    @Override
    public void securityBreak() {
        MTEUniversalCable cable = uc$cable();
        if (cable != null) cable.securityBreak();
    }
}
