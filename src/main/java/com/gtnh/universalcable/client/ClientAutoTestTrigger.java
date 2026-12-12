package com.gtnh.universalcable.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;
import net.minecraftforge.client.event.GuiOpenEvent;

import com.gtnh.universalcable.UniversalCableMod;
import com.gtnh.universalcable.test.FieldTestRunner;
import com.gtnh.universalcable.test.PartFieldTest;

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

    private int cameraTicks;
    private int restartTicks;
    private String saveDir;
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
            saveDir = System.getProperty("gtnhuniversalcable.autotest.save", "uc-autotest-" + System.currentTimeMillis());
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
    public void onRender(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !FieldTestRunner.AUTO_TEST_ENABLED) return;
        int[] pos = PartFieldTest.camera;
        if (pos == null) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || mc.thePlayer == null) return;
        if (captureFrame()) {
            java.io.File root = new java.io.File(System.getProperty("gtnhuniversalcable.autotest.report")).getParentFile();
            net.minecraft.util.ScreenShotHelper.saveScreenshot(root, "parts-" + cameraTicks + ".png",
                mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            cameraTicks++;
        }
    }

    private boolean captureFrame() {
        return cameraTicks == 40 || cameraTicks == 85 || cameraTicks == 125 || cameraTicks == 170;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (!FieldTestRunner.AUTO_TEST_ENABLED || shutdownRequested) {
            return;
        }
        int[] pos = PartFieldTest.camera;
        if (event.phase == TickEvent.Phase.END && pos != null) {
            Minecraft mc = Minecraft.getMinecraft();
            if (!captureFrame()) cameraTicks++;
            if (cameraTicks == 55 && mc.thePlayer != null) {
                mc.playerController.onPlayerRightClick(mc.thePlayer, mc.theWorld, null, pos[0], pos[1], pos[2], 3,
                    net.minecraft.util.Vec3.createVectorHelper(pos[0] + 0.5, pos[1] + 0.5, pos[2] + 1));
            }
            if (mc.currentScreen != null && mc.currentScreen.getClass().getSimpleName().contains("CraftingTerm"))
                PartFieldTest.opened = true;
            if (cameraTicks == 95 && mc.thePlayer != null) mc.thePlayer.closeScreen();
        }
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft client = Minecraft.getMinecraft();
        if (FieldTestRunner.INSTANCE.rejoined && pos != null && !PartFieldTest.clientRestored && client.theWorld != null) {
            if (client.theWorld.getTileEntity(pos[0], pos[1], pos[2])
                instanceof com.gtnh.universalcable.tile.TileEntityUniversalCable host) {
                PartFieldTest.clientRestored = host.getPart(net.minecraftforge.common.util.ForgeDirection.SOUTH)
                    instanceof appeng.parts.reporting.PartCraftingTerminal
                    && host.getPart(net.minecraftforge.common.util.ForgeDirection.EAST) instanceof appeng.parts.misc.PartStorageBus
                    && host.getPart(net.minecraftforge.common.util.ForgeDirection.NORTH) instanceof appeng.parts.automation.PartLevelEmitter;
            }
        }
        if (FieldTestRunner.INSTANCE.requestRejoin) {
            FieldTestRunner.INSTANCE.requestRejoin = false;
            client.theWorld.sendQuittingDisconnectingPacket();
            client.loadWorld(null);
            client.displayGuiScreen(new GuiMainMenu());
            restartTicks = 40;
        } else if (restartTicks > 0 && --restartTicks == 0) {
            client.launchIntegratedServer(saveDir, saveDir, null);
            FieldTestRunner.INSTANCE.rejoined = true;
        }
        if (FieldTestRunner.INSTANCE.isFinished()) {
            shutdownRequested = true;
            UniversalCableMod.LOG.info("[UC-FieldTest] Field tests completed, shutting down Minecraft client.");
            Minecraft.getMinecraft().shutdown();
        }
    }
}
