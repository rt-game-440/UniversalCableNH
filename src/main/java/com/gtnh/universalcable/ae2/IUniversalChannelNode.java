package com.gtnh.universalcable.ae2;

/**
 * 由万用线缆和无线万用收发器实现的标记接口。
 * 同一组（同一条连通线缆或同一个无线网络）返回相同的 {@link #getUniversalChannelGroupKey()}，
 * AE2 PathingCalculation Mixin 会让整组向上游网络仅消耗 1 个频道，同时允许无限下游设备在线。
 */
public interface IUniversalChannelNode {

    /**
     * 返回所属万用频道组的唯一键（例如 UniversalEnergyNetwork 实例或无线网络 UUID）。
     * 若返回 null，则退化为以当前节点自身为组键。
     */
    Object getUniversalChannelGroupKey();
}
