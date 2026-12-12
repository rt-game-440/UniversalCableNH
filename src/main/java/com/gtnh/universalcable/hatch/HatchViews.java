package com.gtnh.universalcable.hatch;

import java.util.HashSet;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;
import gregtech.common.gui.modularui.hatch.MTEHatchInputBusMEGui;
import gregtech.common.gui.modularui.hatch.MTEHatchInputMEGui;
import gregtech.common.gui.modularui.hatch.MTEHatchOutputBusMEGui;
import gregtech.common.gui.modularui.hatch.MTEHatchOutputMEGui;

import appeng.api.networking.storage.IStackWatcher;
import appeng.api.storage.data.IAEStack;
import appeng.me.helpers.AENetworkProxy;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import gregtech.common.tileentities.machines.MTEHatchInputME;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputBusME;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputME;

final class HatchViews {
    final UniversalHatch owner;
    final Items items;
    final Fluids fluids;
    final ItemOutput itemOutput;
    final FluidOutput fluidOutput;
    final MTEHatch[] roles;

    HatchViews(UniversalHatch owner) {
        this.owner = owner;
        items = new Items();
        fluids = new Fluids();
        itemOutput = new ItemOutput();
        fluidOutput = new FluidOutput();
        roles = new MTEHatch[] { items, fluids, itemOutput, fluidOutput };
        for (MTEHatch role : roles) {
            // setBaseMetaTileEntity would replace the one real MTE on the block.
            ((IOView.Binding) role).uc$bind(owner.getBaseMetaTileEntity());
        }
    }

    // Both native inputs clear their own subscriptions on every filter edit.
    static final class WatchSet extends HashSet<IAEStack> implements IStackWatcher {
        private final IStackWatcher target;

        WatchSet(IStackWatcher target) { this.target = target; }

        @Override
        public boolean add(IAEStack entry) {
            return super.add(entry) && target.add(entry);
        }

        @Override
        public void clear() {
            forEach(target::remove);
            super.clear();
        }
    }

    final class Items extends MTEHatchInputBusME implements IOView {
        boolean checking;

        @Override public void startRecipeProcessing() {
            super.startRecipeProcessing();
            checking = true;
        }

        @Override public gregtech.api.recipe.check.CheckRecipeResult endRecipeProcessing(gregtech.api.metatileentity.implementations.MTEMultiBlockBase controller) {
            checking = false;
            return super.endRecipeProcessing(controller);
        }
        Items() { super("uc.io.Items", true, 6, new String[0], owner.mTextures); }

        @Override
        public ModularPanel buildUI(PosGuiData data, PanelSyncManager sync, UISettings settings) {
            return new MTEHatchInputBusMEGui(this, slots) {
                @Override
                protected ModularPanel getBasePanel(PosGuiData data, PanelSyncManager sync, UISettings settings) {
                    return HatchPanel.subPanel(0, getBasePanelWidth(), getBasePanelHeight());
                }
            }.build(data, sync, settings);
        }

        @Override public UniversalHatch host() { return owner; }
        @Override public boolean isValid() { return owner.isValid(); }
        @Override public AENetworkProxy getProxy() { return owner.getProxy(); }
        @Override public byte ioColor() { return owner.inputColor(0); }
        @Override public void updateAE2ProxyColor() { /* only the shell selects an AE color */ }
    }

    final class Fluids extends MTEHatchInputME implements IOView {
        Fluids() { super("uc.io.Fluids", true, 9, new String[0], owner.mTextures); }

        @Override
        public ModularPanel buildUI(PosGuiData data, PanelSyncManager sync, UISettings settings) {
            return new FluidPanel().build(data, sync, settings);
        }

        private final class FluidPanel extends MTEHatchInputMEGui implements IOView.FluidPage {
            FluidPanel() { super(Fluids.this, Fluids.this.slots); }

            @Override
            protected ModularPanel getBasePanel(PosGuiData data, PanelSyncManager sync, UISettings settings) {
                return HatchPanel.subPanel(1, getBasePanelWidth(), getBasePanelHeight());
            }
        }

        @Override public UniversalHatch host() { return owner; }
        @Override public boolean isValid() { return owner.isValid(); }
        @Override public AENetworkProxy getProxy() { return owner.getProxy(); }
        @Override public byte ioColor() { return owner.inputColor(1); }
        @Override public void updateAE2ProxyColor() { /* only the shell selects an AE color */ }
    }

    final class ItemOutput extends MTEHatchOutputBusME implements IOView {
        ItemOutput() { super("uc.io.ItemOutput", 4, new String[0], owner.mTextures); }

        @Override
        public ModularPanel buildUI(PosGuiData data, PanelSyncManager sync, UISettings settings) {
            return new MTEHatchOutputBusMEGui(this) {
                @Override
                protected ModularPanel getBasePanel(PosGuiData data, PanelSyncManager sync, UISettings settings) {
                    return HatchPanel.subPanel(2, getBasePanelWidth(), getBasePanelHeight());
                }
            }.build(data, sync, settings);
        }

        @Override public UniversalHatch host() { return owner; }
        @Override public boolean isValid() { return owner.isValid(); }
        @Override public AENetworkProxy getProxy() { return owner.getProxy(); }
    }

    final class FluidOutput extends MTEHatchOutputME implements IOView {
        FluidOutput() { super("uc.io.FluidOutput", 4, new String[0], owner.mTextures); }

        @Override
        public ModularPanel buildUI(PosGuiData data, PanelSyncManager sync, UISettings settings) {
            return new MTEHatchOutputMEGui(this) {
                @Override
                protected ModularPanel getBasePanel(PosGuiData data, PanelSyncManager sync, UISettings settings) {
                    return HatchPanel.subPanel(3, getBasePanelWidth(), getBasePanelHeight());
                }
            }.build(data, sync, settings);
        }

        @Override public UniversalHatch host() { return owner; }
        @Override public boolean isValid() { return owner.isValid(); }
        @Override public AENetworkProxy getProxy() { return owner.getProxy(); }
    }
}
