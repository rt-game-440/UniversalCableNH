package com.gtnh.universalcable.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraftforge.client.event.GuiOpenEvent;

import com.gtnh.universalcable.UniversalCableMod;
import com.gtnh.universalcable.test.FieldTestRunner;

import cpw.mods.fml.client.FMLClientHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * 仅在传入 `-Dgtnhuniversalcable.autotest=true` 时激活：
 * 自动在主菜单启动全新超平坦测试存档，关闭失焦暂停，执行完 FieldTestRunner 后优雅关闭客户端。
 */
@SideOnly(Side.CLIENT)
public final class ClientAutoTestTrigger {

    public static final ClientAutoTestTrigger INSTANCE = new ClientAutoTestTrigger();

    private boolean worldLaunched = false;
    private boolean shutdownRequested = false;

    private ClientAutoTestTrigger() {}

    @SubscribeEvent
    public void onGuiOpen(GuiOpenEvent event) {
        if (!FieldTestRunner.AUTO_TEST_ENABLED) {
            return;
        }
        // 阻止失焦弹出暂停菜单导致集成服务端停止 tick
        if (event.gui instanceof GuiIngameMenu) {
            event.setCanceled(true);
            return;
        }
        if (!worldLaunched && event.gui instanceof GuiMainMenu) {
            worldLaunched = true;
            Minecraft mc = FMLClientHandler.instance().getClient();
            mc.gameSettings.pauseOnLostFocus = false;
            String saveDir = "uc-autotest-" + System.currentTimeMillis();
            UniversalCableMod.LOG.info("[UC-FieldTest] Main menu reached, launching superflat world {}", saveDir);
            WorldSettings settings = new WorldSettings(
                123456L,
                WorldSettings.GameType.CREATIVE,
                false,
                false,
                WorldType.FLAT);
            settings.enableCommands();
            FieldTestRunner.INSTANCE.startAutoTest();
            mc.launchIntegratedServer(saveDir, saveDir, settings);
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (!FieldTestRunner.AUTO_TEST_ENABLED || shutdownRequested) {
            return;
        }
        if (event.phase == TickEvent.Phase.END && FieldTestRunner.INSTANCE.isFinished()) {
            shutdownRequested = true;
            UniversalCableMod.LOG.info("[UC-FieldTest] Field tests completed, shutting down Minecraft client.");
            Minecraft.getMinecraft().shutdown();
        }
    }
}
