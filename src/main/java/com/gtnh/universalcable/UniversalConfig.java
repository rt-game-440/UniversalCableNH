package com.gtnh.universalcable;

import java.io.File;

import net.minecraftforge.common.config.Configuration;

public final class UniversalConfig {

    public static int cableRecipeOutputMultiplier = 4;
    public static boolean enableBurnoutFireEffect = true;
    public static boolean enableRFOutput = true;
    public static double wirelessIdlePowerAE = 2.0;

    private UniversalConfig() {}

    public static void load(File configFile) {
        Configuration cfg = new Configuration(configFile);
        try {
            cfg.load();
            cableRecipeOutputMultiplier = cfg.getInt(
                "cableRecipeOutputMultiplier",
                "recipes",
                4,
                1,
                64,
                "每根对应阶段超导线可合成的万用线缆数量（默认 4，使单位长度造价低于纯超导线）。");
            enableBurnoutFireEffect = cfg.getBoolean(
                "enableBurnoutFireEffect",
                "general",
                true,
                "过压或过流烧毁万用线缆时是否产生火焰与音效（模拟原版 GT 烧线）。");
            enableRFOutput = cfg.getBoolean(
                "enableRFOutput",
                "general",
                true,
                "是否允许万用线缆向相邻 RF 设备自适应输出（遵循 GT EU->RF 换算比例）。");
            wirelessIdlePowerAE = cfg.getFloat(
                "wirelessIdlePowerAE",
                "wireless",
                2.0F,
                0.0F,
                10000.0F,
                "每个无线万用收发器的基础 AE 静态耗电（AE/t）。");
        } finally {
            if (cfg.hasChanged()) {
                cfg.save();
            }
        }
    }
}
