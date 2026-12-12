package com.gtnh.universalcable.cable;

import net.minecraft.item.ItemStack;

import com.gtnh.universalcable.UniversalCableMod;
import com.gtnh.universalcable.UniversalConfig;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;

import gregtech.api.GregTechAPI;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;

/**
 * 在 GT MetaTileEntity 表中保留全部 40 个 ID，正式物品使用旧 2x 槽位，物品即 GT 的 gt.blockmachines。
 * ID = {@link UniversalConfig#cableMteIdBase} + tier.ordinal() * 5 + size.ordinal()。
 */
public final class UniversalCables {

    public static final CableSize STANDARD = CableSize.X2;
    public static final int COUNT = CableTier.VALUES.length * CableSize.VALUES.length;

    private UniversalCables() {}

    public static int id(CableTier tier, CableSize size) {
        return UniversalConfig.cableMteIdBase + CableSize.toMeta(tier, size);
    }

    public static boolean isLegacy(int id) {
        int meta = id - UniversalConfig.cableMteIdBase;
        return meta >= 0 && meta < COUNT && CableSize.fromMeta(meta) != STANDARD;
    }

    public static ItemStack stack(CableTier tier, int amount) {
        return stack(tier, STANDARD, amount);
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
            "Registered 8 universal cables using {} compatible GT IDs {}..{}",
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
