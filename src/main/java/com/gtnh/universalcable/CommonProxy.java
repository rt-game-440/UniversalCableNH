package com.gtnh.universalcable;

import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraftforge.common.MinecraftForge;

import com.cleanroommc.modularui.factory.GuiManager;
import com.gtnh.universalcable.ae2.UniversalChannelStats;
import com.gtnh.universalcable.cable.CablePlacementHandler;
import com.gtnh.universalcable.cable.UniversalCables;
import com.gtnh.universalcable.hatch.UniversalIO;
import com.gtnh.universalcable.block.BlockWirelessTransceiver;
import com.gtnh.universalcable.block.ItemBlockWirelessTransceiver;
import com.gtnh.universalcable.item.ItemUniversalUpgrader;
import com.gtnh.universalcable.item.ItemWirelessLinker;
import com.gtnh.universalcable.network.CableNetworkManager;
import com.gtnh.universalcable.recipe.UniversalCableRecipes;
import com.gtnh.universalcable.test.CommandUniversalCableTest;
import com.gtnh.universalcable.test.FieldTestRunner;
import com.gtnh.universalcable.tile.TileEntityWirelessTransceiver;
import com.gtnh.universalcable.upgrade.UpgradeGuiFactory;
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

    public static BlockWirelessTransceiver BLOCK_WIRELESS_TRANSCEIVER;
    public static ItemWirelessLinker ITEM_WIRELESS_LINKER;
    public static ItemUniversalUpgrader ITEM_UNIVERSAL_UPGRADER;

    public static final CreativeTabs CREATIVE_TAB = new CreativeTabs(UniversalCableMod.MODID) {

        @Override
        public Item getTabIconItem() {
            return Item.getItemFromBlock(BLOCK_WIRELESS_TRANSCEIVER);
        }
    };

    public void preInit(FMLPreInitializationEvent event) {
        UniversalConfig.load(event.getSuggestedConfigurationFile());

        BLOCK_WIRELESS_TRANSCEIVER = new BlockWirelessTransceiver();
        GameRegistry.registerBlock(
            BLOCK_WIRELESS_TRANSCEIVER,
            ItemBlockWirelessTransceiver.class,
            "wireless_universal_transceiver");

        ITEM_WIRELESS_LINKER = new ItemWirelessLinker();
        GameRegistry.registerItem(ITEM_WIRELESS_LINKER, "wireless_universal_linker");

        ITEM_UNIVERSAL_UPGRADER = new ItemUniversalUpgrader();
        GameRegistry.registerItem(ITEM_UNIVERSAL_UPGRADER, "universal_upgrade_tool");

        GuiManager.registerFactory(UpgradeGuiFactory.INSTANCE);

        GameRegistry.registerTileEntity(
            TileEntityWirelessTransceiver.class,
            UniversalCableMod.MODID + ":wireless_transceiver");

        FMLCommonHandler.instance().bus().register(CableNetworkManager.INSTANCE);
        FMLCommonHandler.instance().bus().register(FieldTestRunner.INSTANCE);
        MinecraftForge.EVENT_BUS.register(CablePlacementHandler.INSTANCE);
    }

    public void init(FMLInitializationEvent event) {
        // GT 已在自身 preInit/init 阶段完成 MetaTileEntity 注册，此处再占用万用线缆的 ID
        UniversalCables.register();
        UniversalIO.register();
        if (Loader.isModLoaded("Waila")) {
            FMLInterModComms.sendMessage(
                "Waila",
                "register",
                "com.gtnh.universalcable.compat.WailaUniversalCableProvider.register");
        }
    }

    public void postInit(FMLPostInitializationEvent event) {
        UniversalCableRecipes.registerRecipes();
        UniversalIO.recipe();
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
