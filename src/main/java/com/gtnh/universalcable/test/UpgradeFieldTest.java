package com.gtnh.universalcable.test;

import static net.minecraftforge.common.util.ForgeDirection.*;

import java.util.UUID;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.CommonProxy;
import com.gtnh.universalcable.ae2.CableParts;
import com.gtnh.universalcable.cable.MTEUniversalCable;
import com.gtnh.universalcable.cable.UniversalCables;
import com.gtnh.universalcable.network.CableTier;
import com.gtnh.universalcable.tile.TileEntityWirelessTransceiver;
import com.gtnh.universalcable.upgrade.UniversalUpgradeService;
import com.gtnh.universalcable.upgrade.UpgradeTransactionEngine;
import com.gtnh.universalcable.wireless.WirelessChannelInfo;
import com.gtnh.universalcable.wireless.WirelessNetworkStorage;

import appeng.api.AEApi;
import appeng.api.config.Actionable;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.IMEMonitor;
import appeng.api.storage.data.IAEItemStack;
import appeng.tile.storage.TileDrive;
import gregtech.api.GregTechAPI;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;

/**
 * 万用升级工具真实 GTNH 世界实机集成测试：
 * <ul>
 * <li>有线线缆（带 ME 网络、侧面 AE 部件、染色）：验证材料不足不升级、背包+ME 联合扣除、原地零中断热升级（IGridNode 与 CableParts 原对象保留）与旧物品返还；</li>
 * <li>无线收发器（在线 + 模拟未加载节点）：验证同频道一键热升级、AE2 节点零销毁、未加载节点 pendingUpgrade 持久化记录。</li>
 * </ul>
 */
final class UpgradeFieldTest {

    private final WorldServer world;
    private final int x, y, z;

    UpgradeFieldTest(WorldServer world, int x, int y, int z) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    private static void check(boolean cond, String msg) {
        if (!cond) throw new IllegalStateException(msg);
    }

    private void place(int dx, int dy, int dz, ItemStack stack) {
        FieldTestRunner.placeGTOrAEBlock(world, FakePlayerFactory.getMinecraft(world), stack, x + dx, y + dy, z + dz, null);
    }

    private MTEUniversalCable cableAt(int dx) {
        IGregTechTileEntity gt = (IGregTechTileEntity) world.getTileEntity(x + dx, y, z);
        return gt != null && gt.getMetaTileEntity() instanceof MTEUniversalCable c ? c : null;
    }

    void setup() {
        var defs = AEApi.instance().definitions();
        // (0,0,0) 创意控制器，(0,0,-1) ME 驱动器插 64k 元件，(1..4,0,0) 一串 4 根 IV 万用线缆
        place(0, 0, 0, defs.blocks().creativeEnergyController().maybeStack(1).get());
        place(0, 0, -1, defs.blocks().drive().maybeStack(1).get());
        TileDrive drive = (TileDrive) world.getTileEntity(x, y, z - 1);
        check(drive != null, "ME 驱动器放置失败");
        drive.setInventorySlotContents(0, defs.items().cell64k().maybeStack(1).get());

        for (int dx = 1; dx <= 4; dx++) {
            place(dx, 0, 0, UniversalCables.stack(CableTier.IV, 1));
        }

        // 无线频道测试区：两台 IV 无线收发器，其中一台紧贴创意控制器上方接入同一 ME 网络
        world.setBlock(x, y + 1, z, CommonProxy.BLOCK_WIRELESS_TRANSCEIVER, CableTier.IV.ordinal(), 3);
        world.setBlock(x + 6, y + 1, z, CommonProxy.BLOCK_WIRELESS_TRANSCEIVER, CableTier.IV.ordinal(), 3);
    }

