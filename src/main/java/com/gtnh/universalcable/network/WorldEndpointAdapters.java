package com.gtnh.universalcable.network;

import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import com.gtnh.universalcable.UniversalConfig;
import com.gtnh.universalcable.cable.MTEUniversalCable;
import com.gtnh.universalcable.tile.TileEntityWirelessTransceiver;

import cofh.api.energy.IEnergyReceiver;
import gregtech.api.GregTechAPI;
import gregtech.api.graphs.GenerateNodeMap;
import gregtech.api.graphs.GenerateNodeMapPower;
import gregtech.api.graphs.Node;
import gregtech.api.interfaces.tileentity.IBasicEnergyContainer;
import gregtech.api.interfaces.tileentity.IEnergyConnected;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseMetaPipeEntity;
import gregtech.api.metatileentity.implementations.MTECable;
import ic2.api.energy.EnergyNet;
import ic2.api.energy.tile.IEnergySink;

/**
 * 将真实世界中的相邻 TileEntity 封装为 {@link IEnergyEndpoint}。
 * 支持 GT 机器/多方块能源仓、GT 原生线缆、IC2 机器（含 AE2 Energy Acceptor）、RF 机器。
 */
public final class WorldEndpointAdapters {

    private WorldEndpointAdapters() {}

    /**
     * 为指定邻居方块创建能量消费端点；若该方块不接收电能或属于万用线缆自身，则返回 null。
     *
     * @param sourceTe  万用线缆/无线节点自身 TE
     * @param neighbor  相邻目标 TE
     * @param intoSide  电能注入到目标方块的那个面（即连接方向的反面）
     */
    public static IEnergyEndpoint create(TileEntity sourceTe, TileEntity neighbor, ForgeDirection intoSide) {
        if (neighbor == null || neighbor.isInvalid()) {
            return null;
        }

        // 0. GT 管道：万用线缆之间同属一张网；无线收发器把万用线缆当端点；普通 GT 线缆降到其额定电压送入
        if (neighbor instanceof IGregTechTileEntity gtTe && gtTe.getMetaTileEntity() instanceof MTECable cable) {
            if (!cable.isConnectedAtSide(intoSide)) return null;
            if (cable instanceof MTEUniversalCable universal) {
                return isUniversalCable(sourceTe) ? null : new UniversalCableEndpoint(neighbor, universal, intoSide);
            }
            return neighbor instanceof BaseMetaPipeEntity pipe ? new GTCableEndpoint(pipe, cable, intoSide) : null;
        }

        // 0.5 万用线缆 -> 无线收发器（收发器之间走无线网，不互为端点）
        if (neighbor instanceof TileEntityWirelessTransceiver transceiver) {
            return isUniversalCable(sourceTe) ? new TransceiverEndpoint(transceiver, intoSide) : null;
        }
        if (neighbor instanceof ICableNode) {
            return null;
        }

        // 1. GT IBasicEnergyContainer（使用 waitForActive=false，确保刚放下的 GT 机器也能立刻入网，彻底避免后放机器不通电）
        if (neighbor instanceof IBasicEnergyContainer container) {
            if (container.inputEnergyFrom(intoSide, false)) {
                return new GTBasicContainerEndpoint(neighbor, container, intoSide);
            }
            return null;
        }

        // 2. GT 原生线缆或其他纯 IEnergyConnected
        if (neighbor instanceof IEnergyConnected energyConnected) {
            if (energyConnected.inputEnergyFrom(intoSide, false)) {
                return new GTEnergyConnectedEndpoint(neighbor, energyConnected, intoSide);
            }
            return null;
        }

        // 3. IC2 IEnergySink（含 AE2 Energy Acceptor / Controller）
        if (neighbor instanceof IEnergySink sink) {
            if (sink.acceptsEnergyFrom(sourceTe, intoSide)) {
                return new IC2SinkEndpoint(neighbor, sink, intoSide);
            }
            return null;
        }

        // 4. CoFH RF IEnergyReceiver
        if (UniversalConfig.enableRFOutput && GregTechAPI.mOutputRF && neighbor instanceof IEnergyReceiver receiver) {
            if (receiver.canConnectEnergy(intoSide)) {
                return new RFReceiverEndpoint(neighbor, receiver, intoSide);
            }
        }

        return null;
    }

