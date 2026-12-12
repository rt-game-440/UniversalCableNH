package com.gtnh.universalcable.ae2;

import appeng.me.GridNode;

/**
 * 由 GridNode Mixin 实现：在 AE2 广度优先寻路为节点设定父节点时，顺带记录其通往控制器路径上
 * 离控制器最近的万用节点（含自身）。父节点总是先于子节点处理，因此每个节点只需 O(1) 继承父节点的结果。
 */
public interface IUniversalPathNode {

    /** 本轮寻路中该节点所属的万用入口；不在任何万用线缆/无线网络下游时为 null。 */
    GridNode uc$getUniversalEntry();

    /** 寻路过程中的实时 usedChannels（定稿后与 usedChannels() 一致），供增量更新读写。 */
    int uc$getPendingChannels();

    void uc$setPendingChannels(int channels);

    /** 万用入口最近一次登记设备数时使用的组键；万用线缆改接线后组键会换新，增量更新据此迁移计数。 */
    Object uc$getGroupKey();

    void uc$setGroupKey(Object groupKey);
}
