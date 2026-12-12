package com.gtnh.universalcable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.gtnewhorizon.gtnhmixins.ILateMixinLoader;
import com.gtnewhorizon.gtnhmixins.LateMixin;

@LateMixin
public class UniversalCableLateMixins implements ILateMixinLoader {

    @Override
    public String getMixinConfig() {
        return "mixins.gtnhuniversalcable.late.json";
    }

    @Override
    public List<String> getMixins(Set<String> loadedMods) {
        List<String> mixins = new ArrayList<>();
        if (loadedMods.contains("appliedenergistics2")) {
            mixins.add("ae2.MixinPathingCalculation");
            mixins.add("ae2.MixinGridNode");
            mixins.add("ae2.MixinGridConnection");
            mixins.add("ae2.MixinPathGridCache");
            if (loadedMods.contains("gregtech")) {
                mixins.add("ae2.MixinPartPlacement");
                mixins.add("gt.MixinBaseMetaPipeEntity");
                mixins.add("gt.MixinBehaviourWireCutter");
                mixins.add("gt.MixinMetaPipeEntity");
                mixins.add("gt.MixinBlockMachines");
                if (loadedMods.contains("OpenComputers")) mixins.add("gt.MixinOpenComputersPort");
                if (loadedMods.contains("BuildCraft|Transport")) mixins.add("gt.MixinBuildCraftPort");
                if (loadedMods.contains("CoFHCore") || loadedMods.contains("CoFHAPI")) mixins.add("gt.MixinRfPort");
                mixins.add("gt.MixinBaseMetaTileEntity");
                mixins.add("gt.MixinFluidPanel");
                mixins.add("gt.MixinViewBase");
                mixins.add("gt.MixinSharedOutput");
                mixins.add("gt.MixinHatchBuilder");
                mixins.add("gt.MixinMultiIO");
                mixins.add("gt.MixinLayerIO");
                mixins.add("gt.MixinGenerateNodeMapPower");
            }
        }
        return mixins;
    }
}