    private static boolean isUniversalCable(TileEntity te) {
        return te instanceof IGregTechTileEntity gt && gt.getMetaTileEntity() instanceof MTEUniversalCable;
    }

    /** 普通 GT 线缆：以其额定电压/电流为上限送入，由 GT 原生节点图继续分配。 */
    private static final class GTCableEndpoint implements IEnergyEndpoint {

        private final BaseMetaPipeEntity pipe;
        private final MTECable cable;
        private final ForgeDirection side;

        GTCableEndpoint(BaseMetaPipeEntity pipe, MTECable cable, ForgeDirection side) {
            this.pipe = pipe;
            this.cable = cable;
            this.side = side;
        }

        @Override
        public boolean isValid() {
            return !pipe.isInvalid() && pipe.getWorldObj() != null
                && pipe.getMetaTileEntity() == cable
                && cable.isConnectedAtSide(side);
        }

        @Override
        public Object getTargetIdentity() {
            return pipe;
        }

        @Override
        public boolean needsEnergy() {
            return true;
        }

        @Override
        public long getMaxInputVoltage() {
            return cable.mVoltage;
        }

        @Override
        public long getMaxInputAmperage() {
            return Math.max(1L, cable.mAmperage);
        }

        @Override
        public long getDemandedEU() {
            long v = getMaxInputVoltage();
            long a = getMaxInputAmperage();
            return v > Long.MAX_VALUE / a ? Long.MAX_VALUE : v * a;
        }

        @Override
        public long injectEnergy(long voltage, long amperage) {
            ensurePowerNodeMap();
            return pipe.injectEnergyUnits(side, voltage, amperage);
        }

        /**
         * GT 54 的线缆只有作为节点图节点时才能被注电；节点图通常由相邻 GT 机器生成，这里为“只挨着万用线缆”的 GT 线缆补建。
         * 拓扑变化后先给 GT 机器 20 tick 自行重建，仍过期才由我们重建，避免清掉机器刚生成的节点图。
         */
        private void ensurePowerNodeMap() {
            Node node = pipe.getNode();
            if (node == null) {
                new GenerateNodeMapPower(pipe);
                return;
            }
            MinecraftServer server = MinecraftServer.getServer();
            int stamp = CableNetworkManager.INSTANCE.getGtTopologyStamp();
            if (server != null && node.mCreationTime < stamp && server.getTickCounter() - stamp > 20) {
                GenerateNodeMap.clearNodeMap(node, -1);
                new GenerateNodeMapPower(pipe);
            }
        }
    }

    /** 无线收发器向相邻万用线缆送电：交给线缆所在的万用电网。 */
    private static final class UniversalCableEndpoint implements IEnergyEndpoint {

        private final TileEntity tile;
        private final MTEUniversalCable cable;
        private final ForgeDirection side;

        UniversalCableEndpoint(TileEntity tile, MTEUniversalCable cable, ForgeDirection side) {
            this.tile = tile;
            this.cable = cable;
            this.side = side;
        }

        @Override
        public boolean isValid() {
            return cable.isNodeValid() && cable.isConnectedAtSide(side);
        }

        @Override
        public Object getTargetIdentity() {
            return tile;
        }

        @Override
        public boolean needsEnergy() {
            return true;
        }

        @Override
        public long getMaxInputVoltage() {
            return cable.tier.maxVoltage;
        }

        @Override
        public long getMaxInputAmperage() {
            return cable.size.amperage;
        }

