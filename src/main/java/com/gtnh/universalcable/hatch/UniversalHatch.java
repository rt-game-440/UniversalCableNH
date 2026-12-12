package com.gtnh.universalcable.hatch;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StatCollector;
import net.minecraftforge.common.util.ForgeDirection;

import com.cleanroommc.modularui.factory.PosGuiData;
import com.cleanroommc.modularui.screen.ModularPanel;
import com.cleanroommc.modularui.screen.UISettings;
import com.cleanroommc.modularui.value.sync.PanelSyncManager;

import appeng.api.implementations.IPowerChannelState;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.events.MENetworkChannelsChanged;
import appeng.api.networking.events.MENetworkEventSubscribe;
import appeng.api.networking.security.BaseActionSource;
import appeng.api.networking.storage.IStackWatcher;
import appeng.api.networking.storage.IStackWatcherHost;
import appeng.api.storage.ICellContainer;
import appeng.api.storage.IMEInventory;
import appeng.api.storage.IMEInventoryHandler;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEStack;
import appeng.api.storage.data.IItemList;
import appeng.api.util.AECableType;
import appeng.api.util.AEColor;
import appeng.api.util.DimensionalCoord;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import gregtech.api.enums.Dyes;
import gregtech.api.interfaces.IIconContainer;
import gregtech.client.iconContainers.blocks.GTCustomBlockIconContainer;
import gregtech.api.interfaces.IMEConnectable;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatch;
import gregtech.api.metatileentity.implementations.MTEHatchOutput;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.api.render.TextureFactory;
import gregtech.api.util.GTUtility;

