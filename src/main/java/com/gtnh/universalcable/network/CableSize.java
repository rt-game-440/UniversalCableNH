package com.gtnh.universalcable.network;

/**
 * 仅供旧 GT ID、注册名和碰撞尺寸使用，顺序不可变。
 */
public enum CableSize {

    X1("1x", 0.25F),
    X2("2x", 0.375F),
    X4("4x", 0.5F),
    X8("8x", 0.625F),
    X16("16x", 0.875F);

    public static final CableSize[] VALUES = values();

    public final String suffix;
    public final float thickness;

    CableSize(String suffix, float thickness) {
        this.suffix = suffix;
        this.thickness = thickness;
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
