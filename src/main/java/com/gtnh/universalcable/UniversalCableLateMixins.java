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
            if (loadedMods.contains("gregtech")) {
                mixins.add("gt.MixinBaseMetaPipeEntity");
                mixins.add("gt.MixinBaseMetaTileEntity");
                mixins.add("gt.MixinGenerateNodeMapPower");
            }
        }
        return mixins;
    }
}
