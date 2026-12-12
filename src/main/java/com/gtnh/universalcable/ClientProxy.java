package com.gtnh.universalcable;

import net.minecraftforge.common.MinecraftForge;

import com.gtnh.universalcable.client.ClientAutoTestTrigger;
import com.gtnh.universalcable.client.GlassCableRenderer;
import com.gtnh.universalcable.client.PartRenderer;
import com.gtnh.universalcable.test.FieldTestRunner;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.event.FMLInitializationEvent;

public class ClientProxy extends CommonProxy {

    @Override
    public void init(FMLInitializationEvent event) {
        super.init(event);
        MinecraftForge.EVENT_BUS.register(new GlassCableRenderer());
        MinecraftForge.EVENT_BUS.register(new PartRenderer());
        if (FieldTestRunner.AUTO_TEST_ENABLED) {
            MinecraftForge.EVENT_BUS.register(ClientAutoTestTrigger.INSTANCE);
            FMLCommonHandler.instance().bus().register(ClientAutoTestTrigger.INSTANCE);
        }
    }
}
