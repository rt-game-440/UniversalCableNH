package com.gtnh.universalcable.wireless;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraftforge.common.util.Constants;

import com.gtnh.universalcable.network.CableTier;

/**
 * 无线万用网络频道元数据，持久化追踪该频道下全部已登记节点坐标及未加载节点的待升级状态。
 */
public class WirelessChannelInfo {

    public static final class NodePos {

        private final int dim;
        private final int x;
        private final int y;
        private final int z;

        public NodePos(int dim, int x, int y, int z) {
            this.dim = dim;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        public int dim() { return dim; }
        public int x() { return x; }
        public int y() { return y; }
        public int z() { return z; }

        public NBTTagCompound writeToNBT() {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("d", dim);
            tag.setInteger("x", x);
            tag.setInteger("y", y);
            tag.setInteger("z", z);
            return tag;
        }

        public static NodePos readFromNBT(NBTTagCompound tag) {
            return new NodePos(tag.getInteger("d"), tag.getInteger("x"), tag.getInteger("y"), tag.getInteger("z"));
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof NodePos other)) return false;
            return dim == other.dim && x == other.x && y == other.y && z == other.z;
        }

        @Override
        public int hashCode() {
            int h = dim;
            h = 31 * h + x;
            h = 31 * h + y;
            h = 31 * h + z;
            return h;
        }
    }

    public final UUID id;
    public String name;
    public final UUID ownerUuid;
    public final String ownerName;
    public boolean isPublic;
    public CableTier tier;

    /** 已登记到本频道的所有收发器坐标 -> 其当前（或预结算后的）电压等级。 */
    public final Map<NodePos, CableTier> knownNodes = new LinkedHashMap<>();

    /** 一键升级时处于未加载状态的节点 -> 下次加载入世时应先执行的静默目标等级。 */
    public final Map<NodePos, CableTier> pendingUpgrades = new LinkedHashMap<>();

    public WirelessChannelInfo(UUID id, String name, UUID ownerUuid, String ownerName, boolean isPublic,
        CableTier tier) {
        this.id = id;
        this.name = name;
        this.ownerUuid = ownerUuid;
        this.ownerName = ownerName;
        this.isPublic = isPublic;
        this.tier = tier;
    }

    public boolean canAccess(UUID playerUuid) {
        return isPublic || ownerUuid == null || ownerUuid.equals(playerUuid);
    }

    /** 登记或刷新已知节点坐标与等级；返回是否有变化。 */
    public boolean recordNode(NodePos pos, CableTier nodeTier) {
        if (pos == null || nodeTier == null) return false;
        CableTier prev = knownNodes.put(pos, nodeTier);
        return prev != nodeTier;
    }

    /** 移除节点坐标（方块被破坏、烧毁或切换至其他频道时调用；区块卸载时不得调用）。 */
    public boolean removeNode(NodePos pos) {
        if (pos == null) return false;
        boolean changed = knownNodes.remove(pos) != null;
        if (pendingUpgrades.remove(pos) != null) changed = true;
        return changed;
    }

    /** 节点加载入世时消费其待执行的升级等级（若存在）。 */
    public CableTier consumePendingUpgrade(NodePos pos) {
        if (pos == null) return null;
        CableTier pending = pendingUpgrades.remove(pos);
        if (pending != null) {
            knownNodes.put(pos, pending);
        }
        return pending;
    }

    /**
     * 一键升级整组频道后更新元数据：
     * <ul>
     * <li>在线已升级节点：在 {@link #knownNodes} 中更新为 {@code targetTier}，并清除可能残留的 pending；</li>
     * <li>未加载已知节点：在 {@link #knownNodes} 与 {@link #pendingUpgrades} 中同步更新为 {@code targetTier}
     * （连续多次升级时后者直接覆盖，始终与本次预结算的差额严格守恒）。</li>
     * </ul>
     */
    public void applyChannelUpgrade(CableTier targetTier, Set<NodePos> upgradedOnlinePositions) {
        if (targetTier == null) return;
        this.tier = targetTier;
        if (upgradedOnlinePositions != null) {
            for (NodePos pos : upgradedOnlinePositions) {
                knownNodes.put(pos, targetTier);
                pendingUpgrades.remove(pos);
            }
        }
        for (NodePos pos : new java.util.ArrayList<>(knownNodes.keySet())) {
            if (upgradedOnlinePositions == null || !upgradedOnlinePositions.contains(pos)) {
                knownNodes.put(pos, targetTier);
                pendingUpgrades.put(pos, targetTier);
            }
        }
    }

    public NBTTagCompound writeToNBT() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("id", id.toString());
        tag.setString("name", name);
        if (ownerUuid != null) {
            tag.setString("owner", ownerUuid.toString());
        }
        tag.setString("ownerName", ownerName != null ? ownerName : "");
        tag.setBoolean("isPublic", isPublic);
        tag.setInteger("tier", tier.ordinal());

        if (!knownNodes.isEmpty()) {
            NBTTagList nodeList = new NBTTagList();
            for (Map.Entry<NodePos, CableTier> entry : knownNodes.entrySet()) {
                NBTTagCompound nt = entry.getKey().writeToNBT();
                nt.setInteger("t", entry.getValue().ordinal());
                nodeList.appendTag(nt);
            }
            tag.setTag("knownNodes", nodeList);
        }
        if (!pendingUpgrades.isEmpty()) {
            NBTTagList pendingList = new NBTTagList();
            for (Map.Entry<NodePos, CableTier> entry : pendingUpgrades.entrySet()) {
                NBTTagCompound pt = entry.getKey().writeToNBT();
                pt.setInteger("t", entry.getValue().ordinal());
                pendingList.appendTag(pt);
            }
            tag.setTag("pendingUpgrades", pendingList);
        }
        return tag;
    }

    public static WirelessChannelInfo readFromNBT(NBTTagCompound tag) {
        UUID id = UUID.fromString(tag.getString("id"));
        String name = tag.getString("name");
        UUID owner = tag.hasKey("owner") ? UUID.fromString(tag.getString("owner")) : null;
        String ownerName = tag.getString("ownerName");
        boolean isPublic = tag.getBoolean("isPublic");
        CableTier tier = CableTier.fromOrdinal(tag.getInteger("tier"));
        WirelessChannelInfo info = new WirelessChannelInfo(id, name, owner, ownerName, isPublic, tier);

        if (tag.hasKey("knownNodes", Constants.NBT.TAG_LIST)) {
            NBTTagList nodeList = tag.getTagList("knownNodes", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < nodeList.tagCount(); i++) {
                NBTTagCompound nt = nodeList.getCompoundTagAt(i);
                info.knownNodes.put(NodePos.readFromNBT(nt), CableTier.fromOrdinal(nt.getInteger("t")));
            }
        }
        if (tag.hasKey("pendingUpgrades", Constants.NBT.TAG_LIST)) {
            NBTTagList pendingList = tag.getTagList("pendingUpgrades", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < pendingList.tagCount(); i++) {
                NBTTagCompound pt = pendingList.getCompoundTagAt(i);
                info.pendingUpgrades.put(NodePos.readFromNBT(pt), CableTier.fromOrdinal(pt.getInteger("t")));
            }
        }
        return info;
    }
}
