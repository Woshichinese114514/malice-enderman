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

    public static final ForgeConfigSpec.IntValue DEFENDER_DETECTION_RADIUS =
            BUILDER.comment("Radius in which an idle enderman searches for non-vanilla candidates.")
                    .defineInRange("defenderDetectionRadius", 64, 1, 128);
    public static final ForgeConfigSpec.IntValue DEFENDER_SCAN_INTERVAL =
            BUILDER.comment("Ticks between defender candidate scans while idle or looking for a new target.")
                    .defineInRange("defenderScanIntervalTicks", 10, 1, 200);
    public static final ForgeConfigSpec.IntValue DEFENDER_COOLDOWN =
            BUILDER.comment("Ticks during which an enderman cannot enter the defender state again after leaving it.")
                    .defineInRange("defenderCooldownTicks", 100, 0, 12000);
    public static final ForgeConfigSpec.IntValue DEFENDER_RETREAT_MIN =
            BUILDER.comment("Minimum distance from the target for a defender retreat teleport.")
                    .defineInRange("defenderRetreatMin", 8, 1, 64);
    public static final ForgeConfigSpec.IntValue DEFENDER_RETREAT_MAX =
            BUILDER.comment("Maximum distance from the target for a defender retreat teleport.")
                    .defineInRange("defenderRetreatMax", 16, 1, 64);
    public static final ForgeConfigSpec.DoubleValue DEFENDER_MAX_DAMAGE_REDUCTION =
            BUILDER.comment("Maximum damage reduction fraction while defending.")
                    .defineInRange("defenderMaxDamageReduction", 0.995D, 0.0D, 1.0D);
    public static final ForgeConfigSpec.DoubleValue DEFENDER_REDUCTION_HEALTH_FRACTION =
            BUILDER.comment("Remaining health fraction at which the maximum defender damage reduction is reached.")
                    .defineInRange("defenderReductionHealthFraction", 0.10D, 0.01D, 1.0D);
    public static final ForgeConfigSpec.DoubleValue DEFENDER_DAMAGE_CAP_FRACTION =
            BUILDER.comment("Maximum fraction of the defender's maximum health that one hit may remove.")
                    .defineInRange("defenderDamageCapFraction", 0.10D, 0.001D, 1.0D);
    public static final ForgeConfigSpec.IntValue DEFENDER_DEATH_RADIUS =
            BUILDER.comment("Radius of the defender deathrattle effect.")
                    .defineInRange("defenderDeathRadius", 64, 1, 128);
    public static final ForgeConfigSpec.DoubleValue DEFENDER_DEATH_VOID_DAMAGE =
            BUILDER.comment("Sourceless void damage dealt to candidates by the defender deathrattle.")
                    .defineInRange("defenderDeathVoidDamage", 1000000.0D, 0.0D, 1.0E12D);
    public static final ForgeConfigSpec.BooleanValue DEFENDER_STRICT_SET_HEALTH =
            BUILDER.comment("Enable the optional Mixin that clamps direct setHealth calls against a defending enderman. Defaults to false.")
                    .define("defenderStrictSetHealth", false);
    public static final ForgeConfigSpec.IntValue DEFENDER_TELEPORT_FX_INTERVAL =
            BUILDER.comment("Minimum ticks between defender teleport sounds and particles.")
                    .defineInRange("defenderTeleportFxIntervalTicks", 4, 1, 20);

    public static final ForgeConfigSpec SPEC = BUILDER.build();

    private Config() {
    }
}
