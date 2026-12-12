package com.gtnh.universalcable.test;

import static net.minecraftforge.common.util.ForgeDirection.DOWN;
import static net.minecraftforge.common.util.ForgeDirection.EAST;
import static net.minecraftforge.common.util.ForgeDirection.NORTH;
import static net.minecraftforge.common.util.ForgeDirection.SOUTH;
import static net.minecraftforge.common.util.ForgeDirection.UNKNOWN;
import static net.minecraftforge.common.util.ForgeDirection.UP;
import static net.minecraftforge.common.util.ForgeDirection.WEST;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.Vec3;
import net.minecraft.world.ChunkPosition;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidHandler;

import com.gtnh.universalcable.cable.MTEUniversalCable;
import com.gtnh.universalcable.cable.UniversalCables;
import com.gtnh.universalcable.network.CableSize;
import com.gtnh.universalcable.network.CableTier;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.definitions.IItemDefinition;
import appeng.api.implementations.ICraftingPatternItem;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridHost;
import appeng.api.networking.energy.IAEPowerStorage;
import appeng.api.networking.security.ISecurityGrid;
import appeng.api.networking.security.PlayerSource;
import appeng.api.parts.BusSupport;
import appeng.api.parts.IPartHost;
import appeng.api.parts.PartItemStack;
import appeng.api.parts.SelectedPart;
import appeng.api.storage.StorageName;
import appeng.api.util.AEColor;
import appeng.items.parts.ItemMultiPart;
import appeng.items.parts.PartType;
import appeng.me.GridNode;
import appeng.parts.PartPlacement;
import appeng.parts.automation.PartFormationPlane;
import appeng.parts.automation.PartLevelEmitter;
import appeng.parts.automation.PartSharedItemBus;
import appeng.parts.p2p.PartP2PTunnel;
import appeng.parts.reporting.PartCraftingTerminal;
import appeng.parts.reporting.PartPatternTerminal;
import appeng.parts.reporting.PartStorageMonitor;
import appeng.tile.powersink.AERootPoweredTile;
import appeng.util.item.AEItemStack;
import com.mojang.authlib.GameProfile;
import gregtech.api.enums.ItemList;
import gregtech.api.enums.Materials;
import gregtech.api.enums.OrePrefixes;
import gregtech.api.graphs.GenerateNodeMapPower;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseMetaPipeEntity;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import gregtech.api.metatileentity.implementations.MTECable;
import gregtech.api.util.GTOreDictUnificator;

final class PartFieldTest {
    private final WorldServer world;
    private final FakePlayer player;
    private final int x, y, z;
    PartFieldTest(WorldServer world, int x, int y, int z) {
        this.world = world;
        this.player = FakePlayerFactory.getMinecraft(world);
        this.x = x;
        this.y = y;
        this.z = z;
    }
    private static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    private MTEUniversalCable cable(int i) {
        return (MTEUniversalCable) ((IGregTechTileEntity) world.getTileEntity(x + i, y, z)).getMetaTileEntity();
    }

    private IPartHost host(int i) {
        return PartPlacement.getExistingHost(world.getTileEntity(x + i, y, z));
    }

    private static List<PartType> types() {
        var item = (ItemMultiPart) AEApi.instance().definitions().parts().terminal().maybeStack(1).get().getItem();
        List<PartType> result = new ArrayList<>();
        for (PartType type : PartType.values()) {
            if (type == PartType.InvalidType || type.isCable()) continue;
            var stack = new ItemStack(item, 1, type.baseDamage);
            if (item.getTypeByStack(stack) != type) continue;
            if (item.createPartFromItemStack(stack).canBePlacedOn(BusSupport.CABLE)) result.add(type);
        }
        check(result.size() >= 30 && result.contains(PartType.Terminal), "注册表异常 " + result);
        return result;
    }

    private void place(int i, ItemStack stack) {
        FieldTestRunner.placeGTOrAEBlock(world, player, stack, x + i, y, z, null);
    }

    String setup() {
        var defs = AEApi.instance().definitions();
        var item = defs.parts().terminal().maybeStack(1).get().getItem();
        place(-2, defs.blocks().creativeEnergyController().maybeStack(1).get());
        place(-1, defs.blocks().iface().maybeStack(1).get());
        List<PartType> types = types();
        for (int i = 0; i < types.size(); i++) {
            place(i, UniversalCables.stack(CableTier.IV, CableSize.VALUES[i % CableSize.VALUES.length], 1));
            cable(i).connect(WEST);
            var type = types.get(i);
            var stack = new ItemStack(item, 1, type.baseDamage);
            check(PartPlacement.placeItemPart(stack, player, world, x + i, y, z, SOUTH)
                && host(i) != null && host(i).getPart(SOUTH) != null, "安装失败 " + type);
        }
        world.setBlock(x + types.indexOf(PartType.StorageBus), y, z + 1, Blocks.chest);
        return types.size() + " 种真实部件同格安装：" + types;
    }