        @Override
        public long getDemandedEU() {
            return getMaxInputVoltage() * getMaxInputAmperage();
        }

        @Override
        public long injectEnergy(long voltage, long amperage) {
            return cable.injectEnergyUnits(side, voltage, amperage);
        }
    }

    /** 万用线缆向相邻无线收发器送电：交给收发器所在的无线电网。 */
    private static final class TransceiverEndpoint implements IEnergyEndpoint {

        private final TileEntityWirelessTransceiver transceiver;
        private final ForgeDirection side;

        TransceiverEndpoint(TileEntityWirelessTransceiver transceiver, ForgeDirection side) {
            this.transceiver = transceiver;
            this.side = side;
        }

        @Override
        public boolean isValid() {
            return transceiver.isNodeValid();
        }

        @Override
        public Object getTargetIdentity() {
            return transceiver;
        }

        @Override
        public boolean needsEnergy() {
            return transceiver.getChannelId() != null;
        }

        @Override
        public long getMaxInputVoltage() {
            return transceiver.getTier().maxVoltage;
        }

        @Override
        public long getMaxInputAmperage() {
            return transceiver.getSize().amperage;
        }

        @Override
        public long getDemandedEU() {
            return getMaxInputVoltage() * getMaxInputAmperage();
        }

        @Override
        public long injectEnergy(long voltage, long amperage) {
            return transceiver.injectEnergyUnits(side, voltage, amperage);
        }
    }

    private static final class GTBasicContainerEndpoint implements IEnergyEndpoint {

        private final TileEntity tile;
        private final IBasicEnergyContainer container;
        private final ForgeDirection side;

        GTBasicContainerEndpoint(TileEntity tile, IBasicEnergyContainer container, ForgeDirection side) {
            this.tile = tile;
            this.container = container;
            this.side = side;
        }

        @Override
        public boolean isValid() {
            return !tile.isInvalid() && tile.getWorldObj() != null && container.inputEnergyFrom(side, false);
        }

        @Override
        public Object getTargetIdentity() {
            return tile;
        }

        @Override
        public boolean needsEnergy() {
            return container.getStoredEU() < container.getEUCapacity();
        }

        @Override
        public long getMaxInputVoltage() {
            return container.getInputVoltage();
        }

        @Override
        public long getMaxInputAmperage() {
            return Math.max(1L, container.getInputAmperage());
        }

        @Override
        public long getDemandedEU() {
            long cap = container.getEUCapacity();
            long stored = container.getStoredEU();
            return Math.max(0L, cap - stored);
        }

        @Override
        public long injectEnergy(long voltage, long amperage) {
            return container.injectEnergyUnits(side, voltage, amperage);
        }
    }

    private static final class GTEnergyConnectedEndpoint implements IEnergyEndpoint {

        private final TileEntity tile;
        private final IEnergyConnected connected;
        private final ForgeDirection side;

        GTEnergyConnectedEndpoint(TileEntity tile, IEnergyConnected connected, ForgeDirection side) {
            this.tile = tile;
            this.connected = connected;
            this.side = side;
        }

        @Override
        public boolean isValid() {
            return !tile.isInvalid() && tile.getWorldObj() != null && connected.inputEnergyFrom(side, false);
        }

        @Override
        public Object getTargetIdentity() {
            return tile;
        }

        @Override
        public boolean needsEnergy() {
            return true;
        }

        @Override
        public long getMaxInputVoltage() {
            if (tile instanceof IGregTechTileEntity gtTe && gtTe.getMetaTileEntity() instanceof MTECable cable) {
                return cable.mVoltage;
            }
            return 32L;
        }

        @Override
        public long getMaxInputAmperage() {
            if (tile instanceof IGregTechTileEntity gtTe && gtTe.getMetaTileEntity() instanceof MTECable cable) {
                return Math.max(1L, cable.mAmperage);
            }
            return 1L;
        }

