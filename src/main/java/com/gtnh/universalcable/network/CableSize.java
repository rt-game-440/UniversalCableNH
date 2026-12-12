package com.gtnh.universalcable.network;

/**
 * 仅供旧 GT ID 和注册名使用，顺序不可变。
 */
public enum CableSize {

    X1("1x"),
    X2("2x"),
    X4("4x"),
    X8("8x"),
    X16("16x");

    public static final CableSize[] VALUES = values();

    public final String suffix;

    CableSize(String suffix) {
        this.suffix = suffix;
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
