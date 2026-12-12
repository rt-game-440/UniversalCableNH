package com.gtnh.universalcable.cable;

import net.minecraft.item.ItemStack;

import com.gtnh.universalcable.UniversalCableMod;
import com.gtnh.universalcable.UniversalConfig;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;

import gregtech.api.GregTechAPI;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;

/**
 * 在 GT MetaTileEntity 表中注册 8 档 × 5 规格共 40 种万用线缆，物品即 GT 的 gt.blockmachines。
 * ID = {@link UniversalConfig#cableMteIdBase} + tier.ordinal() * 5 + size.ordinal()。
 */
public final class UniversalCables {

    public static final int COUNT = CableTier.VALUES.length * CableSize.VALUES.length;

    private UniversalCables() {}

    public static int id(CableTier tier, CableSize size) {
        return UniversalConfig.cableMteIdBase + CableSize.toMeta(tier, size);
    }

    public static void register() {
        for (int i = 0; i < COUNT; i++) {
            int id = UniversalConfig.cableMteIdBase + i;
            IMetaTileEntity occupant = GregTechAPI.METATILEENTITIES[id];
            if (occupant != null) {
                throw new IllegalStateException(
                    "万用线缆所需的 GT MetaTileEntity ID " + id + " 已被 " + occupant.getClass().getName()
                        + " 占用，请在 config/gtnhuniversalcable.cfg 中修改 cableMteIdBase");
            }
        }
        for (CableTier tier : CableTier.VALUES) {
            for (CableSize size : CableSize.VALUES) {
                new MTEUniversalCable(id(tier, size), tier, size);
            }
        }
        UniversalCableMod.LOG.info(
            "Registered {} universal cables as GT MetaTileEntities {}..{}",
            COUNT,
            UniversalConfig.cableMteIdBase,
            UniversalConfig.cableMteIdBase + COUNT - 1);
    }

    public static MTEUniversalCable get(CableTier tier, CableSize size) {
        return (MTEUniversalCable) GregTechAPI.METATILEENTITIES[id(tier, size)];
    }

    public static ItemStack stack(CableTier tier, CableSize size, int amount) {
        return new ItemStack(GregTechAPI.sBlockMachines, amount, id(tier, size));
    }
}
