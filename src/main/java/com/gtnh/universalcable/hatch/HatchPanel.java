package com.gtnh.universalcable.hatch;

import static com.gtnh.universalcable.hatch.UniversalHatch.tr;

import com.cleanroommc.modularui.api.IPanelHandler;
import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.LongSyncValue;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.TextWidget;

import gregtech.api.enums.Dyes;

final class HatchPanel {
    private HatchPanel() {}

    private static TextWidget<?> cacheText(UniversalHatch host, PanelSyncManager sync, int role) {
        var provider = role == 2 ? host.views().itemOutput.getProvider() : host.views().fluidOutput.getProvider();
        LongSyncValue used = new LongSyncValue(provider::getCachedAmount);
        LongSyncValue capacity = new LongSyncValue(provider::getCacheCapacity);
        sync.syncValue("used" + role, used);
        sync.syncValue("capacity" + role, capacity);
        return new TextWidget<>(IKey.dynamic(() -> used.getLongValue() + "/" + capacity.getLongValue()
            + (role == 3 ? " L" : "")));
    }

    static ModularPanel subPanel(int role, int width, int height) {
        // A complete GT base screen registers the same six cover panels for each tab.
        ModularPanel page = new ModularPanel("uc_io_page_" + role) {
            @Override
            public boolean onKeyPressed(char character, int keyCode) {
                if (keyCode != org.lwjgl.input.Keyboard.KEY_ESCAPE) return super.onKeyPressed(character, keyCode);
                // Consume Esc before MUI2's screen-level close, including any native settings popup above this page.
                getScreen().getPanelManager().closeTopPanel();
                return true;
            }
        };
        page.size(width, height + 16);
        page.paddingTop(16);
        return page;
    }

    static ModularPanel create(UniversalHatch host, PosGuiData data, PanelSyncManager sync, UISettings settings) {
        ModularPanel panel = ModularPanel.defaultPanel("uc_io", 212, 164);
        if (com.gtnh.universalcable.test.FieldTestRunner.AUTO_TEST_ENABLED && host.getBaseMetaTileEntity().isClientSide()) {
            com.gtnh.universalcable.test.FieldTestRunner.ioPanel = panel;
        }
        IntSyncValue state = new IntSyncValue(() -> host.isActive() ? 2 : host.isPowered() ? 1 : 0);
        IntSyncValue mask = new IntSyncValue(host::mask);
        sync.syncValue("power", state);
        sync.syncValue("roles", mask);
        panel.child(new TextWidget<>(tr("title")).pos(8, 7));
        panel.child(new TextWidget<>(IKey.dynamic(() -> tr("power" + state.getIntValue()))).pos(117, 7));
        for (int i = 0; i < 4; i++) {
            int role = i;
            // Independent sync namespaces: the native item/fluid pages both register a handler named 'slots'.
            IPanelHandler page = sync.syncedPanel("role" + i, false,
                (manager, handler) -> {
                    ModularPanel sub = host.role(role).buildUI(data, manager, settings);
                    sub.child(new ButtonWidget<>().name("ioBack").pos(5, 4).size(16, 14)
                        .overlay(com.cleanroommc.modularui.drawable.GuiTextures.MOVE_LEFT)
                        .addTooltipLine(tr("back"))
                        .onMousePressed(button -> {
                            if (button != 0 || sub.getScreen().getPanelManager().getTopMostPanel() != sub) return false;
                            sub.closeIfOpen();
                            return true;
                        }));
                    sub.child(new TextWidget<>(tr("role" + role)).pos(25, 7));
                    if (role >= 2) sub.child(cacheText(host, manager, role).pos(8, 22));
                    return sub;
                });
            int x = 7 + i % 2 * 100;
            panel.child(new ButtonWidget<>().name("ioRole" + role).pos(x, 21 + i / 2 * 21).size(98, 20)
                .overlay(IKey.dynamic(() -> ((mask.getIntValue() & (1 << role)) != 0 ? "§2+ " : "§8- ") + tr("role" + role)))
                .onMousePressed(button -> { page.openPanel(); return true; }));
            if (i >= 2) {
                panel.child(cacheText(host, sync, role).pos(x + 2, 65));
            }
        }
        for (int i = 0; i < 3; i++) {
            int group = i;
            int y = 81 + 19 * i;
            IntSyncValue paint = new IntSyncValue(() -> host.inputColor(group), v -> host.paint(group, v)).allowC2S();
            sync.syncValue("paint" + i, paint);
            panel.child(new TextWidget<>(tr("paint" + i)).pos(10, y + 4));
            panel.child(new ButtonWidget<>().pos(102, y).size(102, 18)
                .overlay(IKey.dynamic(() -> color(paint.getIntValue())))
                .addTooltipLine(tr("paintTip"))
                .onMousePressed(button -> {
                    paint.setIntValue(button == 2 ? -1 : Math.floorMod(paint.getIntValue() + (button == 1 ? 0 : 2), 17) - 1);
                    return true;
                }));
        }
        IntSyncValue sides = new IntSyncValue(() -> host.connectsToAllSides() ? 1 : 0,
            value -> host.setConnectsToAllSides(value == 1)).allowC2S();
        sync.syncValue("sides", sides);
        panel.child(new ButtonWidget<>().name("ioSides").pos(7, 139).size(198, 18)
            .overlay(IKey.dynamic(() -> tr("sides" + sides.getIntValue())))
            .onMousePressed(button -> { sides.setIntValue(1 - sides.getIntValue()); return true; }));
        return panel;
    }

    private static String color(int value) {
        if (value < 0 || value > 15) return tr("none");
        Dyes dye = Dyes.VALUES[value];
        return dye.formatting + "■ §r" + dye.getLocalizedDyeName();
    }
}
