package com.gtnh.universalcable.upgrade;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import com.cleanroommc.modularui.api.drawable.IKey;
import com.cleanroommc.modularui.drawable.GuiTextures;
import com.cleanroommc.modularui.drawable.ItemDrawable;
import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.BooleanSyncValue;
import com.cleanroommc.modularui.value.sync.IntSyncValue;
import com.cleanroommc.modularui.value.sync.InteractionSyncHandler;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import com.cleanroommc.modularui.value.sync.StringSyncValue;
import com.cleanroommc.modularui.widgets.ButtonWidget;
import com.cleanroommc.modularui.widgets.TextWidget;
import com.gtnh.universalcable.item.ItemUniversalUpgrader;
import com.gtnh.universalcable.network.CableTier;

/**
 * 万用升级工具 ModularUI2 交互面板：
 * <ul>
 * <li>实时展示目标类型（有线线缆整串 / 无线频道全部节点）、节点统计、当前等级；</li>
 * <li>支持一键切换 IV ~ UMV 任意目标等级（支持升级与降级），实时预览背包 + ME 网络可用库存与缺口；</li>
 * <li>点击确认按钮在服务端执行原子扣/退与零中断热升级，并实时回传结果或缺失明细。</li>
 * </ul>
 */
public final class UpgradePanel {

    private UpgradePanel() {}

    /** 服务端侧轻量化刷新缓存：同一 tick/短窗口内复用预览结果，避免 10+ 个 SyncValue 重复洪泛扫描。 */
    private static final class ServerState {

        final World world;
        final int x, y, z;
        final EntityPlayer player;

        CableTier selectedTier;
        UpgradePlan cachedPlan;
        long lastRefreshTime = Long.MIN_VALUE;
        String feedbackMessage = "";
        int feedbackSeverity = 0; // 0=none, 1=success, 2=error, 3=warn

        ServerState(PosGuiData data) {
            this.world = data.getWorld();
            this.x = data.getX();
            this.y = data.getY();
            this.z = data.getZ();
            this.player = data.getPlayer();
            this.selectedTier = UniversalUpgradeService.defaultTargetTier(world, x, y, z);
        }

        ItemStack heldTool() {
            ItemStack held = player.getCurrentEquippedItem();
            return held != null && held.getItem() instanceof ItemUniversalUpgrader ? held : null;
        }

        void invalidate() {
            lastRefreshTime = Long.MIN_VALUE;
        }

        UpgradePlan plan() {
            long now = world != null ? world.getTotalWorldTime() : 0L;
            if (cachedPlan == null || now - lastRefreshTime >= 5L || lastRefreshTime == Long.MIN_VALUE) {
                cachedPlan = UniversalUpgradeService.inspect(world, x, y, z, player, heldTool(), selectedTier);
                lastRefreshTime = now;
            }
            return cachedPlan;
        }
    }

