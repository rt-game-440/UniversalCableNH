package com.gtnh.universalcable.test;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;

/**
 * 游戏内真机集成测试指令：`/uc_test`
 */
public class CommandUniversalCableTest extends CommandBase {

    @Override
    public String getCommandName() {
        return "uc_test";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/uc_test - 在当前世界执行 GTNH 万用线缆全量真机集成测试";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 2;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        FieldTestRunner.INSTANCE.startManualTest(sender);
    }
}
