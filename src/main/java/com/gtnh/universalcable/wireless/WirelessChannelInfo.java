package com.gtnh.universalcable.wireless;

import java.util.UUID;

import net.minecraft.nbt.NBTTagCompound;

import com.gtnh.universalcable.network.CableTier;

/**
 * 无线万用网络频道元数据。
 */
public class WirelessChannelInfo {

    public final UUID id;
    public String name;
    public final UUID ownerUuid;
    public final String ownerName;
    public boolean isPublic;
    public final CableTier tier;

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
        return tag;
    }

    public static WirelessChannelInfo readFromNBT(NBTTagCompound tag) {
        UUID id = UUID.fromString(tag.getString("id"));
        String name = tag.getString("name");
        UUID owner = tag.hasKey("owner") ? UUID.fromString(tag.getString("owner")) : null;
        String ownerName = tag.getString("ownerName");
        boolean isPublic = tag.getBoolean("isPublic");
        CableTier tier = CableTier.fromOrdinal(tag.getInteger("tier"));
        return new WirelessChannelInfo(id, name, owner, ownerName, isPublic, tier);
    }
}
