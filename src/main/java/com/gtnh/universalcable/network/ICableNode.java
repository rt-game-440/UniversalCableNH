package com.gtnh.universalcable.network;

import java.util.List;

/**
 * 万用线缆/无线收发器在逻辑网络中的节点抽象。
 */
public interface ICableNode {

    CableTier getTier();

    CableSize getSize();

    boolean isNodeValid();

    /**
     * 当该节点因过压或短板超流被烧毁时回调。
     */
    void onBurnout(BurnoutReason reason);

    /**
     * 收集与该节点直接相连的外部能源消费者端点。
     */
    void collectEndpoints(List<IEnergyEndpoint> out);

    enum BurnoutReason {
        OVERVOLTAGE_INPUT,
        OVERVOLTAGE_MIXED_TIER,
        OVERCURRENT_BOTTLENECK
    }
}
