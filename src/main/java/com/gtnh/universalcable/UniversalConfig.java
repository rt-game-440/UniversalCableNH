package com.gtnh.universalcable;

import java.io.File;

import net.minecraftforge.common.config.Configuration;

public final class UniversalConfig {

    public static int cableRecipeOutputMultiplier = 4;
    public static boolean enableBurnoutFireEffect = true;
    public static boolean enableRFOutput = true;
    public static double wirelessIdlePowerAE = 2.0;
    public static int cableMteIdBase = 32100;
    public static int ioHatchId = 32140;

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
                "万用线缆与无线万用收发器因过压或混接不同电压等级烧毁时，是否产生火焰与音效（关闭则直接消失）。");
            enableRFOutput = cfg.getBoolean(
                "enableRFOutput",
                "general",
                true,
                "是否允许无线万用收发器向相邻 RF 设备自适应输出（遵循 GT EU->RF 换算比例）。");
            wirelessIdlePowerAE = cfg.getFloat(
                "wirelessIdlePowerAE",
                "wireless",
                2.0F,
                0.0F,
                10000.0F,
                "每个无线万用收发器的基础 AE 静态耗电（AE/t）。");
            ioHatchId = cfg.getInt("ioHatchId", "general", 32140, 1, 32767, "ME万用IO仓的 GT ID，已有存档请勿修改。");
            cableMteIdBase = cfg.getInt(
                "cableMteIdBase",
                "general",
                32100,
                1,
                32767 - 40,
                "万用线缆在 GT MetaTileEntity 表中占用的起始 ID，连续占用 40 个。已有存档请勿修改，否则放置的线缆会变成其他方块。");
        } finally {
            if (cfg.hasChanged()) {
                cfg.save();
            }
        }
    }
}
