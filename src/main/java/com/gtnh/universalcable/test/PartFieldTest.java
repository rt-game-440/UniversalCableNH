package com.gtnh.universalcable.test;

import static net.minecraftforge.common.util.ForgeDirection.*;

import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;

import com.gtnh.universalcable.CommonProxy;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.network.CableNetworkManager;
import com.gtnh.universalcable.tile.TileEntityUniversalCable;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.definitions.IItemDefinition;
import appeng.api.networking.IGridHost;
import appeng.api.networking.security.PlayerSource;
import appeng.api.storage.StorageName;
import appeng.me.GridNode;
import appeng.parts.PartPlacement;
import appeng.parts.automation.PartLevelEmitter;
import appeng.parts.reporting.PartCraftingTerminal;
import appeng.util.item.AEItemStack;
import gregtech.api.enums.ItemList;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

public final class PartFieldTest {
    private final WorldServer world;
    private final FakePlayer player;
    private final int x, y, z;
    private static final ForgeDirection[] SIDES = { UP, DOWN, NORTH, SOUTH };
    public static volatile int[] camera;
    public static volatile boolean opened;
    public static volatile boolean clientRestored;

    PartFieldTest(WorldServer world, int x, int y, int z) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        player = FakePlayerFactory.getMinecraft(world);
    }

    private static void check(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
    }

    private TileEntityUniversalCable cable(int index) {
        return (TileEntityUniversalCable) world.getTileEntity(x + index, y, z);
    }

    private void mount(int index, ForgeDirection side, IItemDefinition definition) {
        ItemStack stack = definition.maybeStack(1).get();
        check(PartPlacement.placeItemPart(stack, player, world, x + index, y, z, side)
            && cable(index).getPart(side) != null, "placement " + index + " " + side);
    }

    void setup() {
        var blocks = AEApi.instance().definitions().blocks();
        var parts = AEApi.instance().definitions().parts();
        FieldTestRunner.placeGTOrAEBlock(world, player, blocks.creativeEnergyController().maybeStack(1).get(),
            x - 2, y, z, null);
        FieldTestRunner.placeGTOrAEBlock(world, player, blocks.iface().maybeStack(1).get(), x - 1, y, z, null);
        for (int i = 0; i <= 10; i++) {
            world.setBlock(x + i, y, z, CommonProxy.CABLE_BLOCKS.get(CableTier.IV), i == 8 ? 0 : i == 9 ? 3 : 4, 3);
            cable(i).setConnected(WEST, true);
            if (i < 10) cable(i).setConnected(EAST, true);
        }
        CableNetworkManager.INSTANCE.rebuildImmediate(cable(0));
        for (int i = 0; i < 10; i++) {
            for (var side : SIDES) mount(i, side, parts.terminal());
        }
        world.setBlock(x + 11, y, z, Blocks.chest);
        world.setBlock(x + 10, y, z - 1, Blocks.redstone_lamp);
        mount(10, SOUTH, parts.craftingTerminal());
        mount(10, EAST, parts.storageBus());
        mount(10, NORTH, parts.levelEmitter());
        var emitter = (PartLevelEmitter) cable(10).getPart(NORTH);
        emitter.getAEInventoryByName(StorageName.CONFIG).putAEStackInSlot(0, iron(1));
        emitter.setReportingValue(64);
        cable(10).setConnected(UP, true);
        cable(10).setConnected(DOWN, true);
        FieldTestRunner.placeGTOrAEBlock(world, player, ItemList.Machine_LV_Macerator.get(1L), x + 10, y + 1, z, SOUTH);
        check(!cable(10).toggleConnection(EAST) && !cable(10).inputEnergyFrom(EAST), "occupied side");
        if (FieldTestRunner.AUTO_TEST_ENABLED && !world.playerEntities.isEmpty()) {
            var viewer = (net.minecraft.entity.player.EntityPlayerMP) world.playerEntities.get(0);
            viewer.capabilities.isFlying = true;
            viewer.sendPlayerAbilities();
            viewer.playerNetServerHandler.setPlayerLocation(x + 9.4, y - 0.8, z + 3.7, 180, 5);
            opened = false;
            camera = new int[] { x + 10, y, z };
        }
    }

    private AEItemStack iron(int count) {
        return AEItemStack.create(new ItemStack(Items.iron_ingot, count));
    }

    void channels(boolean online) {
        int active = 0;
        for (int i = 0; i < 10; i++) {
            for (var side : SIDES) {
                if (cable(i).getPart(side).getGridNode().isActive()) active++;
            }
        }
        check(active == (online ? 40 : 0), "active=" + active);
        if (online) {
            int relay = ((GridNode) ((IGridHost) world.getTileEntity(x - 1, y, z)).getGridNode(UNKNOWN)).getUsedChannels();
            int entry = ((GridNode) cable(0).getGridNode(UNKNOWN)).getUsedChannels();
            int hosted = cable(0).getHostedAEDeviceCount();
            check(relay == 2 && entry == 1 && hosted == 43, "relay=" + relay + " entry=" + entry + " hosted=" + hosted);
        }
    }

    void transfer(int count) {
        var terminal = (PartCraftingTerminal) cable(10).getPart(SOUTH);
        var storage = terminal.getItemInventory();
        var source = new PlayerSource(player, terminal);
        if (count > 0) {
            check(storage.injectItems(iron(count), Actionable.MODULATE, source) == null, "insertion rejected");
        } else {
            var extracted = storage.extractItems(iron(1), Actionable.MODULATE, source);
            check(extracted != null && extracted.getStackSize() == 1, "extract failed");
            check(player.inventory.addItemStackToInventory(extracted.getItemStack()), "inventory full");
        }
        cable(10).injectEnergyUnits(DOWN, 8192, 1);
    }

    void verify(int count) {
        var chest = (TileEntityChest) world.getTileEntity(x + 11, y, z);
        ItemStack item = chest.getStackInSlot(0);
        check(item != null && item.getItem() == Items.iron_ingot && item.stackSize == count, "chest=" + item);
        boolean lit = world.getBlock(x + 10, y, z - 1) == Blocks.lit_redstone_lamp;
        int power = world.getBlock(x + 10, y, z).isProvidingWeakPower(world, x + 10, y, z, SOUTH.ordinal());
        check(lit == (count == 64) && lit == (power > 0), "count=" + count + " lit=" + lit + " output=" + power);
        var machine = (IGregTechTileEntity) world.getTileEntity(x + 10, y + 1, z);
        check(machine.getStoredEU() > 0, "GT unpowered");
    }

    void angle(boolean side) {
        if (!FieldTestRunner.AUTO_TEST_ENABLED || world.playerEntities.isEmpty()) return;
        var viewer = (net.minecraft.entity.player.EntityPlayerMP) world.playerEntities.get(0);
        if (side) viewer.playerNetServerHandler.setPlayerLocation(x + 12.7, y + .45, z - 2.5, 47, 21);
        else viewer.playerNetServerHandler.setPlayerLocation(x + 7, y + 1.35, z + 3.2, -140, 35);
    }

    void conflicts() {
        var parts = AEApi.instance().definitions().parts();
        var stack = parts.terminal().maybeStack(2).get();
        check(!cable(0).canAddPart(stack, WEST), "open face accepted");
        PartPlacement.placeItemPart(stack, player, world, x, y, z, WEST);
        check(stack.stackSize == 2 && cable(0).getPart(WEST) == null, "conflict consumed stack");
        var block = CommonProxy.CABLE_BLOCKS.get(CableTier.IV);
        world.setBlock(x + 1, y + 1, z, block, 0, 3);
        var neighbor = (TileEntityUniversalCable) world.getTileEntity(x + 1, y + 1, z);
        ((com.gtnh.universalcable.block.BlockUniversalCable) block).onPlacedAgainstSide(world, x + 1, y + 1, z, UP);
        check(!neighbor.isConnectedTo(DOWN) && !neighbor.toggleConnection(DOWN)
            && !cable(1).isConnectedTo(UP), "back connection bypass");
        var cutter = gregtech.api.GregTechAPI.sWireCutterList.iterator().next().toStack();
        var original = player.getHeldItem();
        var before = cutter.copy();
        player.inventory.mainInventory[player.inventory.currentItem] = cutter;
        player.setSneaking(true);
        try {
            check(block.onBlockActivated(world, x + 1, y + 1, z, player, UP.ordinal(), .5F, 1, .5F)
                && !neighbor.isConnectedTo(DOWN) && ItemStack.areItemStacksEqual(before, cutter), "sneak cutter");
        } finally {
            player.setSneaking(false);
            player.inventory.mainInventory[player.inventory.currentItem] = original;
        }
        world.setBlockToAir(x + 1, y + 1, z);
        var old = new NBTTagCompound();
        neighbor.writeToNBT(old);
        old.removeTag("uc_parts");
        var restored = new TileEntityUniversalCable();
        restored.readFromNBT(old);
        check(restored.parts() == null && restored.getConnectionMask() == neighbor.getConnectionMask(), "legacy NBT");
    }

    void reload() {
        NBTTagCompound tag = new NBTTagCompound();
        cable(10).writeToNBT(tag);
        world.removeTileEntity(x + 10, y, z);
        TileEntityUniversalCable replacement = new TileEntityUniversalCable();
        replacement.readFromNBT(tag);
        world.setTileEntity(x + 10, y, z, replacement);
        world.markBlockForUpdate(x + 10, y, z);
    }

    void disconnect(boolean disconnect) {
        cable(0).setConnected(WEST, !disconnect);
    }

    void wireless(int[] node, boolean install) {
        int wx = node[0] - 1, wy = node[1], wz = node[2];
        for (int i = 0; i < 10; i++) {
            int px = wx - i;
            if (install) world.setBlock(px, wy, wz, CommonProxy.CABLE_BLOCKS.get(CableTier.IV), 0, 3);
            var host = (TileEntityUniversalCable) world.getTileEntity(px, wy, wz);
            if (install) {
                host.setConnected(EAST, true);
                if (i < 9) host.setConnected(WEST, true);
            }
            for (var side : SIDES) {
                if (install) {
                    var stack = AEApi.instance().definitions().parts().terminal().maybeStack(1).get();
                    check(PartPlacement.placeItemPart(stack, player, world, px, wy, wz, side), "wireless mount");
                } else {
                    check(host.getPart(side).getGridNode().isActive(), "wireless offline " + i);
                }
            }
        }
    }

    void drops() {
        for (int i = 0; i < 3; i++) {
            int px = x + i * 4;
            int py = y + 6;
            world.setBlock(px, py, z, CommonProxy.CABLE_BLOCKS.get(CableTier.IV), 0, 3);
            var host = (TileEntityUniversalCable) world.getTileEntity(px, py, z);
            var def = AEApi.instance().definitions().parts().craftingTerminal();
            check(PartPlacement.placeItemPart(def.maybeStack(1).get(), player, world, px, py, z, SOUTH), "drop setup");
            var terminal = (PartCraftingTerminal) host.getPart(SOUTH);
            terminal.getInventoryByName("crafting").setInventorySlotContents(0, new ItemStack(Items.apple, 3));
            if (i == 0) world.func_147480_a(px, py, z, true);
            else host.onBurnout(i == 1 ? com.gtnh.universalcable.network.ICableNode.BurnoutReason.OVERVOLTAGE_INPUT
                : com.gtnh.universalcable.network.ICableNode.BurnoutReason.OVERCURRENT_BOTTLENECK);
            int apples = 0, panels = 0, wires = 0;
            var area = net.minecraft.util.AxisAlignedBB.getBoundingBox(px - 1, py - 1, z - 1, px + 2, py + 2, z + 2);
            for (Object entity : world.getEntitiesWithinAABB(net.minecraft.entity.item.EntityItem.class, area)) {
                ItemStack item = ((net.minecraft.entity.item.EntityItem) entity).getEntityItem();
                if (item.getItem() == Items.apple) apples += item.stackSize;
                if (def.isSameAs(item)) panels += item.stackSize;
                if (item.getItem() == net.minecraft.item.Item.getItemFromBlock(CommonProxy.CABLE_BLOCKS.get(CableTier.IV)))
                    wires += item.stackSize;
            }
            check(apples == 3 && panels == 1 && wires == (i == 0 ? 1 : 0),
                "drops " + i + " apples=" + apples + " panels=" + panels + " wires=" + wires);
        }
    }

    void setupSecurity() {
        var blocks = AEApi.instance().definitions().blocks();
        int sy = y + 9;
        FieldTestRunner.placeGTOrAEBlock(world, player, blocks.creativeEnergyController().maybeStack(1).get(),
            x, sy, z, null);
        FieldTestRunner.placeGTOrAEBlock(world, player, blocks.security().maybeStack(1).get(), x - 1, sy, z, null);
        var wire = new ItemStack(CommonProxy.CABLE_BLOCKS.get(CableTier.IV));
        check(wire.tryPlaceItemIntoWorld(player, world, x, sy, z, EAST.ordinal(), 1, .5F, .5F), "secured wire");
    }

    void security(boolean install) {
        var host = (TileEntityUniversalCable) world.getTileEntity(x + 1, y + 9, z);
        var guest = FakePlayerFactory.get(world, new com.mojang.authlib.GameProfile(
            java.util.UUID.fromString("737c772b-fbf6-434c-a011-c0cdaeba3005"), "UC_TestGuest"));
        var node = host.getGridNode(UNKNOWN);
        appeng.api.networking.security.ISecurityGrid grid = node.getGrid()
            .getCache(appeng.api.networking.security.ISecurityGrid.class);
        check(grid.isAvailable() && host.canEdit(player) && !host.canEdit(guest),
            "security available=" + grid.isAvailable() + " owner=" + grid.getOwner() + " placed=" + node.getPlayerID());
        var terminal = AEApi.instance().definitions().parts().terminal().maybeStack(1).get();
        check(host.addPart(terminal, NORTH, guest) == null, "guest placement");
        if (install) {
            check(host.addPart(terminal, SOUTH, player) == SOUTH, "owner placement");
        } else {
            check(host.getPart(SOUTH).getGridNode().isActive(), "secured terminal offline");
        }
        check(!PartPlacement.wrenchLogic(guest, world, host.xCoord, host.yCoord, host.zCoord, host,
            new appeng.api.parts.SelectedPart(host.getPart(SOUTH), SOUTH)), "guest removal");
    }

    void crafting() {
        var terminal = (PartCraftingTerminal) cable(10).getPart(SOUTH);
        var matrix = terminal.getInventoryByName("crafting");
        matrix.setInventorySlotContents(0, new ItemStack(Blocks.log));
        var container = new appeng.container.implementations.ContainerCraftingTerm(player.inventory, terminal);
        for (Object slot : container.inventorySlots) {
            if (slot instanceof appeng.container.slot.SlotCraftingTerm output) {
                check(output.getStack() != null, "no log recipe");
                output.doClick(appeng.helpers.InventoryAction.CRAFT_ITEM, player);
            }
        }
        ItemStack result = player.inventory.getItemStack();
        check(result != null && result.getItem() == net.minecraft.item.Item.getItemFromBlock(Blocks.planks)
            && result.stackSize > 0 && matrix.getStackInSlot(0) == null,
            "craft result " + result);
        player.inventory.setItemStack(null);
        container.onContainerClosed(player);
    }

    void setupBuses() {
        var parts = AEApi.instance().definitions().parts();
        world.setBlock(x + 9, y + 1, z, Blocks.chest);
        world.setBlock(x + 9, y - 1, z, Blocks.chest);
        mount(9, UP, parts.importBus());
        mount(9, DOWN, parts.exportBus());
        mount(9, SOUTH, parts.patternTerminal());
        var source = (TileEntityChest) world.getTileEntity(x + 9, y + 1, z);
        source.setInventorySlotContents(0, new ItemStack(Items.gold_ingot, 4));
        source.setInventorySlotContents(1, new ItemStack(Items.apple));
        for (var side : new ForgeDirection[] { UP, DOWN }) {
            var part = (appeng.parts.automation.PartSharedItemBus<?>) cable(9).getPart(side);
            part.getAEInventoryByName(StorageName.CONFIG).putAEStackInSlot(0, AEItemStack.create(new ItemStack(Items.gold_ingot)));
            part.getInventoryByName("upgrades").setInventorySlotContents(0,
                AEApi.instance().definitions().materials().cardSpeed().maybeStack(1).get());
        }
    }

    void checkBuses() {
        var source = (TileEntityChest) world.getTileEntity(x + 9, y + 1, z);
        var output = (TileEntityChest) world.getTileEntity(x + 9, y - 1, z);
        ItemStack transferred = output.getStackInSlot(0);
        check(source.getStackInSlot(0) == null && source.getStackInSlot(1) != null
            && transferred != null && transferred.getItem() == Items.gold_ingot && transferred.stackSize == 4,
            "source=" + source.getStackInSlot(0) + " output=" + transferred);
        var bus = (appeng.parts.automation.PartImportBus) cable(9).getPart(UP);
        check(bus.getInventoryByName("upgrades").getStackInSlot(0) != null
            && bus.getAEInventoryByName(StorageName.CONFIG).getAEStackInSlot(0) != null, "bus config lost");
    }

    void encode() {
        var terminal = (appeng.parts.reporting.PartPatternTerminal) cable(9).getPart(SOUTH);
        terminal.setCraftingRecipe(false);
        terminal.getAEInventoryByName(StorageName.CRAFTING_INPUT).putAEStackInSlot(0, iron(1));
        terminal.getAEInventoryByName(StorageName.CRAFTING_OUTPUT).putAEStackInSlot(0,
            AEItemStack.create(new ItemStack(Items.gold_ingot)));
        var patterns = terminal.getInventoryByName("pattern");
        patterns.setInventorySlotContents(0, AEApi.instance().definitions().materials().blankPattern().maybeStack(1).get());
        check(terminal.encode("FieldTest", world) && patterns.getStackInSlot(1) != null
            && patterns.getStackInSlot(1).hasTagCompound(), "no encoded pattern");
    }

    void fillChannels() {
        world.setBlockToAir(x - 2, y, z);
        var blocks = AEApi.instance().definitions().blocks();
        FieldTestRunner.placeGTOrAEBlock(world, player, blocks.creativeEnergyController().maybeStack(1).get(),
            x - 9, y, z, null);
        for (int i = 2; i <= 8; i++) {
            FieldTestRunner.placeGTOrAEBlock(world, player, blocks.iface().maybeStack(1).get(), x - i, y, z, null);
        }
    }

    void releaseChannel() {
        int used = ((GridNode) ((IGridHost) world.getTileEntity(x - 8, y, z)).getGridNode(UNKNOWN)).getUsedChannels();
        check(used == 8 && !cable(10).getPart(SOUTH).getGridNode().isActive(), "full upstream used=" + used);
        world.setBlockToAir(x - 1, y, z);
        world.setBlock(x - 1, y, z, CommonProxy.CABLE_BLOCKS.get(CableTier.IV), 0, 3);
        cable(-1).setConnected(WEST, true);
        cable(-1).setConnected(EAST, true);
        CableNetworkManager.INSTANCE.rebuildImmediate(cable(-1));
    }

    void verifyRestored() {
        checkBuses();
        verify(63);
        check(cable(10).getPart(SOUTH).getGridNode().isActive(), "terminal offline");
        check(((PartLevelEmitter) cable(10).getPart(NORTH)).getReportingValue() == 64, "threshold reset");
        var terminal = (appeng.parts.reporting.PartPatternTerminal) cable(9).getPart(SOUTH);
        check(terminal.getInventoryByName("pattern").getStackInSlot(1) != null, "pattern lost");
    }

    // 五个独立控制器，各带两格线和八个面板，普通玻璃线也能全部在线。
    void benchmarkSetup(boolean nativeAE) {
        var parts = AEApi.instance().definitions().parts();
        for (int row = 0; row < 5; row++) {
            int bz = z + 10 + row * 4;
            for (int i = 0; i < 3; i++) world.setBlockToAir(x + i, y, bz);
            for (int i = 1; i <= 2; i++) {
                if (nativeAE) {
                    ItemStack wire = parts.cableGlass().stack(appeng.api.util.AEColor.Transparent, 1);
                    check(PartPlacement.placeItemPart(wire, player, world, x + i, y, bz, UP), "glass placement");
                } else {
                    world.setBlock(x + i, y, bz, CommonProxy.CABLE_BLOCKS.get(CableTier.IV), 0, 3);
                    var host = (TileEntityUniversalCable) world.getTileEntity(x + i, y, bz);
                    host.setConnected(WEST, true);
                    if (i == 1) host.setConnected(EAST, true);
                }
                for (var face : SIDES) {
                    check(PartPlacement.placeItemPart(parts.terminal().maybeStack(1).get(), player, world,
                        x + i, y, bz, face), "benchmark mount");
                }
            }
        }
        benchmarkPower(true);
    }

    void benchmarkPower(boolean connect) {
        var controller = AEApi.instance().definitions().blocks().creativeEnergyController();
        for (int row = 0; row < 5; row++) {
            int bz = z + 10 + row * 4;
            if (connect) FieldTestRunner.placeGTOrAEBlock(world, player, controller.maybeStack(1).get(), x, y, bz, null);
            else world.setBlockToAir(x, y, bz);
        }
    }

    int benchmarkOnline() {
        int count = 0;
        for (int row = 0; row < 5; row++) {
            for (int i = 1; i <= 2; i++) {
                var host = (appeng.api.parts.IPartHost) world.getTileEntity(x + i, y, z + 10 + row * 4);
                for (var side : SIDES) {
                    if (host.getPart(side).getGridNode().isActive()) count++;
                }
            }
        }
        return count;
    }

    void finish() {
        channels(true);
        verify(63);
        check(((PartLevelEmitter) cable(10).getPart(NORTH)).getReportingValue() == 64, "threshold lost");
        var host = cable(9);
        for (var side : SIDES) {
            check(PartPlacement.wrenchLogic(player, world, x + 9, y, z, host,
                new appeng.api.parts.SelectedPart(host.getPart(side), side)), "wrench failed");
        }
        check(cable(9) == host && host.parts() == null, "last removal");
    }
}
