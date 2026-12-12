package com.gtnh.universalcable.wireless;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;
import net.minecraft.world.storage.MapStorage;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.util.Constants;

import com.gtnh.universalcable.network.CableTier;

/**
 * 持久化存储所有无线万用网络频道（绑定到主世界 MapStorage，跨维度全局共享）。
 */
public class WirelessNetworkStorage extends WorldSavedData {

    private static final String DATA_NAME = "gtnhuniversalcable_wireless";

    private final Map<UUID, WirelessChannelInfo> channels = new LinkedHashMap<>();

    public WirelessNetworkStorage() {
        super(DATA_NAME);
    }

    public WirelessNetworkStorage(String name) {
        super(name);
    }

    public static WirelessNetworkStorage get() {
        World overworld = DimensionManager.getWorld(0);
        if (overworld == null) {
            return new WirelessNetworkStorage();
        }
        MapStorage storage = overworld.mapStorage;
        WirelessNetworkStorage data = (WirelessNetworkStorage) storage
            .loadData(WirelessNetworkStorage.class, DATA_NAME);
        if (data == null) {
            data = new WirelessNetworkStorage();
            storage.setData(DATA_NAME, data);
        }
        return data;
    }

    public WirelessChannelInfo getChannel(UUID id) {
        return id == null ? null : channels.get(id);
    }

    public WirelessChannelInfo findOrCreateByName(String name, UUID ownerUuid, String ownerName, boolean isPublic,
        CableTier tier) {
        String cleanName = name == null ? "" : name.trim();
        if (cleanName.isEmpty()) {
            cleanName = "Default-" + tier.tierName;
        }
        for (WirelessChannelInfo info : channels.values()) {
            if (info.name.equalsIgnoreCase(cleanName) && info.canAccess(ownerUuid)) {
                return info;
            }
        }
        WirelessChannelInfo created = new WirelessChannelInfo(
            UUID.randomUUID(),
            cleanName,
            ownerUuid,
            ownerName,
            isPublic,
            tier);
        channels.put(created.id, created);
        markDirty();
        return created;
    }

    public List<WirelessChannelInfo> getAccessibleChannels(UUID playerUuid) {
        List<WirelessChannelInfo> result = new ArrayList<>();
        for (WirelessChannelInfo info : channels.values()) {
            if (info.canAccess(playerUuid)) {
                result.add(info);
            }
        }
        return result;
    }

    public boolean deleteChannel(UUID id, UUID requester) {
        WirelessChannelInfo info = channels.get(id);
        if (info == null) return false;
        if (info.ownerUuid != null && !info.ownerUuid.equals(requester)) {
            return false;
        }
        channels.remove(id);
        markDirty();
        return true;
    }

    public void recordNode(UUID channelId, int dim, int x, int y, int z, CableTier tier) {
        WirelessChannelInfo info = getChannel(channelId);
        if (info == null || tier == null) return;
        if (info.recordNode(new WirelessChannelInfo.NodePos(dim, x, y, z), tier)) {
            markDirty();
        }
    }

    public void removeNode(UUID channelId, int dim, int x, int y, int z) {
        WirelessChannelInfo info = getChannel(channelId);
        if (info == null) return;
        if (info.removeNode(new WirelessChannelInfo.NodePos(dim, x, y, z))) {
            markDirty();
        }
    }

    public CableTier consumePendingUpgrade(UUID channelId, int dim, int x, int y, int z) {
        WirelessChannelInfo info = getChannel(channelId);
        if (info == null) return null;
        CableTier pending = info.consumePendingUpgrade(new WirelessChannelInfo.NodePos(dim, x, y, z));
        if (pending != null) {
            markDirty();
        }
        return pending;
    }

    public void applyChannelUpgrade(UUID channelId, CableTier targetTier,
        java.util.Set<WirelessChannelInfo.NodePos> upgradedOnlinePositions) {
        WirelessChannelInfo info = getChannel(channelId);
        if (info == null || targetTier == null) return;
        info.applyChannelUpgrade(targetTier, upgradedOnlinePositions);
        markDirty();
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        channels.clear();
        NBTTagList list = tag.getTagList("channels", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); i++) {
            WirelessChannelInfo info = WirelessChannelInfo.readFromNBT(list.getCompoundTagAt(i));
            channels.put(info.id, info);
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        for (WirelessChannelInfo info : channels.values()) {
            list.appendTag(info.writeToNBT());
        }
        tag.setTag("channels", list);
    }
}
