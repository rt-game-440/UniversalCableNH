package com.gtnh.universalcable;

import java.util.Arrays;
import java.util.Collections;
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
        if (loadedMods.contains("appliedenergistics2")) {
            return Arrays.asList(
                "ae2.MixinPartPlacement",
                "ae2.MixinPathingCalculation",
                "ae2.MixinGridNode",
                "ae2.MixinGridConnection");
        }
        return Collections.emptyList();
    }
}
