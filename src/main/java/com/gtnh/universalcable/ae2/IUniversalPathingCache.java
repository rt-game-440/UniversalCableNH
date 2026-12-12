package com.gtnh.universalcable.ae2;

import appeng.me.GridConnection;

/** 由 PathGridCache Mixin 实现：接收连接增删通知，并暴露增量/完整重算的统计供实机测试核对。 */
public interface IUniversalPathingCache {

    /** 替代 GridConnection 构造时的 repath()：登记新连接后再触发重算。 */
    void uc$onConnectionAdded(GridConnection connection);

    /** 替代 GridConnection.destroy() 中的 repath()：在连接真正断开前登记其状态。 */
    void uc$onConnectionRemoved(GridConnection connection);

    int uc$getChannelsInUse();

    int uc$getChannelsByBlocks();

    /** 本网格累计走增量更新的次数。 */
    int uc$getIncrementalUpdates();

    /** 本网格累计走原版完整重算的次数。 */
    int uc$getFullUpdates();

    /** 最近一次回退完整重算的原因；最近一次为增量更新时为 null。 */
    String uc$getFallbackReason();

    /** 最近一次频道更新（增量或完整）在 onUpdateTick 内的耗时。 */
    long uc$getLastUpdateNanos();
}
