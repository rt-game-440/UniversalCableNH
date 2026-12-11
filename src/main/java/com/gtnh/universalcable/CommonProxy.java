package com.gtnh.universalcable;

import java.util.EnumMap;
import java.util.Map;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;

import com.gtnh.universalcable.ae2.UniversalChannelStats;
import com.gtnh.universalcable.block.BlockUniversalCable;
import com.gtnh.universalcable.block.BlockWirelessTransceiver;
import com.gtnh.universalcable.block.ItemBlockUniversalCable;
import com.gtnh.universalcable.block.ItemBlockWirelessTransceiver;
import com.gtnh.universalcable.item.ItemWirelessLinker;
import com.gtnh.universalcable.network.CableNetworkManager;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.recipe.UniversalCableRecipes;
import com.gtnh.universalcable.test.CommandUniversalCableTest;
import com.gtnh.universalcable.test.FieldTestRunner;
import com.gtnh.universalcable.tile.TileEntityUniversalCable;
import com.gtnh.universalcable.tile.TileEntityWirelessTransceiver;
import com.gtnh.universalcable.wireless.WirelessNetworkManager;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLInterModComms;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import cpw.mods.fml.common.registry.GameRegistry;

public class CommonProxy {

    public static int cableRenderId = -1;

    public static final Map<CableTier, BlockUniversalCable> CABLE_BLOCKS = new EnumMap<>(CableTier.class);
    public static BlockWirelessTransceiver BLOCK_WIRELESS_TRANSCEIVER;
    public static ItemWirelessLinker ITEM_WIRELESS_LINKER;

    public static final CreativeTabs CREATIVE_TAB = new CreativeTabs(UniversalCableMod.MODID) {

        @Override
        public Item getTabIconItem() {
            BlockUniversalCable iv = CABLE_BLOCKS.get(CableTier.IV);
            return iv != null ? Item.getItemFromBlock(iv) : ITEM_WIRELESS_LINKER;
        }
    };

    public void preInit(FMLPreInitializationEvent event) {
        UniversalConfig.load(event.getSuggestedConfigurationFile());

        for (CableTier tier : CableTier.VALUES) {
            BlockUniversalCable block = new BlockUniversalCable(tier);
            GameRegistry.registerBlock(block, ItemBlockUniversalCable.class, "universal_cable_" + tier.tierName.toLowerCase());
            CABLE_BLOCKS.put(tier, block);
        }

        BLOCK_WIRELESS_TRANSCEIVER = new BlockWirelessTransceiver();
        GameRegistry.registerBlock(
            BLOCK_WIRELESS_TRANSCEIVER,
            ItemBlockWirelessTransceiver.class,
            "wireless_universal_transceiver");

        ITEM_WIRELESS_LINKER = new ItemWirelessLinker();
        GameRegistry.registerItem(ITEM_WIRELESS_LINKER, "wireless_universal_linker");

        GameRegistry.registerTileEntity(TileEntityUniversalCable.class, UniversalCableMod.MODID + ":universal_cable");
        GameRegistry.registerTileEntity(
            TileEntityWirelessTransceiver.class,
            UniversalCableMod.MODID + ":wireless_transceiver");

        FMLCommonHandler.instance().bus().register(CableNetworkManager.INSTANCE);
        FMLCommonHandler.instance().bus().register(FieldTestRunner.INSTANCE);
    }

    public void init(FMLInitializationEvent event) {
        if (Loader.isModLoaded("Waila")) {
            FMLInterModComms.sendMessage(
                "Waila",
                "register",
                "com.gtnh.universalcable.compat.WailaUniversalCableProvider.register");
        }
    }

    public void postInit(FMLPostInitializationEvent event) {
        UniversalCableRecipes.registerRecipes();
    }

    public void serverStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new CommandUniversalCableTest());
    }

    public void serverStopping(FMLServerStoppingEvent event) {
        CableNetworkManager.INSTANCE.clearAll();
        WirelessNetworkManager.INSTANCE.clearAll();
        UniversalChannelStats.clear();
    }
}