@IMetaTileEntity.SkipGenerateDescription
public final class UniversalHatch extends MTEHatch implements IGridProxyable, ICellContainer, IStackWatcherHost,
    IMEConnectable, IPowerChannelState {

    public static final int ITEM_IN = 1, FLUID_IN = 2, ITEM_OUT = 4, FLUID_OUT = 8;
    public static final int ALL_IO = ITEM_IN | FLUID_IN | ITEM_OUT | FLUID_OUT;
    private final Map<MTEMultiBlockBase, Integer> controllers = new WeakHashMap<>();
    private final byte[] colors = { -1, -1 };
    private static final IIconContainer OFF = GTCustomBlockIconContainer.create("gtnhuniversalcable", "uc_io");
    private static final IIconContainer ON = GTCustomBlockIconContainer.create("gtnhuniversalcable", "uc_io_active");
    private boolean allSides;
    private HatchViews views;
    private AENetworkProxy proxy;

    UniversalHatch(int id) {
        super(id, "hatch.uc.io", "ME Universal IO Hatch", 9, 0, new String[0]);
    }

    private UniversalHatch(UniversalHatch sample) {
        super(sample.mName, 9, 0, sample.mDescriptionArray, sample.mTextures);
    }

    @Override public IMetaTileEntity newMetaEntity(IGregTechTileEntity tile) { return new UniversalHatch(this); }
    @Override public String[] getDescription() { return new String[] { tr("desc"), tr("color"), tr("cell") }; }
    static String tr(String key) { return StatCollector.translateToLocal("uc.io." + key); }

    HatchViews views() {
        if (views == null) views = new HatchViews(this);
        return views;
    }

    public MTEHatch role(int index) { return views().roles[index]; }

    // GT's non-separated recipe path queries the real tile, not the bus in mInputBusses.
    @Override public int getSizeInventory() {
        return views != null && views.items.checking ? views.items.getSizeInventory() : 0;
    }

    @Override public ItemStack getStackInSlot(int index) {
        return views != null && views.items.checking ? views.items.getStackInSlot(index) : null;
    }

    public boolean attach(MTEMultiBlockBase machine, int casing, int mask) {
        if (!isValid() || mask == 0) return false;
        HatchViews v = views();
        if ((mask & ITEM_IN) != 0) {
            v.items.mRecipeMap = machine.getRecipeMap();
            register(machine, machine.mInputBusses, v.items);
        }
        if ((mask & FLUID_IN) != 0) {
            v.fluids.mRecipeMap = machine.getRecipeMap();
            register(machine, machine.mInputHatches, v.fluids);
        }
        if ((mask & ITEM_OUT) != 0) register(machine, machine.mOutputBusses, v.itemOutput);
        if ((mask & FLUID_OUT) != 0) register(machine, machine.mOutputHatches, v.fluidOutput);
        return remember(machine, casing, mask);
    }

    public boolean attachLayer(MTEMultiBlockBase machine, int casing, List<MTEHatchOutput> layer) {
        if (!isValid()) return false;
        register(machine, layer, views().fluidOutput);
        return remember(machine, casing, FLUID_OUT);
    }

    private boolean remember(MTEMultiBlockBase machine, int casing, int mask) {
        controllers.merge(machine, mask, (a, b) -> a | b);
        updateTexture(casing);
        updateCraftingIcon(machine.getMachineCraftingIcon(), machine.getBaseMetaTileEntity());
        return true;
    }

    private static <T extends MTEHatch> void register(MTEMultiBlockBase machine, List<T> list, T role) {
        if (!list.contains(role)) {
            list.add(role);
            machine.addIfSmartInput(role);
        }
    }

    public static void detach(MTEMultiBlockBase machine, List<?> list) {
        for (Object role : list) {
            if (role instanceof IOView view && view.host().controllers.remove(machine) != null) {
                view.host().updateCraftingIcon(null, machine.getBaseMetaTileEntity());
            }
        }
    }

    public int mask() {
        int result = 0;
        for (var entry : controllers.entrySet()) if (entry.getKey().isValid()) result |= entry.getValue();
        return result;
    }

    public byte inputColor(int group) { return group == 2 ? getColor() : colors[group]; }

    public void paint(int group, int dye) {
        if (group < 0 || group > 2 || dye < -1 || dye > 15) return;
        if (group == 2) getBaseMetaTileEntity().setColorization((byte) dye);
        else {
            colors[group] = (byte) dye;
            for (var machine : controllers.keySet()) {
                if (machine.isValid()) machine.scheduleRecipeCheck(gregtech.common.tileentities.machines.RecipeCheckReason.IMMEDIATE);
            }
        }
        markDirty();
    }

    @Override
    public AENetworkProxy getProxy() {
        if (proxy == null) {
            proxy = new AENetworkProxy(this, "proxy", UniversalIO.stack(), true);
            proxy.setFlags(GridFlags.REQUIRE_CHANNEL);
            onFacingChange();
        }
        return proxy;
    }

    @Override public void onFacingChange() {
        if (proxy != null && getBaseMetaTileEntity() != null) proxy.setValidSides(allSides
            ? EnumSet.complementOf(EnumSet.of(ForgeDirection.UNKNOWN)) : EnumSet.of(getBaseMetaTileEntity().getFrontFacing()));
    }
    @Override public void onColorChangeServer(byte raw) {
        byte dye = getColor();
        getProxy().setColor(UniversalIO.aeColor(dye));
        if (proxy.isReady() && proxy.getNode() != null) proxy.getNode().updateState();
    }
    @Override public boolean connectsToAllSides() { return allSides; }
    @Override public void setConnectsToAllSides(boolean value) {
        allSides = value;
        onFacingChange();
        markDirty();
    }
    @Override public boolean onWireCutterRightClick(ForgeDirection side, ForgeDirection target, EntityPlayer player,
        float x, float y, float z, ItemStack tool) {
        setConnectsToAllSides(!allSides);
        GTUtility.sendChatTrans(player, "GT5U.hatch.additionalConnection." + allSides);
        return true;
    }
    @Override public AECableType getCableConnectionType(ForgeDirection side) {
        return getProxy().getConnectableSides().contains(side) ? AECableType.SMART : AECableType.NONE;
    }
    @Override public IGridNode getGridNode(ForgeDirection side) { return getProxy().getNode(); }
    @Override public IGridNode getActionableNode() { return getProxy().getNode(); }
    @Override public boolean isPowered() { return getProxy().isPowered(); }
    @Override public boolean isActive() { return getProxy().isActive(); }
    @Override public DimensionalCoord getLocation() { return new DimensionalCoord((net.minecraft.tileentity.TileEntity) getBaseMetaTileEntity()); }
    @Override public void securityBreak() {}
    @Override public void saveChanges(IMEInventory inventory) { markDirty(); }
    @Override public int getPriority() { return 0; }
    @Override public List<IMEInventoryHandler> getCellArray(StorageChannel channel) {
        if (channel == StorageChannel.ITEMS) return views().itemOutput.getCellArray(channel);
        if (channel == StorageChannel.FLUIDS) return views().fluidOutput.getCellArray(channel);
        return java.util.Collections.emptyList();
    }
    @MENetworkEventSubscribe
    public void channels(MENetworkChannelsChanged event) {
        views().itemOutput.getProvider().updateCell();
        views().fluidOutput.getProvider().updateCell();
    }
    @Override public void updateWatcher(IStackWatcher watcher) {
        views().items.updateWatcher(watcher == null ? null : new HatchViews.WatchSet(watcher));
        views().fluids.updateWatcher(watcher == null ? null : new HatchViews.WatchSet(watcher));
    }
    @Override public void onStackChange(IItemList list, IAEStack stack, IAEStack delta, BaseActionSource source, StorageChannel channel) {
        if (channel == StorageChannel.ITEMS) views().items.onStackChange(list, stack, delta, source, channel);
        if (channel == StorageChannel.FLUIDS) views().fluids.onStackChange(list, stack, delta, source, channel);
    }

    @Override public void onFirstTick(IGregTechTileEntity tile) {
        super.onFirstTick(tile);
        onFacingChange();
        onColorChangeServer(getColor());
        getProxy().onReady();
    }
    @Override public void onPostTick(IGregTechTileEntity tile, long tick) {
        if (tile.isServerSide()) for (MTEHatch role : views().roles) role.onPostTick(tile, tick);
    }
    @Override public boolean isFacingValid(ForgeDirection side) { return side != ForgeDirection.UNKNOWN; }
    @Override public boolean isAccessAllowed(EntityPlayer player) { return true; }
    @Override protected boolean forceUseMui2() { return true; }
    @Override public boolean onRightclick(IGregTechTileEntity base, EntityPlayer player) {
        if (base.isServerSide()) openGui(player);
        return true;
    }
    @Override public ModularPanel buildUI(PosGuiData data, PanelSyncManager sync, UISettings settings) {
        return HatchPanel.create(this, data, sync, settings);
    }
    @Override public ITexture[] getTexturesActive(ITexture base) {
        return new ITexture[] { base, TextureFactory.of(ON) };
    }
    @Override public ITexture[] getTexturesInactive(ITexture base) {
        return new ITexture[] { base, TextureFactory.of(OFF) };
    }

    // GT saves only the real tile inventory. The four native inventories belong here, including cell NBT.
    private void saveViews(NBTTagCompound root) {
        NBTTagCompound state = new NBTTagCompound();
        state.setByteArray("groups", colors.clone());
        state.setBoolean("allSides", allSides);
        for (int i = 0; i < 4; i++) {
            MTEHatch role = role(i);
            NBTTagCompound tag = new NBTTagCompound();
            role.saveNBTData(tag);
            tag.removeTag("proxy");
            for (int slot = 0; slot < role.mInventory.length; slot++) {
                ItemStack stack = role.mInventory[slot];
                if (stack != null) tag.setTag("slot" + slot, GTUtility.saveItem(stack));
            }
            state.setTag("view" + i, tag);
        }
        root.setTag("ucIO", state);
    }
    @Override public void saveNBTData(NBTTagCompound tag) {
        super.saveNBTData(tag);
        saveViews(tag);
        getProxy().writeToNBT(tag);
    }
    @Override public void setItemNBT(NBTTagCompound tag) {
        super.setItemNBT(tag);
        saveViews(tag);
    }
    @Override public void loadNBTData(NBTTagCompound root) {
        super.loadNBTData(root);
        if (root.hasKey("proxy")) getProxy().readFromNBT(root);
        if (!root.hasKey("ucIO")) return;
        NBTTagCompound state = root.getCompoundTag("ucIO");
        byte[] saved = state.getByteArray("groups");
        if (saved.length == 2) System.arraycopy(saved, 0, colors, 0, 2);
        allSides = state.getBoolean("allSides");
        for (int i = 0; i < 4; i++) {
            MTEHatch role = role(i);
            NBTTagCompound tag = state.getCompoundTag("view" + i);
            for (int slot = 0; slot < role.mInventory.length; slot++) {
                role.mInventory[slot] = GTUtility.loadItem(tag, "slot" + slot);
            }
            role.loadNBTData(tag);
        }
        onFacingChange();
    }
}
