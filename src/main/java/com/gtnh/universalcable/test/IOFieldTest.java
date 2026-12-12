package com.gtnh.universalcable.test;

import static net.minecraftforge.common.util.ForgeDirection.*;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import com.gtnh.universalcable.cable.MTEUniversalCable;
import com.gtnh.universalcable.cable.UniversalCables;
import com.gtnh.universalcable.hatch.UniversalHatch;
import com.gtnh.universalcable.hatch.UniversalIO;
import com.gtnh.universalcable.network.CableTier;

import appeng.api.AEApi;
import appeng.api.networking.IGridHost;
import appeng.api.util.AEColor;
import appeng.util.item.AEFluidStack;
import appeng.util.item.AEItemStack;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.implementations.MTEMultiBlockBase;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import gregtech.common.tileentities.machines.MTEHatchInputME;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputBusME;
import gregtech.common.tileentities.machines.outputme.MTEHatchOutputME;

final class IOFieldTest {
    private final WorldServer world;
    private final int x, y, z;

    IOFieldTest(WorldServer world, int x, int y, int z) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private void place(int dx, int dy, int dz, ItemStack stack, ForgeDirection face) {
        FieldTestRunner.placeGTOrAEBlock(world, FakePlayerFactory.getMinecraft(world), stack, x + dx, y + dy, z + dz, face);
    }

    private IGregTechTileEntity tile(int dx, int dz) {
        return (IGregTechTileEntity) world.getTileEntity(x + dx, y, z + dz);
    }

    private UniversalHatch hatch() { return (UniversalHatch) tile(0, 0).getMetaTileEntity(); }