    String verify(boolean remove) {
        List<PartType> types = types();
        int active = 0, required = 0;
        for (int i = 0; i < types.size(); i++) {
            var type = types.get(i);
            var part = host(i).getPart(SOUTH);
            check(part != null, "丢失 " + type);
            check(part.getItemStack(PartItemStack.World).getItemDamage() == type.baseDamage, "部件变型 " + type);
            if (part.getGridNode() != null) {
                if (part.getGridNode().hasFlag(GridFlags.REQUIRE_CHANNEL)) required++;
                check(part.getGridNode().isActive() && part.getGridNode().getGrid() == cable(0).getGridNode(UNKNOWN).getGrid(),
                    "未接入网络 " + type);
                active++;
            }
        }
        int used = ((GridNode) cable(0).getGridNode(UNKNOWN)).getUsedChannels();
        int hosted = cable(0).getHostedAEDeviceCount();
        check(used == 1 && hosted == required && hosted > 8, "入口=" + used + " 挂载=" + hosted);
        if (remove) {
            for (int i = 0; i < types.size(); i++) {
                var host = host(i);
                var expected = host.getPart(SOUTH).getItemStack(PartItemStack.Wrench);
                int before = count(x + i, y, expected);
                check(PartPlacement.wrenchLogic(player, world, x + i, y, z, host, new SelectedPart(host.getPart(SOUTH), SOUTH))
                    && host(i) == host && host.getPart(SOUTH) == null, "拆除失败 " + types.get(i));
                check(count(x + i, y, expected) == before + 1, "掉落数量异常 " + types.get(i));
            }
        }
        return "部件=" + types.size() + " 在线节点=" + active + " 入口=" + used + " 频道设备=" + hosted + " 拆除=" + remove;
    }

    private int count(int px, int py, ItemStack expected) {
        int n = 0;
        var area = AxisAlignedBB.getBoundingBox(px - 2, py - 1, z - 2, px + 3, py + 3, z + 3);
        for (Object entity : world.getEntitiesWithinAABB(EntityItem.class, area)) {
            ItemStack item = ((EntityItem) entity).getEntityItem();
            if (expected.isItemEqual(item)) n += item.stackSize;
        }
        return n;
    }

    private int dropX(int index) { return x + index * 7; }

    private int dropY() { return y + 6; }

