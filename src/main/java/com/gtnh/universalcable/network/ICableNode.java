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

    /**
     * 本节点所在的 ME 网络：只接收机器用剩的电量。同一网络的多个节点返回相同的
     * {@link IEnergyEndpoint#getTargetIdentity()}；没有 ME 网络时返回 null。
     */
    default IEnergyEndpoint gridEndpoint() {
        return null;
    }

    enum BurnoutReason {
        OVERVOLTAGE_INPUT,
        OVERVOLTAGE_MIXED_TIER,
        OVERCURRENT_BOTTLENECK
    }
}