    void setup() {
        var defs = AEApi.instance().definitions();
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = 0; dz <= 2; dz++) {
            world.setBlock(x + dx, y + dy, z + dz, GregTechAPI.sBlockCasings8,
                dx == 0 && dy == 0 && dz == 1 ? 1 : 0, 3);
        }
        world.setBlock(x, y + 1, z + 1, GregTechAPI.sBlockCasings5, 0, 3);
        place(0, 0, 2, ItemList.Machine_Multi_LargeChemicalReactor.get(1), SOUTH);
        place(-1, 0, 0, ItemList.Hatch_Energy_IV.get(1), NORTH);
        place(1, 0, 0, ItemList.Hatch_Maintenance.get(1), NORTH);
        place(0, 0, 0, UniversalIO.stack(), NORTH);
        place(0, 0, -1, defs.parts().cableSmart().stack(AEColor.Red, 1), null);
        place(0, 0, -2, defs.blocks().creativeEnergyController().maybeStack(1).get(), null);
        place(1, 0, -2, UniversalCables.stack(CableTier.IV, 1), null);
        place(2, 0, -2, UniversalIO.stack(), WEST);
        hatch().paint(2, 1);
        tile(1, -2).setColorization((byte) 1);
        tile(2, -2).setColorization((byte) 1);
        place(-1, 0, -2, defs.blocks().drive().maybeStack(1).get(), null);
        var drive = (net.minecraft.inventory.IInventory) world.getTileEntity(x - 1, y, z - 2);
        drive.setInventorySlotContents(0, defs.items().cell64k().maybeStack(1).get());
        drive.setInventorySlotContents(1, fluidCell());
    }

    void connect() {
        MTEUniversalCable cable = (MTEUniversalCable) tile(1, -2).getMetaTileEntity();
        cable.connect(WEST);
        cable.connect(EAST);
    }

    String recipe() {
        InventoryCrafting grid = new InventoryCrafting(new Container() {
            @Override public boolean canInteractWith(EntityPlayer player) { return true; }
        }, 3, 3);
        ItemList[] parts = { ItemList.Hatch_Input_Bus_ME_Advanced, ItemList.Hatch_Input_ME_Advanced,
            ItemList.Hatch_Output_Bus_ME, ItemList.Hatch_Output_ME };
        int[] slots = { 0, 2, 4, 7 };
        for (int i = 0; i < 4; i++) grid.setInventorySlotContents(slots[i], parts[i].get(1));
        var recipes = CraftingManager.getInstance();
        check(ItemStack.areItemStacksEqual(recipes.findMatchingRecipe(grid, world), UniversalIO.stack()), "no IO recipe");
        grid.setInventorySlotContents(0, ItemList.Hatch_Input_Bus_ME.get(1));
        check(!new UniversalIO.Combine().matches(grid, world), "basic hatch accepted");
        ItemStack loaded = parts[0].get(1);
        loaded.setTagCompound(new NBTTagCompound());
        loaded.getTagCompound().setInteger("Inventory", 1);
        grid.setInventorySlotContents(0, loaded);
        check(!new UniversalIO.Combine().matches(grid, world), "inventory consumed");
        return "原生合成表匹配四件进阶输入与 ME 输出，拒绝基础版和带库存材料";
    }

    String network() {
        UniversalHatch h = hatch();
        var wire = ((IGridHost) world.getTileEntity(x, y, z - 1)).getGridNode(UNKNOWN);
        var other = (UniversalHatch) tile(2, -2).getMetaTileEntity();
        check(h.isActive() && other.isActive() && h.getGridNode(NORTH).getGrid() == other.getGridNode(WEST).getGrid(),
            "AE=" + h.isActive() + " UC=" + other.isActive() + " color=" + h.getColor());
        for (int i = 0; i < 4; i++) check(h.role(i).getProxy() == h.getProxy() && h.role(i).isValid(), "view " + i);
        var connection = h.getGridNode(NORTH).getConnections().iterator().next();
        check(connection.getUsedChannels() == 1, "AE link channels=" + connection.getUsedChannels());
        return "原生红色智能线实测 1 频道，四角色共用同一代理，红色万用线缆同网在线";
    }

    String reactor() {
        MTEMultiBlockBase reactor = (MTEMultiBlockBase) tile(0, 2).getMetaTileEntity();
        reactor.fixAllIssues();
        reactor.checkStructure(true, tile(0, 2));
        reactor.checkStructure(true, tile(0, 2));
        check(reactor.mMachine && reactor.mInputBusses.size() == 1 && reactor.mInputHatches.size() == 1
            && reactor.mOutputBusses.size() == 1 && reactor.mOutputHatches.size() == 1 && hatch().mask() == 15,
            "formed=" + reactor.mMachine + " mask=" + hatch().mask());
        return "真实大型化反连续重检两次，唯一物料仓登记四个角色各一次";
    }

    private static ItemStack fluidCell() {
        try {
            Class<?> cells = Class.forName("com.glodblock.github.loader.ItemAndBlockHolder");
            return new ItemStack((net.minecraft.item.Item) cells.getField("CELL64K").get(null));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("AE2FC 64k cell unavailable", failure);
        }
    }

    private gregtech.api.util.GTRecipe productionRecipe() {
        return gregtech.api.recipe.RecipeMaps.multiblockChemicalReactorRecipes.getAllRecipes().stream()
            .filter(r -> r.mEnabled && r.mEUt > 0 && r.mEUt <= 480 && r.mSpecialValue == 0 && r.mInputs.length == 1
                && r.mInputs[0] != null && r.mInputs[0].stackSize > 0 && r.mOutputs.length == 1 && r.mOutputs[0] != null
                && r.mFluidInputs.length == 1 && r.mFluidOutputs.length == 1 && r.mFluidInputs[0] != null
                && r.mFluidOutputs[0] != null && r.getOutputChance(0) == 10000 && r.getFluidOutputChance(0) == 10000
                && !r.mInputs[0].isItemEqual(r.mOutputs[0]) && !r.mFluidInputs[0].isFluidEqual(r.mFluidOutputs[0]))
            .min(java.util.Comparator.comparingInt(r -> r.mDuration)).orElseThrow(() -> new IllegalStateException("no four-way recipe"));
    }

    String startProduction() {
        try {
            var r = productionRecipe();
            var h = hatch();
            var source = new appeng.api.networking.security.MachineSource(h);
            var storage = h.getProxy().getStorage();
            var mode = appeng.api.config.Actionable.MODULATE;
            var items = (MTEHatchInputBusME) h.role(0);
            var fluids = (MTEHatchInputME) h.role(1);
            h.paint(0, 1);
            h.paint(1, 4);
            items.setSlotConfig(0, r.mInputs[0]);
            fluids.setSlotConfig(0, r.mFluidInputs[0]);
            check(storage.getItemInventory().injectItems(AEItemStack.create(r.mInputs[0].copy()), mode, source) == null, "insert item");
            check(storage.getFluidInventory().injectItems(AEFluidStack.create(r.mFluidInputs[0].copy()), mode, source) == null, "insert fluid");
            var machine = (MTEMultiBlockBase) tile(0, 2).getMetaTileEntity();
            tile(-1, 0).increaseStoredEnergyUnits(4000000, false);
            machine.startRecipeProcessing();
            boolean mixed = machine.checkProcessing().wasSuccessful();
            machine.endRecipeProcessing();
            check(!mixed, "cross-color input");
            h.paint(1, 1);
            tile(0, 2).enableWorking();
            machine.fixAllIssues();
            machine.startRecipeProcessing();
            var result = machine.checkProcessing();
            machine.endRecipeProcessing();
            check(result.wasSuccessful(), "same-color: " + result.getDisplayString() + " / " + result.getID()
                + " active=" + h.isActive() + " allowed=" + tile(0, 0).isAllowedToWork());
            return r.mInputs[0] + " + " + r.mFluidInputs[0].amount + "L " + r.mFluidInputs[0].getUnlocalizedName()
                + " 异色隔离后改为同色";
        } catch (appeng.me.GridAccessException e) { throw new IllegalStateException(e); }
    }

    String finishProduction() {
        try {
            var r = productionRecipe();
            var h = hatch();
            var machine = (MTEMultiBlockBase) tile(0, 2).getMetaTileEntity();
            var storage = h.getProxy().getStorage();
            var source = new appeng.api.networking.security.MachineSource(h);
            var mode = appeng.api.config.Actionable.SIMULATE;
            var items = storage.getItemInventory();
            var fluids = storage.getFluidInventory();
            check(items.extractItems(AEItemStack.create(r.mInputs[0].copy()), mode, source) == null
                && fluids.extractItems(AEFluidStack.create(r.mFluidInputs[0].copy()), mode, source) == null,
                "inputs remain: " + machine.getCheckRecipeResult().getID() + " power=" + tile(-1, 0).getStoredEU());
            var item = items.extractItems(AEItemStack.create(r.mOutputs[0].copy()).setStackSize(Integer.MAX_VALUE), mode, source);
            var fluid = fluids.extractItems(AEFluidStack.create(r.mFluidOutputs[0].copy()).setStackSize(Integer.MAX_VALUE), mode, source);
            check(item != null && item.getStackSize() == r.mOutputs[0].stackSize && fluid != null
                && fluid.getStackSize() == r.mFluidOutputs[0].amount, "output=" + item + "/" + fluid + " progress=" + machine.mProgresstime + "/" + machine.mMaxProgresstime);
            return "原料清零，ME 实收 " + r.mOutputs[0] + " + " + fluid.getStackSize() + "L " + r.mFluidOutputs[0].getUnlocalizedName();
        } catch (appeng.me.GridAccessException e) { throw new IllegalStateException(e); }
    }

    String storage(boolean reload) {
        UniversalHatch h = (UniversalHatch) tile(2, -2).getMetaTileEntity();
        var items = (MTEHatchInputBusME) h.role(0);
        var fluids = (MTEHatchInputME) h.role(1);
        var out = (MTEHatchOutputBusME) h.role(2);
        var tank = (MTEHatchOutputME) h.role(3);
        if (!reload) {
            check(out.getProvider().getCacheCapacity() == 1600 && tank.getProvider().getCacheCapacity() == 128000,
                "default capacity");
            items.setSlotConfig(15, new ItemStack(Items.apple));
            fluids.setSlotConfig(15, new FluidStack(FluidRegistry.WATER, 1000));
            h.paint(0, 1);
            h.paint(1, 4);
            out.setInventorySlotContents(0, AEApi.instance().definitions().items().cell4k().maybeStack(1).get());
            out.onContentsChanged(0);
            tank.setInventorySlotContents(0, fluidCell());
            tank.onContentsChanged(0);
            check(tank.getProvider().getCacheCapacity() > 128000, "fluid cell");
            out.getProvider().setRefreshTime(20000);
            tank.getProvider().setRefreshTime(20000);
            out.getProvider().addToCache(AEItemStack.create(new ItemStack(Items.gold_ingot, 37)));
            tank.getProvider().addToCache(AEFluidStack.create(new FluidStack(FluidRegistry.LAVA, 901)));
        }
        check(items.getColor() == 1 && fluids.getColor() == 4 && h.getColor() == 1, "color groups");
        check(items.getSlotConfig(15) != null && fluids.getSlotConfig(15) != null, "filter 16");
        check(out.getProvider().getCacheCapacity() > 1600, "4k capacity=" + out.getProvider().getCacheCapacity());
        check(out.getProvider().getCachedAmount() == 37 && tank.getProvider().getCachedAmount() == 901,
            "cache=" + out.getProvider().getCachedAmount() + "/" + tank.getProvider().getCachedAmount());
        return "独立分色、两路第16槽、4k元件、37件与901L待输出缓存一致";
    }

    String restricted() {
        place(6, 0, 0, ItemList.Machine_Multi_Assemblyline.get(1), NORTH);
        place(8, 0, 0, ItemList.Distillation_Tower.get(1), NORTH);
        place(7, 0, 0, UniversalIO.stack(), NORTH);
        var part = tile(7, 0);
        var io = (UniversalHatch) part.getMetaTileEntity();
        var assembly = (MTEMultiBlockBase) tile(6, 0).getMetaTileEntity();
        check(!assembly.addEnergyInputToMachineList(part, 16) && !assembly.addMaintenanceToMachineList(part, 16)
            && !assembly.addToMachineList(part, 16), "unsupported adder");
        check(assembly.addInputBusToMachineList(part, 16) && io.mask() == UniversalHatch.ITEM_IN
            && assembly.mInputBusses.size() == 1 && assembly.mOutputBusses.isEmpty(), "assembly input");
        assembly.clearHatches();
        check(assembly.addOutputBusToMachineList(part, 16) && io.mask() == UniversalHatch.ITEM_OUT
            && assembly.mInputBusses.isEmpty() && assembly.mOutputBusses.size() == 1, "assembly output");
        assembly.clearHatches();
        var tower = (MTEMultiBlockBase) tile(8, 0).getMetaTileEntity();
        try {
            var height = tower.getClass().getDeclaredField("mHeight");
            height.setAccessible(true);
            height.setInt(tower, 2);
            var adder = tower.getClass().getDeclaredMethod("addLayerOutputHatch", IGregTechTileEntity.class, int.class);
            adder.setAccessible(true);
            check((boolean) adder.invoke(tower, part, 16) && (boolean) adder.invoke(tower, part, 16), "tower layer");
            var layers = tower.getClass().getDeclaredField("mOutputHatchesByLayer");
            layers.setAccessible(true);
            var rows = (java.util.List<?>) layers.get(tower);
            check(((java.util.List<?>) rows.get(0)).isEmpty() && ((java.util.List<?>) rows.get(1)).size() == 1
                && tower.mOutputHatches.isEmpty() && io.mask() == UniversalHatch.FLUID_OUT, "layer leak");
            tower.checkStructure(true, tile(8, 0));
            check(io.mask() == 0, "stale tower layer");
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        return "真实控制器登记：装配线输入输出分离、非 IO 拒绝，蒸馏塔仅第二层登记一次，重检已清除";
    }

    String dismantle() {
        var base = tile(2, -2);
        var old = (UniversalHatch) base.getMetaTileEntity();
        var bus = (MTEHatchOutputBusME) old.role(2);
        var tank = (MTEHatchOutputME) old.role(3);
        var cell = bus.getCellStack();
        var fluid = tank.getCellStack();
        bus.setInventorySlotContents(0, null);
        tank.setInventorySlotContents(0, null);
        bus.onContentsChanged(0);
        tank.onContentsChanged(0);
        check(bus.getProvider().getCacheCapacity() == 1600 && tank.getProvider().getCacheCapacity() == 128000,
            "cell removal");
        bus.getProvider().setCheckMode(true);
        check(!bus.getProvider().storePartial(AEItemStack.create(new ItemStack(Items.iron_ingot)).setStackSize(1601), true),
            "full cache accepted overflow");
        bus.setInventorySlotContents(0, cell);
        tank.setInventorySlotContents(0, fluid);
        bus.onContentsChanged(0);
        tank.onContentsChanged(0);
        java.util.List<?> drops;
        try {
            drops = (java.util.List<?>) base.getClass().getMethod("getDrops").invoke(base);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        ItemStack drop = (ItemStack) drops.get(0);
        check(drops.size() == 1 && drop.isItemEqual(UniversalIO.stack()), "unexpected drops");
        place(2, 0, -2, drop, WEST);
        var placed = (UniversalHatch) tile(2, -2).getMetaTileEntity();
        check(placed != old && !old.isValid(), "old tile still valid");
        check(((MTEHatchOutputME) placed.role(3)).getCellStack() != null, "missing fluid cell");
        return "两路取出元件回到基础容量、满缓存模拟拒绝溢出；GT 掉落物重放：" + storage(true);
    }

    void open() {
        EntityPlayerMP player = (EntityPlayerMP) world.playerEntities.get(0);
        player.playerNetServerHandler.setPlayerLocation(x + 0.5, y, z - 3, 0, 0);
        hatch().onRightclick(tile(0, 0), player);
    }
}