    void setupDrops() {
        for (int i = 0; i < 4; i++) {
            int px = dropX(i), py = dropY();
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) world.setBlock(px + dx, py - 1, z + dz, Blocks.stone);
            }
            var wire = UniversalCables.stack(CableTier.IV, CableSize.X1, 1);
            FieldTestRunner.placeGTOrAEBlock(world, player, wire, px, py, z, null);
            var panel = AEApi.instance().definitions().parts().craftingTerminal().maybeStack(1).get();
            var host = PartPlacement.getExistingHost(world.getTileEntity(px, py, z));
            check(host.addPart(panel, SOUTH, player) == SOUTH, "掉落测试安装");
            var terminal = (PartCraftingTerminal) host.getPart(SOUTH);
            terminal.getInventoryByName("crafting").setInventorySlotContents(0, new ItemStack(Items.apple, 3));
            if (i == 2) {
                for (var side : new ForgeDirection[] { EAST, WEST }) {
                    FieldTestRunner.placeGTOrAEBlock(world, player, ItemList.Machine_IV_Macerator.get(1L), px + side.offsetX,
                        py, z, SOUTH);
                    var machine = (IGregTechTileEntity) world.getTileEntity(px + side.offsetX, py, z);
                    ((MTEBasicMachine) machine.getMetaTileEntity()).setMainFacing(SOUTH);
                    ((MTEUniversalCable) ((IGregTechTileEntity) host).getMetaTileEntity()).connect(side);
                }
            }
        }
    }

    void burn() {
        int py = dropY();
        world.func_147480_a(dropX(0), py, z, true);
        ((IGregTechTileEntity) world.getTileEntity(dropX(1), py, z)).injectEnergyUnits(UNKNOWN, 32768, 1);
        long accepted = ((IGregTechTileEntity) world.getTileEntity(dropX(2), py, z)).injectEnergyUnits(UNKNOWN, 8192, 64);
        check(accepted >= 2, "旧 1x 线未突破原额定电流: " + accepted);
        FieldTestRunner.placeGTOrAEBlock(world, player, UniversalCables.stack(CableTier.LuV, CableSize.X1, 1), dropX(3) + 1, py, z, null);
        var low = (IGregTechTileEntity) world.getTileEntity(dropX(3), py, z);
        ((MTEUniversalCable) low.getMetaTileEntity()).connect(EAST);
    }

    void verifyDrops() {
        for (int i = 0; i < 4; i++) {
            int px = dropX(i), py = dropY();
            var panel = AEApi.instance().definitions().parts().craftingTerminal().maybeStack(1).get();
            var wire = UniversalCables.stack(CableTier.IV, 1);
            var apple = new ItemStack(Items.apple);
            if (i == 2) {
                var host = PartPlacement.getExistingHost(world.getTileEntity(px, py, z));
                check(host != null && host.getPart(SOUTH) instanceof PartCraftingTerminal terminal
                    && terminal.getInventoryByName("crafting").getStackInSlot(0).stackSize == 3
                    && count(px, py, panel) == 0 && count(px, py, apple) == 0, "大电流损坏线缆或部件");
                continue;
            }
            check(world.getTileEntity(px, py, z) == null && count(px, py, panel) == 1 && count(px, py, apple) == 3
                && count(px, py, wire) == (i == 0 ? 1 : 0), "掉落异常 " + i + " block=" + world.getBlock(px, py, z)
                    + " panel=" + count(px, py, panel) + " apples=" + count(px, py, apple) + " wire=" + count(px, py, wire));
        }
    }

    void conflicts() {
        var stack = AEApi.instance().definitions().parts().terminal().maybeStack(2).get();
        var cover = ItemList.Cover_Shutter.get(1L);
        var host = host(0);
        for (var side : new ForgeDirection[] { WEST, SOUTH }) {
            check(!host.canAddPart(stack, side) && !cable(0).allowCoverOnSide(side, cover), "占用面可装部件/覆盖板");
            PartPlacement.placeItemPart(stack, player, world, x, y, z, side);
            check(stack.stackSize == 2, "失败扣物品");
        }
        check(cable(0).connect(SOUTH) == 0 && !cable(0).isConnectedAtSide(SOUTH), "部件面被连通");
        FieldTestRunner.placeGTOrAEBlock(world, player, UniversalCables.stack(CableTier.IV, CableSize.X1, 1), x, y, z + 1, null);
        var neighbor = (MTEUniversalCable) ((IGregTechTileEntity) world.getTileEntity(x, y, z + 1)).getMetaTileEntity();
        check(neighbor.connect(NORTH) == 0 && !neighbor.isConnectedAtSide(NORTH), "反向连接绕过互斥");
        world.setBlockToAir(x, y, z + 1);
        player.inventory.mainInventory[player.inventory.currentItem] = cover;
        player.setSneaking(true);
        try {
            ((IGregTechTileEntity) host).onRightclick(player, NORTH, .5f, .5f, 0);
        } finally {
            player.setSneaking(false);
            player.inventory.mainInventory[player.inventory.currentItem] = null;
        }
        check(((IGregTechTileEntity) host).hasCoverAtSide(NORTH) && !host.canAddPart(stack, NORTH)
            && cable(0).connect(NORTH) == 0, "GT 覆盖板面冲突");
    }

    void security(boolean install) {
        var host = host(0);
        var guest = FakePlayerFactory.get(world, new GameProfile(
            UUID.fromString("737c772b-fbf6-434c-a011-c0cdaeba3005"), "UC_TestGuest"));
        if (install) {
            var plain = new PartFieldTest(world, x, y + 4, z);
            plain.place(0, UniversalCables.stack(CableTier.IV, CableSize.X4, 1));
            var panel = AEApi.instance().definitions().parts().terminal().maybeStack(2).get();
            PartPlacement.placeItemPart(panel, guest, world, x, y + 4, z, NORTH);
            check(panel.stackSize == 2 && plain.host(0).getPart(NORTH) == null, "无安全终端时访客安装");
            check(plain.host(0).addPart(panel, NORTH, player) == NORTH, "无安全终端时所有者安装");
            check(!PartPlacement.wrenchLogic(guest, world, x, y + 4, z, plain.host(0),
                new SelectedPart(plain.host(0).getPart(NORTH), NORTH)), "无安全终端时访客拆除");
        }
        ISecurityGrid grid = cable(0).getGridNode(UNKNOWN).getGrid().getCache(ISecurityGrid.class);
        check(grid.isAvailable(), "安全终端未启用");
        var stack = AEApi.instance().definitions().parts().terminal().maybeStack(2).get();
        PartPlacement.placeItemPart(stack, guest, world, x, y, z, NORTH);
        check(stack.stackSize == 2 && host.getPart(NORTH) == null, "访客安装");
        if (install) check(host.addPart(stack, SOUTH, player) == SOUTH, "所有者安装");
        var selection = new SelectedPart(host.getPart(SOUTH), SOUTH);
        check(selection.part != null && !PartPlacement.wrenchLogic(guest, world, x, y, z, host, selection), "访客拆除");
        if (!install) check(PartPlacement.wrenchLogic(player, world, x, y, z, host, selection), "所有者拆除");
    }

    private void mount(int i, ForgeDirection side, IItemDefinition def) {
        check(host(i).addPart(def.maybeStack(1).get(), side, player) == side, "安装 " + i + side);
    }

    void bench() {
        var blocks = AEApi.instance().definitions().blocks();
        var parts = AEApi.instance().definitions().parts();
        place(-2, blocks.creativeEnergyController().maybeStack(1).get());
        place(-3, blocks.security().maybeStack(1).get());
        for (int i = -1; i <= 2; i++) {
            place(i, UniversalCables.stack(CableTier.IV, CableSize.X4, 1));
            cable(i).connect(WEST);
        }
        world.setBlock(x + 3, y, z, Blocks.chest);
        world.setBlock(x + 2, y, z - 1, Blocks.redstone_lamp);
        mount(2, SOUTH, parts.craftingTerminal());
        mount(2, EAST, parts.storageBus());
        mount(2, NORTH, parts.levelEmitter());
        var emitter = (PartLevelEmitter) host(2).getPart(NORTH);
        emitter.getAEInventoryByName(StorageName.CONFIG).putAEStackInSlot(0, iron(1));
        emitter.setReportingValue(64);
        mount(1, SOUTH, parts.patternTerminal());
        setupBuses();
    }

    private AEItemStack iron(int count) {
        return AEItemStack.create(new ItemStack(Items.iron_ingot, count));
    }

    void setupBuses() {
        var parts = AEApi.instance().definitions().parts();
        world.setBlock(x + 1, y + 1, z, Blocks.chest);
        world.setBlock(x + 1, y - 1, z, Blocks.chest);
        mount(1, UP, parts.importBus());
        mount(1, DOWN, parts.exportBus());
        var source = (TileEntityChest) world.getTileEntity(x + 1, y + 1, z);
        source.setInventorySlotContents(0, new ItemStack(Items.gold_ingot, 4));
        source.setInventorySlotContents(1, new ItemStack(Items.apple));
        for (var side : new ForgeDirection[] { UP, DOWN }) {
            var part = (PartSharedItemBus<?>) host(1).getPart(side);
            part.getAEInventoryByName(StorageName.CONFIG).putAEStackInSlot(0, AEItemStack.create(new ItemStack(Items.gold_ingot)));
            part.getInventoryByName("upgrades").setInventorySlotContents(0,
                AEApi.instance().definitions().materials().cardSpeed().maybeStack(1).get());
        }
    }

    void checkBuses() {
        var source = (TileEntityChest) world.getTileEntity(x + 1, y + 1, z);
        var output = (TileEntityChest) world.getTileEntity(x + 1, y - 1, z);
        ItemStack transferred = output.getStackInSlot(0);
        check(source.getStackInSlot(0) == null && source.getStackInSlot(1) != null
            && transferred != null && transferred.getItem() == Items.gold_ingot && transferred.stackSize == 4,
            "source=" + source.getStackInSlot(0) + " output=" + transferred);
        var speed = AEApi.instance().definitions().materials().cardSpeed().maybeStack(1).get();
        for (var side : new ForgeDirection[] { UP, DOWN }) {
            var bus = (PartSharedItemBus<?>) host(1).getPart(side);
            var filter = bus.getAEInventoryByName(StorageName.CONFIG).getAEStackInSlot(0);
            check(ItemStack.areItemStacksEqual(speed, bus.getInventoryByName("upgrades").getStackInSlot(0))
                && filter != null && filter.getItemStackForNEI().getItem() == Items.gold_ingot, side + " 总线配置丢失");
        }
    }

    void encode() {
        var terminal = (PartPatternTerminal) host(1).getPart(SOUTH);
        terminal.setCraftingRecipe(false);
        terminal.getAEInventoryByName(StorageName.CRAFTING_INPUT).putAEStackInSlot(0, iron(1));
        terminal.getAEInventoryByName(StorageName.CRAFTING_OUTPUT).putAEStackInSlot(0,
            AEItemStack.create(new ItemStack(Items.gold_ingot)));
        var patterns = terminal.getInventoryByName("pattern");
        patterns.setInventorySlotContents(0, AEApi.instance().definitions().materials().blankPattern().maybeStack(1).get());
        check(terminal.encode("FieldTest", world) && patterns.getStackInSlot(1) != null
            && patterns.getStackInSlot(1).hasTagCompound(), "no encoded pattern");
    }

    void transfer() {
        security(true);
        encode();
        var terminal = (PartCraftingTerminal) host(2).getPart(SOUTH);
        var storage = terminal.getItemInventory();
        check(storage.injectItems(iron(64), Actionable.MODULATE, new PlayerSource(player, terminal)) == null, "存入失败");
        terminal.getInventoryByName("crafting").setInventorySlotContents(0, new ItemStack(Items.apple, 3));
    }

    void verifyBench(boolean rejoined) {
        checkBuses();
        if (rejoined) security(false);
        var terminal = (PartCraftingTerminal) host(2).getPart(SOUTH);
        var pattern = (PartPatternTerminal) host(1).getPart(SOUTH);
        var emitter = (PartLevelEmitter) host(2).getPart(NORTH);
        var chest = (TileEntityChest) world.getTileEntity(x + 3, y, z);
        check(chest.getStackInSlot(0).stackSize == 64 && terminal.getInventoryByName("crafting").getStackInSlot(0).stackSize == 3,
            "库存丢失");
        var encoded = pattern.getInventoryByName("pattern").getStackInSlot(1);
        var recipe = ((ICraftingPatternItem) encoded.getItem()).getPatternForItem(encoded, world);
        check(recipe != null && recipe.getInputs()[0].getItem() == Items.iron_ingot
            && recipe.getOutputs()[0].getItem() == Items.gold_ingot, "编码样板内容错误");
        check(emitter.getReportingValue() == 64 && world.getBlock(x + 2, y, z - 1) == Blocks.lit_redstone_lamp,
            "阈值或灯状态错误");
    }

    void setupAcceptor() {
        var blocks = AEApi.instance().definitions().blocks();
        place(0, UniversalCables.stack(CableTier.IV, CableSize.X1, 1));
        place(1, blocks.energyAcceptor().maybeStack(1).get());
        place(2, blocks.energyCellDense().maybeStack(1).get());
        cable(0).connect(EAST);
    }

    String verifyAcceptor() {
        // 能源接收器自带 8000 AE 缓存且先于能源元件收电，两处要合计
        var acceptor = (IAEPowerStorage) world.getTileEntity(x + 1, y, z);
        var cell = (IAEPowerStorage) world.getTileEntity(x + 2, y, z);
        double acceptorBefore = acceptor.getAECurrentPower(), cellBefore = cell.getAECurrentPower();
        long amps = ((IGregTechTileEntity) world.getTileEntity(x, y, z)).injectEnergyUnits(UNKNOWN, 8192, 1);
        double toAcceptor = acceptor.getAECurrentPower() - acceptorBefore;
        double toCell = cell.getAECurrentPower() - cellBefore;
        boolean sameGrid = ((IGridHost) acceptor).getGridNode(UNKNOWN).getGrid()
            == ((IGridHost) cell).getGridNode(UNKNOWN).getGrid();
        String detail = "实收=" + amps + "A 接收器 +" + toAcceptor + " 元件 +" + toCell + " AE 同网=" + sameGrid;
        // 1 EU = 2 AE；旧的 32V 1A 兜底只能收到 64 AE
        check(amps == 1 && toAcceptor + toCell > 16_000, "AE 供电 " + detail);
        return "IV 1A 单次注入，" + detail;
    }

    // 万用线缆(0) -> AE 线缆(1) 上的 GT P2P 输入端 ~ AE 线缆(2) 上的输出端 -> IV 打粉机
    void setupRemotePort() {
        var defs = AEApi.instance().definitions();
        place(0, UniversalCables.stack(CableTier.IV, CableSize.X4, 1));
        var wire = defs.parts().cableGlass().stack(AEColor.Transparent, 1);
        place(1, wire);
        place(2, wire);
        FieldTestRunner.placeGTOrAEBlock(world, player,
            defs.blocks().creativeEnergyController().maybeStack(1).get(), x + 2, y, z - 1, null);
        mount(1, WEST, defs.parts().p2PTunnelME());
        mount(2, SOUTH, defs.parts().p2PTunnelME());
        FieldTestRunner.placeGTOrAEBlock(world, player, ItemList.Machine_IV_Macerator.get(1L), x + 2, y, z + 1, EAST);
        var sink = (IGregTechTileEntity) world.getTileEntity(x + 2, y, z + 1);
        ((MTEBasicMachine) sink.getMetaTileEntity()).setMainFacing(EAST);
    }

    void tuneRemotePort() {
        var type = AEApi.instance().definitions().parts().p2PTunnelGregtech().maybeStack(1).get();
        var in = ((PartP2PTunnel<?>) host(1).getPart(WEST)).convertToInput(player, type.copy());
        var out = ((PartP2PTunnel<?>) host(2).getPart(SOUTH)).convertToOutput(player, type.copy(), in.getFrequency());
        check(out != null && out.isOutput(), "调谐远端 P2P");
        cable(0).connect(EAST);
    }

    String verifyRemotePort() {
        var sink = (IGregTechTileEntity) world.getTileEntity(x + 2, y, z + 1);
        long before = sink.getStoredEU();
        long amps = ((IGregTechTileEntity) world.getTileEntity(x, y, z)).injectEnergyUnits(UNKNOWN, 8192, 1);
        long gained = sink.getStoredEU() - before;
        // P2P 有少量损耗；旧的 32V 1A 兜底最多送到 32 EU
        check(amps == 1 && gained > 4_000, "相邻 P2P 实收=" + amps + "A +" + gained + " EU 已接线="
            + cable(0).isConnectedAtSide(EAST));
        return "IV 1A 经相邻 GT P2P 到达机器 +" + gained + " EU";
    }

    private static final ItemList[] ME_HATCHES = { ItemList.Hatch_Output_Bus_ME, ItemList.Hatch_Output_ME,
        ItemList.Hatch_Input_Bus_ME, ItemList.Hatch_Input_ME, ItemList.Hatch_CraftingInput_Bus_ME };

    // 每段万用线缆南侧放一个 ME 仓室；末尾多放一个侧向的输出总线，它朝线缆的面不开放 ME
    void setupHatches() {
        place(-1, AEApi.instance().definitions().blocks().creativeEnergyController().maybeStack(1).get());
        for (int i = 0; i <= ME_HATCHES.length; i++) {
            place(i, UniversalCables.stack(CableTier.IV, CableSize.X4, 1));
            cable(i).connect(WEST);
            FieldTestRunner.placeGTOrAEBlock(world, player, ME_HATCHES[i % ME_HATCHES.length].get(1L), x + i, y, z + 1,
                i < ME_HATCHES.length ? NORTH : EAST);
        }
    }

    void connectHatches() {
        for (int i = 0; i <= ME_HATCHES.length; i++) cable(i).connect(SOUTH);
    }

    String verifyHatches() {
        List<String> failed = new ArrayList<>();
        for (int i = 0; i < ME_HATCHES.length; i++) {
            var node = ((IGridHost) world.getTileEntity(x + i, y, z + 1)).getGridNode(NORTH);
            if (!cable(i).isConnectedAtSide(SOUTH) || node == null
                || node.getGrid() != cable(i).getGridNode(UNKNOWN).getGrid() || !node.isActive()) {
                failed.add(ME_HATCHES[i] + "(接线=" + cable(i).isConnectedAtSide(SOUTH) + " 在线="
                    + (node != null && node.isActive()) + ")");
            }
        }
        check(failed.isEmpty(), "ME 仓室未接入 " + failed);
        check(!cable(ME_HATCHES.length).isConnectedAtSide(SOUTH), "不开放 ME 的面被接上");
        return ME_HATCHES.length + " 种 ME 仓室在线，非 ME 面不接线";
    }

    // 万用线缆(0) -> ME 线缆(1) -> ME 控制器(2)
    void setupBranch(boolean dense) {
        var defs = AEApi.instance().definitions();
        place(0, UniversalCables.stack(CableTier.IV, CableSize.X4, 1));
        var wire = dense ? defs.parts().cableDense() : defs.parts().cableGlass();
        place(1, wire.stack(AEColor.Transparent, 1));
        place(2, defs.blocks().controller().maybeStack(1).get());
        FieldTestRunner.placeGTOrAEBlock(world, player, ItemList.Machine_IV_Macerator.get(1L), x, y, z + 1, SOUTH);
        // 主面背对线缆，否则朝线缆的一面不收电
        ((MTEBasicMachine) ((IGregTechTileEntity) world.getTileEntity(x, y, z + 1)).getMetaTileEntity())
            .setMainFacing(SOUTH);
    }

    // 复用 T30 的分支：控制器隔着 ME 线缆，电只能经 ME 网络过去
    /** 在致密 ME 分支上临时扩容真实控制器，隔开 GT 直连接收器的 int 接口。 */
    String verifyBulkCharge() {
        var controller = (AERootPoweredTile) world.getTileEntity(x + 2, y, z);
        double capacity = controller.getInternalMaxPower();
        double before = controller.getAECurrentPower();
        long offered = 1L << 32;
        try {
            controller.setInternalMaxPower(4.0 * offered);
            // 首次得电后 AE2 会撤去空网 1000 AE 缓冲，直接核对储能增量与源端整包扣电。
            var wire = cable(0);
            long amps = wire.injectEnergyUnits(UNKNOWN, 8192, offered / 8192);
            double gained = controller.getAECurrentPower() - before;
            long residual = wire.getEnergyNetwork().getResidualEU();
            String detail = "IV 源扣 " + amps + "A (" + amps * 8192 + " EU)，控制器 +" + (long) gained
                + " AE，结余 " + residual + " EU";
            check(amps * 8192 == offered && gained == 2.0 * offered && residual == 0, detail);
            return detail;
        } finally {
            controller.setInternalCurrentPower(before);
            controller.setInternalMaxPower(capacity);
        }
    }

    String verifyBranchPower() {
        var controller = (IAEPowerStorage) world.getTileEntity(x + 2, y, z);
        var wire = (IGregTechTileEntity) world.getTileEntity(x, y, z);
        double before = controller.getAECurrentPower();
        long amps = wire.injectEnergyUnits(UNKNOWN, 8192, 1);
        double gained = controller.getAECurrentPower() - before;
        check(amps == 1 && gained > 4_000, "ME 分支供电 实收=" + amps + "A 控制器 +" + gained + " AE");

        controller.extractAEPower(1e9, Actionable.MODULATE, PowerMultiplier.ONE);
        var sink = (IGregTechTileEntity) world.getTileEntity(x, y, z + 1);
        cable(0).connect(SOUTH);
        before = controller.getAECurrentPower();
        long euBefore = sink.getStoredEU();
        wire.injectEnergyUnits(UNKNOWN, 8192, 1);
        long toMachine = sink.getStoredEU() - euBefore;
        double leaked = controller.getAECurrentPower() - before;
        check(toMachine == 8192 && leaked == 0, "机器优先 机器 +" + toMachine + " EU 控制器 +" + leaked + " AE");

        place(6, UniversalCables.stack(CableTier.IV, CableSize.X4, 1));
        long idle = ((IGregTechTileEntity) world.getTileEntity(x + 6, y, z)).injectEnergyUnits(UNKNOWN, 8192, 1);
        check(idle == 0, "没有 ME 设备的线缆实收=" + idle + "A");
        return "分支控制器 +" + gained + " AE，机器优先，纯供电线缆不吃电";
    }

    void connectBranch() {
        cable(0).connect(EAST);
    }

    String verifyBranch() {
        var controller = ((IGridHost) world.getTileEntity(x + 2, y, z)).getGridNode(UNKNOWN);
        var own = cable(0).getGridNode(UNKNOWN);
        String detail = "接线=" + cable(0).isConnectedAtSide(EAST) + " 同网=" + (own.getGrid() == controller.getGrid());
        check(cable(0).isConnectedAtSide(EAST) && own.getGrid() == controller.getGrid(), "ME 线缆分支 " + detail);
        return detail;
    }

    void setupPorts() {
        var defs = AEApi.instance().definitions();
        place(-1, defs.blocks().creativeEnergyController().maybeStack(1).get());
        for (int i = 0; i < 6; i++) {
            place(i, UniversalCables.stack(CableTier.IV, CableSize.X4, 1));
            cable(i).connect(WEST);
            mount(i, SOUTH, defs.parts().p2PTunnelME());
        }
        world.setBlock(x + 1, y, z + 1, Blocks.chest);
        FieldTestRunner.placeGTOrAEBlock(world, player, ItemList.Super_Tank_LV.get(1L), x + 3, y, z + 1, SOUTH);
        FieldTestRunner.placeGTOrAEBlock(world, player, ItemList.Machine_LV_Macerator.get(1L), x + 5, y, z + 1, EAST);
        var sink = (IGregTechTileEntity) world.getTileEntity(x + 5, y, z + 1);
        ((MTEBasicMachine) sink.getMetaTileEntity()).setMainFacing(EAST);
    }

    enum Port {
        ITEMS(0, 0), LIQUIDS(2, 4), GT(4, 8);

        final int position, tuneTick;

        Port(int position, int tuneTick) {
            this.position = position;
            this.tuneTick = tuneTick;
        }
    }

    void tune(Port port) {
        int i = port.position;
        var parts = AEApi.instance().definitions().parts();
        var target = switch (port) {
            case ITEMS -> parts.p2PTunnelItems();
            case LIQUIDS -> parts.p2PTunnelLiquids();
            case GT -> parts.p2PTunnelGregtech();
        };
        var type = target.maybeStack(1).get();
        var in = ((PartP2PTunnel<?>) host(i).getPart(SOUTH)).convertToInput(player, type.copy());
        var out = ((PartP2PTunnel<?>) host(i + 1).getPart(SOUTH)).convertToOutput(player, type.copy(), in.getFrequency());
        check(out != null && out.isOutput() && out.getFrequency() == in.getFrequency(), "调谐 " + i);
    }

    void verifyPorts(boolean rejoined) {
        for (Port port : Port.values()) {
            int i = port.position;
            var out = (PartP2PTunnel<?>) host(i + 1).getPart(SOUTH);
            check(out.isOutput() && out.getInput() == host(i).getPart(SOUTH) && out.getGridNode().isActive(), "P2P 配对 " + i);
        }
        ISidedInventory items = (ISidedInventory) host(0);
        var slots = items.getAccessibleSlotsFromSide(SOUTH.ordinal());
        check(slots.length == 27 && items.getAccessibleSlotsFromSide(NORTH.ordinal()).length == 0, "P2P 槽位 " + slots.length);
        var diamonds = new ItemStack(Items.diamond, 7);
        check(items.isItemValidForSlot(slots[0], diamonds) && !items.isItemValidForSlot(999, diamonds), "槽位过滤错误");
        if (!rejoined) items.setInventorySlotContents(slots[0], diamonds);
        var chest = (TileEntityChest) world.getTileEntity(x + 1, y, z + 1);
        check(chest.getStackInSlot(0).stackSize == 7, "物品未到达");
        IFluidHandler liquids = (IFluidHandler) host(2);
        check(liquids.fill(SOUTH, new FluidStack(FluidRegistry.WATER, 1000), true) == 1000, "流体未到达");
        var tank = (IFluidHandler) world.getTileEntity(x + 3, y, z + 1);
        var stored = tank.getTankInfo(NORTH)[0].fluid;
        check(stored != null && stored.getFluid() == FluidRegistry.WATER && stored.amount == (rejoined ? 2000 : 1000),
            "目标储罐水量错误");
        var source = (IGregTechTileEntity) host(4);
        if (!rejoined) {
            var wire = GTOreDictUnificator.get(OrePrefixes.wireGt01, Materials.SuperconductorIV, 1L);
            FieldTestRunner.placeGTOrAEBlock(world, player, wire, x + 4, y, z + 1, null);
        }
        var pipe = (BaseMetaPipeEntity) world.getTileEntity(x + 4, y, z + 1);
        var wire = (MTECable) pipe.getMetaTileEntity();
        if (!rejoined) {
            wire.connect(NORTH);
            wire.connect(SOUTH); // 实际供电入口；只有一个连接的 GT 线是末端空节点。
        }
        check(wire.isConnectedAtSide(NORTH) && wire.isConnectedAtSide(SOUTH) && !wire.isConnectedAtSide(EAST)
            && !cable(4).isConnectedAtSide(SOUTH), "GT 端口未单向接线");
        new GenerateNodeMapPower(pipe);
        var sink = (IGregTechTileEntity) world.getTileEntity(x + 5, y, z + 1);
        long before = sink.getStoredEU();
        long amps = pipe.injectEnergyUnits(SOUTH, 32, 1);
        check(source.inputEnergyFrom(SOUTH) && amps == 1 && sink.getStoredEU() > before,
            "GT P2P 输入=" + source.inputEnergyFrom(SOUTH) + " 输出=" + ((IGregTechTileEntity) host(5)).outputsEnergyTo(SOUTH)
                + " 机器允许=" + sink.inputEnergyFrom(NORTH) + " 实传=" + amps + "A EU=" + before + " -> " + sink.getStoredEU());
    }

    void checkLayers() {
        var types = types();
        var iface = (ISidedInventory) host(types.indexOf(PartType.Interface));
        check(iface.getAccessibleSlotsFromSide(SOUTH.ordinal()).length > 0, "接口没有槽位");
        var rf = (cofh.api.energy.IEnergyReceiver) host(types.indexOf(PartType.P2PTunnelRF));
        check(rf.canConnectEnergy(SOUTH) && !rf.canConnectEnergy(NORTH), "RF 方向错误");
        var oc = (li.cil.oc.api.network.SidedEnvironment) host(types.indexOf(PartType.P2PTunnelOpenComputers));
        check(oc.sidedNode(SOUTH) != null && oc.sidedNode(NORTH) == null, "OC 节点错误");
        var bc = (buildcraft.api.transport.IPipeConnection) host(types.indexOf(PartType.P2PTunnelItems));
        check(bc.overridePipeConnection(buildcraft.api.transport.IPipeTile.PipeType.ITEM, SOUTH)
            == buildcraft.api.transport.IPipeConnection.ConnectOverride.CONNECT, "BC 连接错误");
        for (var type : types) {
            var pos = types.indexOf(type);
            var part = host(pos).getPart(SOUTH);
            check(cable(pos).getGridNode(SOUTH) == part.getExternalFacingNode(), "跨网短接 " + type);
        }
    }

    void triggerPlanes() {
        var types = types();
        var formation = (PartFormationPlane) host(types.indexOf(PartType.FormationPlane)).getPart(SOUTH);
        var stone = AEItemStack.create(new ItemStack(Blocks.stone));
        check(formation.injectItems(stone, Actionable.MODULATE, new PlayerSource(player, formation)) == null
            && world.getBlock(x + types.indexOf(PartType.FormationPlane), y, z + 1) == Blocks.stone, "形成面板未放置");
        world.setBlock(x + types.indexOf(PartType.AnnihilationPlane), y, z + 1, Blocks.dirt);
        world.setBlock(x + types.indexOf(PartType.IdentityAnnihilationPlane), y, z + 1, Blocks.glass);
        int monitor = types.indexOf(PartType.StorageMonitor);
        player.inventory.mainInventory[player.inventory.currentItem] = new ItemStack(Blocks.glass);
        try {
            check(host(monitor).getPart(SOUTH).onActivate(player, Vec3.createVectorHelper(.5, .5, 1)), "监控器配置");
        } finally {
            player.inventory.mainInventory[player.inventory.currentItem] = null;
        }
    }

    void verifyPlanes() {
        var types = types();
        check(world.isAirBlock(x + types.indexOf(PartType.AnnihilationPlane), y, z + 1), "破坏面板");
        check(world.isAirBlock(x + types.indexOf(PartType.IdentityAnnihilationPlane), y, z + 1), "精准破坏面板");
        var monitor = (PartStorageMonitor) host(types.indexOf(PartType.StorageMonitor)).getPart(SOUTH);
        check(monitor.getDisplayed() != null && monitor.getDisplayed().getStackSize() == 1, "玻璃未入网或显示数量不符");
    }

    void switches() {
        var types = types();
        for (var type : new PartType[] { PartType.ToggleBus, PartType.InvertedToggleBus }) {
            int i = types.indexOf(type);
            var part = host(i).getPart(SOUTH);
            var outer = part.getExternalFacingNode();
            boolean inverted = type == PartType.InvertedToggleBus;
            check((outer.getGrid() == part.getGridNode().getGrid()) == inverted, "开关初始状态 " + type);
            world.setBlock(x + i, y + 1, z, Blocks.redstone_block);
            check((outer.getGrid() == part.getGridNode().getGrid()) != inverted, "开关通电状态 " + type);
            world.setBlockToAir(x + i, y + 1, z);
            check((outer.getGrid() == part.getGridNode().getGrid()) == inverted, "开关复原 " + type);
        }
    }

    void aim() {
        int px = x + types().indexOf(PartType.CraftingTerminal);
        var viewer = (EntityPlayerMP) world.playerEntities.get(0);
        viewer.inventory.setInventorySlotContents(viewer.inventory.currentItem, null);
        viewer.inventoryContainer.detectAndSendChanges();
        world.setBlock(px, y - 2, z + 3, Blocks.glass);
        viewer.playerNetServerHandler.setPlayerLocation(px + .5, y - 1, z + 3.25, 180, 3);
        FieldTestRunner.partCamera = new ChunkPosition(px, y, z);
    }
}
