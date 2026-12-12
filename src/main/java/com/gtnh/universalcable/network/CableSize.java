package com.gtnh.universalcable.network;

/**
 * 万用线缆规格（1x / 2x / 4x / 8x / 16x），粗细与 GT 同规格绝缘线缆一致。
 */
public enum CableSize {

    X1(1, "1x", 0.25F, "wireGt01"),
    X2(2, "2x", 0.375F, "wireGt02"),
    X4(4, "4x", 0.5F, "wireGt04"),
    X8(8, "8x", 0.625F, "wireGt08"),
    X16(16, "16x", 0.875F, "wireGt16");

    public static final CableSize[] VALUES = values();

    public final int amperage;
    public final String suffix;
    public final float thickness;
    public final String gtOrePrefixName;

    CableSize(int amperage, String suffix, float thickness, String gtOrePrefixName) {
        this.amperage = amperage;
        this.suffix = suffix;
        this.thickness = thickness;
        this.gtOrePrefixName = gtOrePrefixName;
    }

    public static CableSize fromOrdinal(int ordinal) {
        if (ordinal < 0 || ordinal >= VALUES.length) {
            return X1;
        }
        return VALUES[ordinal];
    }

    public static CableSize fromMeta(int meta) {
        return fromOrdinal(meta % VALUES.length);
    }

    public static int toMeta(CableTier tier, CableSize size) {
        return tier.ordinal() * VALUES.length + size.ordinal();
    }
}
