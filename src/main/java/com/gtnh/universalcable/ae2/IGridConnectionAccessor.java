package com.gtnh.universalcable.ae2;

/**
 * 访问 AE2 GridConnection 本轮路径计算中尚未 finalize 的实时 usedChannels 字段。
 */
public interface IGridConnectionAccessor {

    int uc$getPendingUsedChannels();

    void uc$setPendingUsedChannels(int channels);
}