    void connect() {
        // 连接 4 根线缆与控制器，染色并在第 2 根线缆顶面挂载 AE2 线缆锚部件
        for (int dx = 1; dx <= 4; dx++) {
            MTEUniversalCable c = cableAt(dx);
            check(c != null, "线缆 " + dx + " 缺失");
            c.getBaseMetaTileEntity().setColorization((byte) 3);
            c.connect(WEST);
            if (dx < 4) c.connect(EAST);
        }
        MTEUniversalCable second = cableAt(2);
        ItemStack anchor = AEApi.instance().definitions().parts().cableAnchor().maybeStack(1).get();
        check(second.ensureParts().mount(anchor, UP, FakePlayerFactory.getMinecraft(world)) == UP, "挂载线缆锚失败");

        TileEntityWirelessTransceiver wt1 = (TileEntityWirelessTransceiver) world.getTileEntity(x, y + 1, z);
        TileEntityWirelessTransceiver wt2 = (TileEntityWirelessTransceiver) world.getTileEntity(x + 6, y + 1, z);
        check(wt1 != null && wt2 != null, "无线收发器缺失");
        EntityPlayer owner = FakePlayerFactory.getMinecraft(world);
        wt1.setOwner(owner);
        wt2.setOwner(owner);
        wt1.bindOrCreateByName("UC-Upgrade-FieldTest", owner);
        UUID chId = wt1.getChannelId();
        wt2.bindToChannel(chId, wt1.getChannelName());
        // 登记一个远端未加载区块中的同频道节点，验证预扣与惰性升级记录
        WirelessNetworkStorage.get().recordNode(chId, world.provider.dimensionId, x + 50000, y, z + 50000, CableTier.IV);
    }