        @Override
        public long getDemandedEU() {
            long v = getMaxInputVoltage();
            long a = getMaxInputAmperage();
            if (v <= 0 || a <= 0) return 0L;
            return v > Long.MAX_VALUE / a ? Long.MAX_VALUE : v * a;
        }

        @Override
        public long injectEnergy(long voltage, long amperage) {
            return connected.injectEnergyUnits(side, voltage, amperage);
        }
    }

    private static final class IC2SinkEndpoint implements IEnergyEndpoint {

        private final TileEntity tile;
        private final IEnergySink sink;
        private final ForgeDirection side;

        IC2SinkEndpoint(TileEntity tile, IEnergySink sink, ForgeDirection side) {
            this.tile = tile;
            this.sink = sink;
            this.side = side;
        }

        @Override
        public boolean isValid() {
            return !tile.isInvalid() && tile.getWorldObj() != null;
        }

        @Override
        public Object getTargetIdentity() {
            return tile;
        }

        @Override
        public boolean needsEnergy() {
            return sink.getDemandedEnergy() > 0.0;
        }

        @Override
        public long getMaxInputVoltage() {
            int tier = sink.getSinkTier();
            if (tier >= 14) {
                return Integer.MAX_VALUE;
            }
            double power = EnergyNet.instance != null ? EnergyNet.instance.getPowerFromTier(tier) : 32.0;
            return Math.max(32L, (long) Math.min(power, Long.MAX_VALUE));
        }

        @Override
        public long getMaxInputAmperage() {
            return 64L;
        }

        @Override
        public long getDemandedEU() {
            double demanded = sink.getDemandedEnergy();
            if (demanded <= 0.0) return 0L;
            return (long) Math.min(Math.ceil(demanded), Long.MAX_VALUE);
        }

        @Override
        public long injectEnergy(long voltage, long amperage) {
            long used = 0L;
            while (used < amperage && !tile.isInvalid() && sink.getDemandedEnergy() > 0.0) {
                double leftover = sink.injectEnergy(side, (double) voltage, (double) voltage);
                if (leftover < (double) voltage) {
                    used++;
                } else {
                    break;
                }
            }
            return used;
        }
    }

    private static final class RFReceiverEndpoint implements IEnergyEndpoint {

        private final TileEntity tile;
        private final IEnergyReceiver receiver;
        private final ForgeDirection side;

        RFReceiverEndpoint(TileEntity tile, IEnergyReceiver receiver, ForgeDirection side) {
            this.tile = tile;
            this.receiver = receiver;
            this.side = side;
        }

        @Override
        public boolean isValid() {
            return !tile.isInvalid() && tile.getWorldObj() != null && receiver.canConnectEnergy(side);
        }

        @Override
        public Object getTargetIdentity() {
            return tile;
        }

        @Override
        public boolean needsEnergy() {
            return receiver.receiveEnergy(side, 1, true) > 0;
        }

        @Override
        public long getMaxInputVoltage() {
            return 8_192L;
        }

        @Override
        public long getMaxInputAmperage() {
            return 16L;
        }

        @Override
        public long getDemandedEU() {
            int ratio = Math.max(1, GregTechAPI.mEUtoRF);
            int maxRF = receiver.receiveEnergy(side, Integer.MAX_VALUE, true);
            if (maxRF <= 0) return 0L;
            return Math.max(1L, (maxRF * 100L) / ratio);
        }

        @Override
        public long injectEnergy(long voltage, long amperage) {
            int ratio = Math.max(1, GregTechAPI.mEUtoRF);
            long used = 0L;
            for (long i = 0; i < amperage; i++) {
                long rfLong = (voltage * ratio) / 100L;
                int rf = (int) Math.min(rfLong, Integer.MAX_VALUE);
                if (rf <= 0) break;
                int accepted = receiver.receiveEnergy(side, rf, false);
                if (accepted > 0) {
                    used++;
                } else {
                    break;
                }
            }
            return used;
        }
    }
}
