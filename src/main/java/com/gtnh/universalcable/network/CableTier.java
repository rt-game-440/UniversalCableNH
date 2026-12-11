package com.gtnh.universalcable.network;

/**
 * 万用线缆电压等级定义（IV ~ UMV，共 8 档，对应 GTNH 现存全部 8 种超导线）。
 */
public enum CableTier {

    IV(5, "IV", 8_192L, "SuperconductorIV", 0x3B4CC0),
    LuV(6, "LuV", 32_768L, "SuperconductorLuV", 0xD850C8),
    ZPM(7, "ZPM", 131_072L, "SuperconductorZPM", 0x10D8D8),
    UV(8, "UV", 524_288L, "SuperconductorUV", 0x2EE668),
    UHV(9, "UHV", 2_097_152L, "SuperconductorUHV", 0x9B30FF),
    UEV(10, "UEV", 8_388_608L, "SuperconductorUEV", 0xFF3858),
    UIV(11, "UIV", 33_554_432L, "SuperconductorUIV", 0xFFB820),
    UMV(12, "UMV", 134_217_728L, "SuperconductorUMV", 0xF0F4FF);

    public static final CableTier[] VALUES = values();

    public final int gtTierIndex;
    public final String tierName;
    public final long maxVoltage;
    public final String superconductorMaterialName;
    public final int colorRgb;

    CableTier(int gtTierIndex, String tierName, long maxVoltage, String superconductorMaterialName, int colorRgb) {
        this.gtTierIndex = gtTierIndex;
        this.tierName = tierName;
        this.maxVoltage = maxVoltage;
        this.superconductorMaterialName = superconductorMaterialName;
        this.colorRgb = colorRgb;
    }

    public static CableTier fromOrdinal(int ordinal) {
        if (ordinal < 0 || ordinal >= VALUES.length) {
            return IV;
        }
        return VALUES[ordinal];
    }

    public static CableTier fromMeta(int meta) {
        int tierIdx = meta / CableSize.VALUES.length;
        return fromOrdinal(tierIdx);
    }
}
