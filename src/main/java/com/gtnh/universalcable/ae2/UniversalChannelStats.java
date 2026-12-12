package com.gtnh.universalcable.ae2;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 记录每个万用频道组在最近一次 AE2 PathingCalculation 中承载的下游设备数量，供 WAILA / UI 展示。
 */
public final class UniversalChannelStats {

    private static final Map<Object, Integer> DEVICE_COUNTS = new WeakHashMap<>();

    private UniversalChannelStats() {}

    public static synchronized void recordDeviceCount(Object groupKey, int count) {
        if (groupKey != null) {
            DEVICE_COUNTS.put(groupKey, count);
        }
    }

    public static synchronized int getDeviceCount(Object groupKey) {
        if (groupKey == null) return 0;
        return DEVICE_COUNTS.getOrDefault(groupKey, 0);
    }

    public static synchronized boolean has(Object groupKey) {
        return groupKey != null && DEVICE_COUNTS.containsKey(groupKey);
    }

    /** 增量寻路挂上/拆下单台设备时调整计数。 */
    public static synchronized void adjustDeviceCount(Object groupKey, int delta) {
        if (groupKey != null) {
            DEVICE_COUNTS.put(groupKey, Math.max(0, DEVICE_COUNTS.getOrDefault(groupKey, 0) + delta));
        }
    }

    public static synchronized void clear() {
        DEVICE_COUNTS.clear();
    }
}
