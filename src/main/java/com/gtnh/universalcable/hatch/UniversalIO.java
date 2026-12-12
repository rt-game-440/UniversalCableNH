package com.gtnh.universalcable.hatch;

import java.util.Arrays;

import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.ShapelessRecipes;
import net.minecraft.world.World;

import com.gtnh.universalcable.UniversalConfig;

import cpw.mods.fml.common.registry.GameRegistry;
import gregtech.api.GregTechAPI;
import gregtech.api.enums.ItemList;

public final class UniversalIO {

    private UniversalIO() {}

    public static appeng.api.util.AEColor aeColor(int color) {
        return color >= 0 && color < 16 ? appeng.api.util.AEColor.values()[gregtech.api.enums.Dyes.transformDyeIndex(color)]
            : appeng.api.util.AEColor.Transparent;
    }

    public static void register() {
        int id = UniversalConfig.ioHatchId;
        if (id >= GregTechAPI.METATILEENTITIES.length || GregTechAPI.METATILEENTITIES[id] != null) {
            throw new IllegalStateException("GT ID " + id + " unavailable. Change ioHatchId in gtnhuniversalcable.cfg");
        }
        new UniversalHatch(id);
    }

    public static ItemStack stack() {
        return new ItemStack(GregTechAPI.sBlockMachines, 1, UniversalConfig.ioHatchId);
    }

    public static void recipe() {
        GameRegistry.addRecipe(new Combine());
    }

    public static final class Combine extends ShapelessRecipes {

        public Combine() {
            super(stack(), Arrays.asList(ItemList.Hatch_Input_Bus_ME_Advanced.get(1), ItemList.Hatch_Input_ME_Advanced.get(1),
                ItemList.Hatch_Output_Bus_ME.get(1), ItemList.Hatch_Output_ME.get(1)));
        }

        @Override
        public boolean matches(InventoryCrafting grid, World world) {
            if (!super.matches(grid, world)) return false;
            // Vanilla ignores NBT. Never consume a populated machine as a blank ingredient.
            for (int i = 0; i < grid.getSizeInventory(); i++) {
                ItemStack part = grid.getStackInSlot(i);
                if (part == null || !part.hasTagCompound()) continue;
                var data = (net.minecraft.nbt.NBTTagCompound) part.getTagCompound().copy();
                data.removeTag("display");
                if (!data.hasNoTags()) return false;
            }
            return true;
        }
    }
}
