package com.gtnh.universalcable;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cpw.mods.fml.common.Mod;

@Mod(
    modid = UniversalCableMod.MODID,
    version = Tags.VERSION,
    name = "Universal Cable NH",
    acceptedMinecraftVersions = "[1.7.10]",
    dependencies = "required-after:gregtech;required-after:appliedenergistics2;required-after:gtnhlib;after:modularui2;after:Waila")
public class UniversalCableMod {

    public static final String MODID = "gtnhuniversalcable";
    public static final Logger LOG = LogManager.getLogger(MODID);
}
