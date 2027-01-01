package com.seven.malice.enderman;

import net.minecraftforge.common.ForgeConfigSpec;

public final class Config {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    public static final ForgeConfigSpec.DoubleValue GRAB_CHANCE =
            BUILDER.comment("Chance per attack to grab the victim and send them to a hazard.")
                    .defineInRange("grabChance", 0.02D, 0.0D, 1.0D);
    public static final ForgeConfigSpec.BooleanValue CANCEL_TARGET_INVULNERABILITY =
            BUILDER.comment("Clear the target's invulnerability frames before every combat attack so each attack can deal damage. Set to false to respect vanilla invulnerability frames.")
                    .define("cancelTargetInvulnerability", true);
    public static final ForgeConfigSpec.IntValue TELEPORT_MIN =
            BUILDER.comment("Minimum ticks between combat teleports.")
                    .defineInRange("teleportMinTicks", 2, 1, 100);
    public static final ForgeConfigSpec.IntValue TELEPORT_MAX =
            BUILDER.comment("Maximum ticks between combat teleports.")
                    .defineInRange("teleportMaxTicks", 3, 1, 100);
    public static final ForgeConfigSpec.IntValue BREAK_PER_TICK =
            BUILDER.comment("Maximum blocks destroyed per tick while clearing a combat position.")
                    .defineInRange("breakBlocksPerTick", 4, 1, 32);
    public static final ForgeConfigSpec.IntValue CREEPER_RADIUS =
            BUILDER.comment("Radius in which a creeper is grabbed instead of attacking.")
                    .defineInRange("creeperRadius", 32, 1, 128);
    public static final ForgeConfigSpec.IntValue HIGH_VALUE_RADIUS =
            BUILDER.comment("Radius around a player to search for high-value blocks.")
                    .defineInRange("highValueRadius", 16, 1, 64);
    public static final ForgeConfigSpec.IntValue HIGH_VALUE_COOLDOWN =
            BUILDER.comment("Cooldown in ticks after moving a high-value block.")
                    .defineInRange("highValueCooldownTicks", 100, 0, 12000);
    public static final ForgeConfigSpec.IntValue TELEPORT_DISTANCE =
            BUILDER.comment("Maximum horizontal distance for relocating high-value blocks.")
                    .defineInRange("highValueTeleportDistance", 32, 1, 128);
    public static final ForgeConfigSpec.IntValue HAZARD_RADIUS =
            BUILDER.comment("Radius to search for a lava hazard when grabbing.")
                    .defineInRange("hazardRadius", 16, 1, 64);
    public static final ForgeConfigSpec.IntValue HIGH_PLACE_HEIGHT =
            BUILDER.comment("How many blocks above the surface a grabbed victim is dropped.")
                    .defineInRange("highPlaceHeight", 24, 4, 128);
    public static final ForgeConfigSpec.IntValue CREEPER_DELIVERY_COOLDOWN =
            BUILDER.comment("Ticks before the same creeper is considered for delivery again.")
                    .defineInRange("creeperDeliveryCooldownTicks", 100, 0, 12000);
    public static final ForgeConfigSpec.IntValue HIGH_VALUE_SCAN_INTERVAL =
            BUILDER.comment("Ticks between high-value block scans for an idle enderman.")
                    .defineInRange("highValueScanIntervalTicks", 20, 1, 600);

    public static final ForgeConfigSpec SPEC = BUILDER.build();

    private Config() {
    }
}
