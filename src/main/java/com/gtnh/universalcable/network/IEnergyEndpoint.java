package com.gtnh.universalcable.network;

/**
 * 与 Minecraft/GT 具体实现解耦的能量接收端抽象，用于：
 * 1. 统一适配 GT IBasicEnergyContainer、纯 IEnergyConnected、IC2 IEnergySink、RF IEnergyReceiver；
 * 2. 支持脱离游戏运行环境的纯 JUnit 自动化单元测试。
 */
public interface IEnergyEndpoint {

    /**
     * 端点当前是否依然有效（区块已加载、TE 未销毁）。
     */
    boolean isValid();

    /**
     * 端点所在的唯一标识（通常为目标 TileEntity 引用），用于防止能源自回环注入。
     */
    Object getTargetIdentity();

    /**
     * 该端点本 tick 是否还需要电量。
     */
    boolean needsEnergy();

    /**
     * 接收端能安全承受的最高单包电压（EU/p）。
     */
    long getMaxInputVoltage();

    /**
     * 网络给该端点打包时用的单包电压。默认按目标的安全电压变压；中继类端点（GT P2P）改为沿用电源电压。
     */
    default long getPacketVoltage(long sourceVoltage) {
        return getMaxInputVoltage();
    }

    /**
     * 接收端单 tick 最多可接受的安培数。
     */
    long getMaxInputAmperage();

    /**
     * 接收端当前还需要多少 EU 才能充满。可按本次实际可供给的 availableEU 提前停止查询。
     */
    long getDemandedEU(long availableEU);

    /**
     * 是否支持以小于 {@link #getMaxInputVoltage()} 的任意正电压注入零头电量。
     * GT 机器和 IC2 机器均支持。
     */
    default boolean acceptsPartialVoltage() {
        return true;
    }

    /**
     * 向接收端注入电能。
     *
     * @param voltage  安全电压（保证 <= getMaxInputVoltage()）
     * @param amperage 注入安培数（保证 <= getMaxInputAmperage()）
     * @return 实际消耗的安培数
     */
    long injectEnergy(long voltage, long amperage);
}
