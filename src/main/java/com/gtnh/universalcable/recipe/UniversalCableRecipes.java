package com.gtnh.universalcable.recipe;

import net.minecraft.item.ItemStack;

import com.gtnh.universalcable.CommonProxy;
import com.gtnh.universalcable.UniversalCableMod;
import com.gtnh.universalcable.UniversalConfig;
import com.gtnh.universalcable.block.BlockUniversalCable;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;

import appeng.api.AEApi;
import appeng.api.util.AEColor;
import gregtech.api.enums.GTValues;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.recipe.RecipeMaps;
import gregtech.api.util.GTOreDictUnificator;
import gregtech.api.util.GTUtility;

/**
 * GTNH 2.9.x 进度配方注册：
 * <ul>
 *   <li>有线万用线缆：1 根对应阶段超导线 + AE2 致密线缆 + 焊锡合金 -> 默认产出 4 根万用线缆（单位长度造价低于纯超导线）</li>
 *   <li>无线万用收发器：对应阶段 16x 万用线缆 + 发射器 + 传感器 + AE2 致密线缆</li>
 *   <li>无线绑定器：IV 发射器 + IV 1x 万用线缆 + AE2 致密线缆</li>
 * </ul>
 */
public final class UniversalCableRecipes {

    private UniversalCableRecipes() {}

    public static void registerRecipes() {
        int outputMult = Math.max(1, UniversalConfig.cableRecipeOutputMultiplier);
        int registered = 0;

        for (CableTier tier : CableTier.VALUES) {
            Materials scMat = resolveSuperconductor(tier);
            BlockUniversalCable cableBlock = CommonProxy.CABLE_BLOCKS.get(tier);
            if (scMat == null || cableBlock == null) continue;

            long recipeEut = Math.max(120L, tier.maxVoltage / 4L);

            for (CableSize size : CableSize.VALUES) {
                OrePrefixes prefix = resolveWirePrefix(size);
                ItemStack superWire = GTOreDictUnificator.get(prefix, scMat, 1L);
                if (superWire == null) continue;

                int denseCount = denseCableCountFor(size);
                ItemStack denseCable = AEApi.instance().definitions().parts().cableDense()
                    .stack(AEColor.Transparent, denseCount);
                ItemStack output = new ItemStack(cableBlock, outputMult, size.ordinal());

                GTValues.RA.stdBuilder()
                    .itemInputs(superWire, denseCable, GTUtility.getIntegratedCircuit(1))
                    .fluidInputs(Materials.SolderingAlloy.getMolten(72L * size.amperage))
                    .itemOutputs(output)
                    .duration(100)
                    .eut(recipeEut)
                    .addTo(RecipeMaps.assemblerRecipes);
                registered++;
            }

            // 对应电压等级的无线万用收发器
            ItemStack emitter = resolveEmitter(tier);
            ItemStack sensor = resolveSensor(tier);
            ItemStack dense4 = AEApi.instance().definitions().parts().cableDense().stack(AEColor.Transparent, 4);
            ItemStack cable16x = new ItemStack(cableBlock, 2, CableSize.X16.ordinal());
            ItemStack transceiverOut = new ItemStack(CommonProxy.BLOCK_WIRELESS_TRANSCEIVER, 1, tier.ordinal());

            if (emitter != null && sensor != null) {
                GTValues.RA.stdBuilder()
                    .itemInputs(cable16x, emitter, sensor, dense4, GTUtility.getIntegratedCircuit(2))
                    .fluidInputs(Materials.SolderingAlloy.getMolten(576L))
                    .itemOutputs(transceiverOut)
                    .duration(200)
                    .eut(tier.maxVoltage)
                    .addTo(RecipeMaps.assemblerRecipes);
                registered++;
            }
        }

        // 无线绑定器配方（IV 阶段即可制作）
        BlockUniversalCable ivBlock = CommonProxy.CABLE_BLOCKS.get(CableTier.IV);
        if (ivBlock != null) {
            ItemStack ivCable = new ItemStack(ivBlock, 1, CableSize.X1.ordinal());
            ItemStack dense1 = AEApi.instance().definitions().parts().cableDense().stack(AEColor.Transparent, 1);
            GTValues.RA.stdBuilder()
                .itemInputs(
                    ItemList.Emitter_IV.get(1L),
                    ivCable,
                    dense1,
                    GTUtility.getIntegratedCircuit(3))
                .fluidInputs(Materials.SolderingAlloy.getMolten(144L))
                .itemOutputs(new ItemStack(CommonProxy.ITEM_WIRELESS_LINKER, 1))
                .duration(100)
                .eut(1920L)
                .addTo(RecipeMaps.assemblerRecipes);
            registered++;
        }

        UniversalCableMod.LOG.info("Registered {} GTNH assembler recipes for Universal Cable NH.", registered);
    }

    private static int denseCableCountFor(CableSize size) {
        return switch (size) {
            case X1 -> 1;
            case X2 -> 2;
            case X4 -> 3;
            case X8 -> 4;
            case X16 -> 6;
        };
    }

    private static OrePrefixes resolveWirePrefix(CableSize size) {
        return switch (size) {
            case X1 -> OrePrefixes.wireGt01;
            case X2 -> OrePrefixes.wireGt02;
            case X4 -> OrePrefixes.wireGt04;
            case X8 -> OrePrefixes.wireGt08;
            case X16 -> OrePrefixes.wireGt16;
        };
    }

    private static Materials resolveSuperconductor(CableTier tier) {
        return switch (tier) {
            case IV -> Materials.SuperconductorIV;
            case LuV -> Materials.SuperconductorLuV;
            case ZPM -> Materials.SuperconductorZPM;
            case UV -> Materials.SuperconductorUV;
            case UHV -> Materials.SuperconductorUHV;
            case UEV -> Materials.SuperconductorUEV;
            case UIV -> Materials.SuperconductorUIV;
            case UMV -> Materials.SuperconductorUMV;
        };
    }

    private static ItemStack resolveEmitter(CableTier tier) {
        return switch (tier) {
            case IV -> ItemList.Emitter_IV.get(1L);
            case LuV -> ItemList.Emitter_LuV.get(1L);
            case ZPM -> ItemList.Emitter_ZPM.get(1L);
            case UV -> ItemList.Emitter_UV.get(1L);
            case UHV -> ItemList.Emitter_UHV.get(1L);
            case UEV -> ItemList.Emitter_UEV.get(1L);
            case UIV -> ItemList.Emitter_UIV.get(1L);
            case UMV -> ItemList.Emitter_UMV.get(1L);
        };
    }

    private static ItemStack resolveSensor(CableTier tier) {
        return switch (tier) {
            case IV -> ItemList.Sensor_IV.get(1L);
            case LuV -> ItemList.Sensor_LuV.get(1L);
            case ZPM -> ItemList.Sensor_ZPM.get(1L);
            case UV -> ItemList.Sensor_UV.get(1L);
            case UHV -> ItemList.Sensor_UHV.get(1L);
            case UEV -> ItemList.Sensor_UEV.get(1L);
            case UIV -> ItemList.Sensor_UIV.get(1L);
            case UMV -> ItemList.Sensor_UMV.get(1L);
        };
    }
}