    String verify() {
        EntityPlayer player = FakePlayerFactory.getMinecraft(world);
        clearInv(player);
        player.capabilities.isCreativeMode = false;

        ItemStack tool = new ItemStack(CommonProxy.ITEM_UNIVERSAL_UPGRADER, 1);
        MTEUniversalCable firstBefore = cableAt(1);
        MTEUniversalCable secondBefore = cableAt(2);
        check(firstBefore != null && secondBefore != null, "升级前线缆无效");

        IGridNode node1Before = firstBefore.getGridNode(UNKNOWN);
        IGridNode node2Before = secondBefore.getGridNode(UNKNOWN);
        CableParts partsBefore = secondBefore.parts();
        check(node1Before != null && node1Before.getGrid() != null && node1Before.isActive(), "升级前线缆 ME 未在线");
        check(partsBefore != null && partsBefore.getPart(UP) != null, "升级前侧面部件缺失");

        IStorageGrid sg = node1Before.getGrid().getCache(IStorageGrid.class);
        IMEMonitor<IAEItemStack> monitor = sg.getItemInventory();
        MachineSource src = new MachineSource((appeng.api.networking.security.IActionHost) world.getTileEntity(x, y, z));

        // 1. 材料不足校验：背包 1 + ME 1 = 2 < 4，应拒绝升级且不扣物品
        player.inventory.addItemStackToInventory(UniversalCables.stack(CableTier.LuV, 1));
        insertMe(monitor, UniversalCables.stack(CableTier.LuV, 1), src);
        var failRes = UniversalUpgradeService.performUpgrade(world, x + 1, y, z, player, tool, CableTier.LuV);
        check(!failRes.success() && failRes.tx().status() == UpgradeTransactionEngine.Status.INSUFFICIENT_MATERIALS,
            "材料不足时必须拒绝升级");
        check(failRes.tx().missing() == 2, "缺口应为 2，实际 " + failRes.tx().missing());
        check(cableAt(1).getTier() == CableTier.IV, "材料不足后线缆等级不得变化");
        check(countInv(player, UniversalCables.stack(CableTier.LuV, 1)) == 1, "材料不足后背包不得扣减");

        // 2. 向 ME 补齐 2 根 LuV 线缆（背包 1 + ME 3 = 4）-> 执行零中断热升级
        insertMe(monitor, UniversalCables.stack(CableTier.LuV, 2), src);
        var okRes = UniversalUpgradeService.performUpgrade(world, x + 1, y, z, player, tool, CableTier.LuV);
        check(okRes.success(), "材料充足时升级应成功: " + okRes.localizedMessage());
        check(okRes.tx().takenFromInventory() == 1 && okRes.tx().takenFromMe() == 3, "应优先扣背包 1 再扣 ME 3");

        for (int dx = 1; dx <= 4; dx++) {
            MTEUniversalCable after = cableAt(dx);
            check(after != null && after.getTier() == CableTier.LuV, "第 " + dx + " 根线缆未升至 LuV");
            check(after.getBaseMetaTileEntity().getColorization() == 3, "染色应完整保留");
        }
        check(cableAt(1).getGridNode(UNKNOWN) == node1Before, "热升级必须复用原 IGridNode（零中断）");
        check(cableAt(2).getGridNode(UNKNOWN) == node2Before, "热升级必须复用全部节点 IGridNode");
        check(node1Before.isActive() && node2Before.isActive(), "热升级后 ME 网络应保持全程在线");
        check(cableAt(2).parts() == partsBefore && cableAt(2).parts().getPart(UP) != null, "侧面 AE 部件必须完整保留");
        check(countInv(player, UniversalCables.stack(CableTier.IV, 1)) == 4, "应返还 4 根 IV 线缆到背包");
        // 立刻承受 LuV 电压输入不烧线
        cableAt(1).injectEnergyUnits(UNKNOWN, CableTier.LuV.maxVoltage, 1L);
        check(cableAt(1) != null && cableAt(1).isNodeValid(), "升级至 LuV 后注入 LuV 电压不应烧线");

        // 3. 无线同频道升级（2 在线 + 1 未加载 = 3 个）：背包 1 + ME 2
        TileEntityWirelessTransceiver wt1 = (TileEntityWirelessTransceiver) world.getTileEntity(x, y + 1, z);
        TileEntityWirelessTransceiver wt2 = (TileEntityWirelessTransceiver) world.getTileEntity(x + 6, y + 1, z);
        IGridNode wtNode1Before = wt1.getInternalGridNode();
        IGridNode wtNode2Before = wt2.getInternalGridNode();

        player.inventory.addItemStackToInventory(new ItemStack(CommonProxy.BLOCK_WIRELESS_TRANSCEIVER, 1, CableTier.LuV.ordinal()));
        insertMe(monitor, new ItemStack(CommonProxy.BLOCK_WIRELESS_TRANSCEIVER, 2, CableTier.LuV.ordinal()), src);

        var wRes = UniversalUpgradeService.performUpgrade(world, x, y + 1, z, player, tool, CableTier.LuV);
        check(wRes.success(), "无线频道升级应成功: " + wRes.localizedMessage());
        check(wRes.tx().takenFromInventory() == 1 && wRes.tx().takenFromMe() == 2, "无线升级应扣背包 1 + ME 2");
        check(wt1.getTier() == CableTier.LuV && wt2.getTier() == CableTier.LuV, "在线无线收发器必须全部升至 LuV");
        check(wt1.getInternalGridNode() == wtNode1Before && wt2.getInternalGridNode() == wtNode2Before,
            "无线热升级不得重建 IGridNode");
        check(countInv(player, new ItemStack(CommonProxy.BLOCK_WIRELESS_TRANSCEIVER, 1, CableTier.IV.ordinal())) == 3,
            "应返还 3 个 IV 无线收发器");

        WirelessChannelInfo chInfo = WirelessNetworkStorage.get().getChannel(wt1.getChannelId());
        WirelessChannelInfo.NodePos unloadedPos = new WirelessChannelInfo.NodePos(
            world.provider.dimensionId,
            x + 50000,
            y,
            z + 50000);
        check(chInfo != null && chInfo.pendingUpgrades.get(unloadedPos) == CableTier.LuV,
            "未加载无线节点必须登记 pendingUpgrade = LuV");

        clearInv(player);
        return "有线 4 节点(含部件/染色/ME 零中断)与无线 2 在线+1 未加载一键升级、背包+ME 扣除与返还全部通过";
    }

    private static void insertMe(IMEMonitor<IAEItemStack> monitor, ItemStack stack, MachineSource src) {
        IAEItemStack ae = AEApi.instance().storage().createItemStack(stack);
        monitor.injectItems(ae, Actionable.MODULATE, src);
    }

    private static void clearInv(EntityPlayer p) {
        for (int i = 0; i < p.inventory.mainInventory.length; i++) {
            p.inventory.mainInventory[i] = null;
        }
    }

    private static int countInv(EntityPlayer p, ItemStack template) {
        int total = 0;
        Item item = template.getItem();
        int dmg = template.getItemDamage();
        for (ItemStack s : p.inventory.mainInventory) {
            if (s != null && s.getItem() == item && s.getItemDamage() == dmg) {
                total += s.stackSize;
            }
        }
        return total;
    }
}
