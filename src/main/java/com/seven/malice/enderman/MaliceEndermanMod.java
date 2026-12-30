package com.seven.malice.enderman;

import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

@Mod(MaliceEndermanMod.MODID)
public class MaliceEndermanMod {
    public static final String MODID = "maliceenderman";
    public static final Logger LOGGER = LogUtils.getLogger();

    public MaliceEndermanMod(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }
}