    public static ModularPanel create(PosGuiData data, PanelSyncManager sync, UISettings settings) {
        ModularPanel panel = ModularPanel.defaultPanel("uc_upgrader", 232, 206);
        final ServerState state = data.isClient() ? null : new ServerState(data);

        IntSyncValue targetTierSync = new IntSyncValue(
            () -> state == null ? CableTier.LuV.ordinal() : state.selectedTier.ordinal(),
            val -> {
                if (state != null) {
                    state.selectedTier = CableTier.fromOrdinal(val);
                    state.feedbackMessage = "";
                    state.feedbackSeverity = 0;
                    state.invalidate();
                }
            }).allowC2S();
        sync.syncValue("targetTier", targetTierSync);

        IntSyncValue currentTierSync = new IntSyncValue(() -> {
            UpgradePlan p = state == null ? null : state.plan();
            return p == null || p.currentTier == null ? 0 : p.currentTier.ordinal();
        });
        sync.syncValue("currentTier", currentTierSync);

        IntSyncValue kindSync = new IntSyncValue(() -> {
            UpgradePlan p = state == null ? null : state.plan();
            return p == null ? 0 : p.kind.ordinal();
        });
        sync.syncValue("kind", kindSync);

        StringSyncValue channelSync = new StringSyncValue(() -> {
            UpgradePlan p = state == null ? null : state.plan();
            return p == null ? "" : p.channelName;
        });
        sync.syncValue("channelName", channelSync);

        IntSyncValue onlineSync = new IntSyncValue(() -> {
            UpgradePlan p = state == null ? null : state.plan();
            return p == null ? 0 : p.onlineNodes;
        });
        sync.syncValue("onlineNodes", onlineSync);

        IntSyncValue unloadedSync = new IntSyncValue(() -> {
            UpgradePlan p = state == null ? null : state.plan();
            return p == null ? 0 : p.unloadedNodes;
        });
        sync.syncValue("unloadedNodes", unloadedSync);

        IntSyncValue requiredSync = new IntSyncValue(() -> {
            UpgradePlan p = state == null ? null : state.plan();
            return p == null ? 0 : p.requiredCount;
        });
        sync.syncValue("requiredCount", requiredSync);

        IntSyncValue invSync = new IntSyncValue(() -> {
            UpgradePlan p = state == null ? null : state.plan();
            return p == null ? 0 : p.inInventory;
        });
        sync.syncValue("inInventory", invSync);

        IntSyncValue meSync = new IntSyncValue(() -> {
            UpgradePlan p = state == null ? null : state.plan();
            return p == null ? 0 : p.inMe;
        });
        sync.syncValue("inMe", meSync);

        IntSyncValue missingSync = new IntSyncValue(() -> {
            UpgradePlan p = state == null ? null : state.plan();
            return p == null ? 0 : p.missingCount;
        });
        sync.syncValue("missingCount", missingSync);

        IntSyncValue meCountSync = new IntSyncValue(() -> {
            UpgradePlan p = state == null ? null : state.plan();
            return p == null ? 0 : p.connectedMeCount;
        });
        sync.syncValue("meCount", meCountSync);

        BooleanSyncValue accessSync = new BooleanSyncValue(() -> {
            UpgradePlan p = state == null ? null : state.plan();
            return p != null && p.hasAccess;
        });
        sync.syncValue("hasAccess", accessSync);

        BooleanSyncValue creativeSync = new BooleanSyncValue(() -> {
            UpgradePlan p = state == null ? null : state.plan();
            return p != null && p.creativeMode;
        });
        sync.syncValue("creative", creativeSync);

        StringSyncValue feedbackSync = new StringSyncValue(() -> state == null ? "" : state.feedbackMessage);
        sync.syncValue("feedback", feedbackSync);

        IntSyncValue severitySync = new IntSyncValue(() -> state == null ? 0 : state.feedbackSeverity);
        sync.syncValue("severity", severitySync);

        InteractionSyncHandler confirmHandler = new InteractionSyncHandler().setOnMousePressed(mouse -> {
            if (mouse.mouseButton != 0 || state == null) return;
            UniversalUpgradeService.ExecutionFeedback fb = UniversalUpgradeService
                .performUpgrade(state.world, state.x, state.y, state.z, state.player, state.heldTool(), state.selectedTier);
            state.feedbackMessage = fb.localizedMessage();
            state.feedbackSeverity = fb.success() ? 1 : 2;
            state.invalidate();
        });
        sync.syncValue("confirm", confirmHandler);

        // 标题行
        panel.child(new TextWidget<>(IKey.dynamic(() -> {
            int kind = kindSync.getIntValue();
            if (kind == UpgradePlan.TargetKind.CABLE_LINE.ordinal()) {
                return EnumChatFormatting.BOLD + StatCollector.translateToLocal("gui.gtnhuniversalcable.upgrader.title_cable");
            }
            if (kind == UpgradePlan.TargetKind.WIRELESS_CHANNEL.ordinal()) {
                String ch = channelSync.getStringValue();
                if (ch.isEmpty()) ch = StatCollector.translateToLocal("gui.gtnhuniversalcable.unbound");
                return EnumChatFormatting.BOLD
                    + StatCollector.translateToLocalFormatted("gui.gtnhuniversalcable.upgrader.title_wireless", ch);
            }
            return EnumChatFormatting.BOLD
                + StatCollector.translateToLocal("gui.gtnhuniversalcable.upgrader.title_wireless_single");
        })).pos(8, 7));

        // 节点概览行
        panel.child(new TextWidget<>(IKey.dynamic(() -> {
            CableTier cur = CableTier.fromOrdinal(currentTierSync.getIntValue());
            int online = onlineSync.getIntValue();
            int unloaded = unloadedSync.getIntValue();
            if (unloaded > 0) {
                return StatCollector.translateToLocalFormatted(
                    "gui.gtnhuniversalcable.upgrader.summary_wireless",
                    cur.tierName,
                    online,
                    unloaded,
                    online + unloaded);
            }
            return StatCollector.translateToLocalFormatted(
                "gui.gtnhuniversalcable.upgrader.summary_simple",
                cur.tierName,
                online);
        })).pos(8, 21));

        // 等级选择提示
        panel.child(new TextWidget<>(IKey.lang("gui.gtnhuniversalcable.upgrader.select_tier")).pos(8, 35));

        // 8 档目标等级按钮（2 行 × 4 列）
        for (int i = 0; i < CableTier.VALUES.length; i++) {
            final int tierOrd = i;
            final CableTier tier = CableTier.VALUES[i];
            int col = i % 4;
            int row = i / 4;
            int bx = 8 + col * 55;
            int by = 48 + row * 22;

            panel.child(
                new ButtonWidget<>().name("tier_" + tier.tierName)
                    .pos(bx, by)
                    .size(51, 19)
                    .overlay(IKey.dynamic(() -> {
                        boolean isCurrent = currentTierSync.getIntValue() == tierOrd;
                        boolean isSelected = targetTierSync.getIntValue() == tierOrd;
                        String prefix = isSelected ? EnumChatFormatting.AQUA + "> "
                            : (isCurrent ? EnumChatFormatting.GRAY + "" : "");
                        String suffix = isCurrent ? "*" : "";
                        return prefix + tier.tierName + suffix;
                    }))
                    .addTooltipLine(
                        StatCollector.translateToLocalFormatted(
                            "tooltip.gtnhuniversalcable.voltage",
                            String.format("%,d", tier.maxVoltage),
                            tier.tierName))
                    .onMousePressed(button -> {
                        if (button != 0) return false;
                        targetTierSync.setIntValue(tierOrd);
                        return true;
                    }));
        }

        // 目标物品图标 + 需求说明
        panel.child(new com.cleanroommc.modularui.api.drawable.IDrawable() {
            private final ItemDrawable drawable = new ItemDrawable();

            @Override
            public void draw(com.cleanroommc.modularui.screen.viewport.GuiContext context, int x, int y, int width,
                int height, com.cleanroommc.modularui.theme.WidgetTheme widgetTheme) {
                CableTier tgt = CableTier.fromOrdinal(targetTierSync.getIntValue());
                UpgradeTransactionEngine.TargetItemType type = kindSync.getIntValue() == 0
                    ? UpgradeTransactionEngine.TargetItemType.CABLE
                    : UpgradeTransactionEngine.TargetItemType.WIRELESS_TRANSCEIVER;
                drawable.setItem(
                    PlayerInventoryAdapter.createStack(new UpgradeTransactionEngine.UpgradeItemKey(type, tgt), 1));
                drawable.draw(context, x, y, width, height, widgetTheme);
            }
        }.asWidget().pos(8, 96).size(16, 16));

        panel.child(new TextWidget<>(IKey.dynamic(() -> {
            CableTier tgt = CableTier.fromOrdinal(targetTierSync.getIntValue());
            UpgradeTransactionEngine.TargetItemType type = kindSync.getIntValue() == 0
                ? UpgradeTransactionEngine.TargetItemType.CABLE
                : UpgradeTransactionEngine.TargetItemType.WIRELESS_TRANSCEIVER;
            String itemName = PlayerInventoryAdapter
                .createStack(new UpgradeTransactionEngine.UpgradeItemKey(type, tgt), 1)
                .getDisplayName();
            int req = requiredSync.getIntValue();
            if (req <= 0) {
                return EnumChatFormatting.GRAY + StatCollector
                    .translateToLocalFormatted("gui.gtnhuniversalcable.upgrader.already_tier", tgt.tierName);
            }
            return StatCollector.translateToLocalFormatted("gui.gtnhuniversalcable.upgrader.need_item", itemName, req);
        })).pos(28, 100));

        // 背包 / ME 网络库存状态行
        panel.child(new TextWidget<>(IKey.dynamic(() -> {
            if (!accessSync.getBoolValue()) {
                return EnumChatFormatting.RED
                    + StatCollector.translateToLocal("msg.gtnhuniversalcable.upgrade.no_permission");
            }
            if (creativeSync.getBoolValue()) {
                return EnumChatFormatting.GREEN
                    + StatCollector.translateToLocal("gui.gtnhuniversalcable.upgrader.creative_free");
            }
            int req = requiredSync.getIntValue();
            if (req <= 0) {
                return EnumChatFormatting.GRAY + StatCollector.translateToLocal("gui.gtnhuniversalcable.upgrader.no_change");
            }
            int inv = invSync.getIntValue();
            int me = meSync.getIntValue();
            int miss = missingSync.getIntValue();
            if (miss > 0) {
                return EnumChatFormatting.RED + StatCollector.translateToLocalFormatted(
                    "gui.gtnhuniversalcable.upgrader.stock_missing",
                    inv,
                    me,
                    miss);
            }
            return EnumChatFormatting.DARK_GREEN + StatCollector.translateToLocalFormatted(
                "gui.gtnhuniversalcable.upgrader.stock_ok",
                inv,
                me);
        })).pos(8, 118));

        // 返还与降级提示行
        panel.child(new TextWidget<>(IKey.dynamic(() -> {
            int req = requiredSync.getIntValue();
            int cur = currentTierSync.getIntValue();
            int tgt = targetTierSync.getIntValue();
            if (req > 0 && tgt < cur) {
                return EnumChatFormatting.GOLD
                    + StatCollector.translateToLocal("gui.gtnhuniversalcable.upgrader.downgrade_warn");
            }
            if (!creativeSync.getBoolValue() && req > 0) {
                return EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocalFormatted(
                    "gui.gtnhuniversalcable.upgrader.return_preview",
                    CableTier.fromOrdinal(cur).tierName,
                    req);
            }
            int meCnt = meCountSync.getIntValue();
            return EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocalFormatted(
                "gui.gtnhuniversalcable.upgrader.me_sources",
                meCnt);
        })).pos(8, 132));

        // 确认升级按钮
        panel.child(
            new ButtonWidget<>().name("confirmUpgrade")
                .pos(8, 150)
                .size(216, 20)
                .background(GuiTextures.MC_BUTTON)
                .syncHandler(confirmHandler)
                .overlay(IKey.dynamic(() -> {
                    int req = requiredSync.getIntValue();
                    CableTier tgt = CableTier.fromOrdinal(targetTierSync.getIntValue());
                    if (!accessSync.getBoolValue()) {
                        return EnumChatFormatting.RED
                            + StatCollector.translateToLocal("gui.gtnhuniversalcable.upgrader.btn_denied");
                    }
                    if (req <= 0) {
                        return EnumChatFormatting.GRAY
                            + StatCollector.translateToLocal("gui.gtnhuniversalcable.upgrader.btn_same");
                    }
                    if (!creativeSync.getBoolValue() && missingSync.getIntValue() > 0) {
                        return EnumChatFormatting.RED + StatCollector.translateToLocalFormatted(
                            "gui.gtnhuniversalcable.upgrader.btn_missing",
                            missingSync.getIntValue());
                    }
                    return EnumChatFormatting.DARK_GREEN + StatCollector.translateToLocalFormatted(
                        "gui.gtnhuniversalcable.upgrader.btn_confirm",
                        tgt.tierName,
                        req);
                })));

        // 操作反馈状态栏（最多显示单行摘要，完整明细同时输出在聊天栏）
        panel.child(new TextWidget<>(IKey.dynamic(() -> {
            String msg = feedbackSync.getStringValue();
            if (msg == null || msg.isEmpty()) {
                return EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocalFormatted(
                    "gui.gtnhuniversalcable.upgrader.me_sources",
                    meCountSync.getIntValue());
            }
            int sev = severitySync.getIntValue();
            EnumChatFormatting color = sev == 1 ? EnumChatFormatting.DARK_GREEN
                : (sev == 2 ? EnumChatFormatting.RED : EnumChatFormatting.GOLD);
            String trimmed = msg.length() > 38 ? msg.substring(0, 37) + "…" : msg;
            return color + trimmed;
        })).pos(8, 176));

        panel.child(
            new TextWidget<>(IKey.lang("gui.gtnhuniversalcable.upgrader.footer_hint"))
                .pos(8, 190));

        return panel;
    }
}
