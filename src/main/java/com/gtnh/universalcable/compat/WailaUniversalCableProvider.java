package com.gtnh.universalcable.compat;

import java.util.List;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.gtnh.universalcable.block.BlockUniversalCable;
import com.gtnh.universalcable.block.BlockWirelessTransceiver;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.network.UniversalEnergyNetwork;
import com.gtnh.universalcable.tile.TileEntityUniversalCable;
import com.gtnh.universalcable.tile.TileEntityWirelessTransceiver;
import com.gtnh.universalcable.wireless.WirelessNetworkManager;

import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import mcp.mobius.waila.api.IWailaDataProvider;
import mcp.mobius.waila.api.IWailaRegistrar;

public class WailaUniversalCableProvider implements IWailaDataProvider {

    public static void register(IWailaRegistrar registrar) {
        WailaUniversalCableProvider provider = new WailaUniversalCableProvider();
        registrar.registerBodyProvider(provider, BlockUniversalCable.class);
        registrar.registerNBTProvider(provider, BlockUniversalCable.class);
        registrar.registerBodyProvider(provider, BlockWirelessTransceiver.class);
        registrar.registerNBTProvider(provider, BlockWirelessTransceiver.class);
    }

    @Override
    public ItemStack getWailaStack(IWailaDataAccessor accessor, IWailaConfigHandler config) {
        return null;
    }

    @Override
    public List<String> getWailaHead(ItemStack itemStack, List<String> currenttip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        return currenttip;
    }

    @Override
    public List<String> getWailaBody(ItemStack itemStack, List<String> currenttip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        NBTTagCompound nbt = accessor.getNBTData();
        if (nbt == null) return currenttip;

        if (accessor.getTileEntity() instanceof TileEntityUniversalCable cable) {
            CableTier tier = cable.getTier();
            CableSize size = cable.getSize();
            long throughput = nbt.getLong("uc_eut");
            long maxCap = nbt.getLong("uc_max");
            int aeDevices = nbt.getInteger("uc_ae");

            currenttip.add(
                EnumChatFormatting.AQUA + StatCollector.translateToLocalFormatted(
                    "waila.gtnhuniversalcable.spec",
                    tier.tierName,
                    size.suffix,
                    String.format("%,d", tier.maxVoltage)));
            currenttip.add(
                EnumChatFormatting.YELLOW + StatCollector.translateToLocalFormatted(
                    "waila.gtnhuniversalcable.throughput",
                    String.format("%,d", throughput),
                    String.format("%,d", maxCap)));
            currenttip.add(
                EnumChatFormatting.LIGHT_PURPLE + StatCollector.translateToLocalFormatted(
                    "waila.gtnhuniversalcable.ae_status",
                    aeDevices));
        } else if (accessor.getTileEntity() instanceof TileEntityWirelessTransceiver wt) {
            CableTier tier = wt.getTier();
            String chName = nbt.getString("uc_wname");
            long throughput = nbt.getLong("uc_eut");
            long maxCap = nbt.getLong("uc_max");
            int online = nbt.getInteger("uc_online");
            int aeDevices = nbt.getInteger("uc_ae");

            currenttip.add(
                EnumChatFormatting.AQUA + StatCollector.translateToLocalFormatted(
                    "waila.gtnhuniversalcable.wireless_channel",
                    chName.isEmpty() ? "<未绑定>" : chName,
                    tier.tierName));
            currenttip.add(
                EnumChatFormatting.YELLOW + StatCollector.translateToLocalFormatted(
                    "waila.gtnhuniversalcable.throughput",
                    String.format("%,d", throughput),
                    String.format("%,d", maxCap)));
            currenttip.add(
                EnumChatFormatting.GREEN + StatCollector.translateToLocalFormatted(
                    "waila.gtnhuniversalcable.wireless_nodes",
                    online));
            currenttip.add(
                EnumChatFormatting.LIGHT_PURPLE + StatCollector.translateToLocalFormatted(
                    "waila.gtnhuniversalcable.ae_status",
                    aeDevices));
        }
        return currenttip;
    }

    @Override
    public List<String> getWailaTail(ItemStack itemStack, List<String> currenttip, IWailaDataAccessor accessor,
        IWailaConfigHandler config) {
        return currenttip;
    }

    @Override
    public NBTTagCompound getNBTData(EntityPlayerMP player, TileEntity te, NBTTagCompound tag, World world, int x,
        int y, int z) {
        if (te instanceof TileEntityUniversalCable cable) {
            UniversalEnergyNetwork net = cable.getEnergyNetwork();
            long maxCap = net != null ? net.getMaxThroughputPerTick()
                : cable.getTier().maxVoltage * (long) cable.getSize().amperage;
            tag.setLong("uc_eut", net != null ? net.getLastTickTransferredEU() : 0L);
            tag.setLong("uc_max", maxCap);
            tag.setInteger("uc_ae", cable.getHostedAEDeviceCount());
        } else if (te instanceof TileEntityWirelessTransceiver wt) {
            UniversalEnergyNetwork net = wt.getWirelessEnergyNetwork();
            long maxCap = net != null ? net.getMaxThroughputPerTick()
                : wt.getTier().maxVoltage * (long) wt.getSize().amperage;
            tag.setString("uc_wname", wt.getChannelName());
            tag.setLong("uc_eut", net != null ? net.getLastTickTransferredEU() : 0L);
            tag.setLong("uc_max", maxCap);
            tag.setInteger(
                "uc_online",
                wt.getChannelId() != null ? WirelessNetworkManager.INSTANCE.getOnlineNodeCount(wt.getChannelId()) : 0);
            tag.setInteger("uc_ae", wt.getHostedAEDeviceCount());
        }
        return tag;
    }
}
