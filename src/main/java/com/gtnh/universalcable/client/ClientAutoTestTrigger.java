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
        if (FieldTestRunner.partCamera == null && (FieldTestRunner.camera == null || FieldTestRunner.screenshotsDone)) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || mc.thePlayer == null) return;
        if (captureFrame()) {
            java.io.File root = new java.io.File(System.getProperty("gtnhuniversalcable.autotest.report")).getParentFile();
            net.minecraft.util.ScreenShotHelper.saveScreenshot(root, (FieldTestRunner.partCamera == null ? "cable-" : "ae-parts-") + cameraTicks + ".png",
                mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            cameraTicks++;
        }
    }

    /** 第 40 帧：正视万用线缆中心；第 80 帧：视线下移到线缆东侧（原版 GT 超导线方向）。 */
    private boolean captureFrame() {
        return cameraTicks == 40 || cameraTicks == 80;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (!FieldTestRunner.AUTO_TEST_ENABLED || shutdownRequested || event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft client = Minecraft.getMinecraft();
        if (FieldTestRunner.camera != null && !FieldTestRunner.screenshotsDone && client.thePlayer != null) {
            if (!captureFrame()) cameraTicks++;
            if (cameraTicks == 60) client.thePlayer.rotationYaw = 200F;
            if (cameraTicks >= 90) {
                cameraTicks = 0;
                FieldTestRunner.screenshotsDone = true;
            }
        }
        var pos = FieldTestRunner.partCamera;
        if (pos != null && client.thePlayer != null) {
            if (!captureFrame()) cameraTicks++;
            if (cameraTicks == 55) {
                var hit = client.objectMouseOver;
                if (hit != null && hit.blockX == pos.chunkPosX && hit.blockY == pos.chunkPosY && hit.blockZ == pos.chunkPosZ) {
                    client.playerController.onPlayerRightClick(client.thePlayer, client.theWorld, null,
                        hit.blockX, hit.blockY, hit.blockZ, hit.sideHit, hit.hitVec);
                }
            }
            if (client.currentScreen != null && client.currentScreen.getClass().getSimpleName().contains("CraftingTerm"))
                FieldTestRunner.openedPart = true;
            if (cameraTicks >= 90) {
                client.thePlayer.closeScreen();
                cameraTicks = 0;
                FieldTestRunner.partCamera = null;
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
