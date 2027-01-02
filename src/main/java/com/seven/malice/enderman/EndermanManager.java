package com.seven.malice.enderman;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class EndermanManager {
    private static final Map<UUID, State> STATES = new HashMap<>();

    private static final int PHASE_APPROACH = 0;
    private static final int PHASE_RETREAT = 1;

    // Eight candidate spots around the target: cardinals at distance 2, diagonals at ~1.41.
    private static final int[][] DIRS = {
            {2, 0}, {1, 1}, {0, 2}, {-1, 1}, {-2, 0}, {-1, -1}, {0, -2}, {1, -1}
    };

    private static final String NBT_COMBAT = "MaliceEndermanCombat";
    private static final String NBT_AGGRO_LOCK = "MaliceEndermanAggroLock";
    private static final String NBT_NEXT_THEFT_SCAN = "MaliceEndermanNextTheftScan";
    private static final String NBT_THEFT_COOLDOWN = "MaliceEndermanTheftCooldown";
    private static final String NBT_DELIVERED_UNTIL = "MaliceEndermanDeliveredUntil";

    private EndermanManager() {
    }

    static final class State {
        int phase = PHASE_APPROACH;
        int timer = 0;
        int lastDir = -1;
        int pendingDir = -1;
        int triedMask = 0;
        int dirSeed = -1;
        UUID carriedCreeper = null;
        boolean originalNoAi = false;
        boolean defender = false;
        int teleportFxCooldown = 0;
    }

    private enum SpotResult {
        READY,
        WAIT,
        FAIL
    }

    public static void clearAll() {
        STATES.clear();
        DefenderManager.clearAll();
    }

    public static void tick(EnderMan enderman) {
        Level rawLevel = enderman.level();
        if (!(rawLevel instanceof ServerLevel level)) {
            return;
        }
        Entity vehicle = enderman.getVehicle();
        if (vehicle instanceof Boat || vehicle instanceof AbstractMinecart) {
            enderman.stopRiding();
        }

        if (DefenderManager.tick(enderman, level)) {
            return;
        }

        UUID id = enderman.getUUID();
        if (!enderman.isAlive()) {
            cleanupDead(enderman);
            return;
        }

        LivingEntity target = effectiveTarget(enderman, level);
        boolean valid = target != null && isValidTarget(enderman, target);
        if (valid && target instanceof Player player && (player.isCreative() || player.isSpectator())) {
            enderman.setTarget(null);
            target = null;
            valid = false;
        }

        CompoundTag data = enderman.getPersistentData();
        State state = STATES.get(id);

        if (state == null && data.getBoolean(NBT_COMBAT)) {
            // The world was saved/reloaded while a combat was in progress.
            if (valid) {
                state = new State();
                state.originalNoAi = false;
                STATES.put(id, state);
            } else {
                cleanupStale(enderman);
            }
        }

        if (valid) {
            if (state == null) {
                state = new State();
                state.originalNoAi = enderman.isNoAi();
                STATES.put(id, state);
                data.putBoolean(NBT_COMBAT, true);
                enderman.setNoAi(true);
                enderman.setDeltaMovement(Vec3.ZERO);
            }
            syncCarriedCreeper(enderman, state);
            combatTick(enderman, level, state, target);
            return;
        }

        if (state != null) {
            endCombat(enderman, level, state, true);
        } else if (data.getBoolean(NBT_COMBAT)) {
            cleanupStale(enderman);
        }

        if (enderman.getTarget() == null && !enderman.isPassenger()) {
            if (DefenderManager.tryEnter(enderman, level)) {
                return;
            }
            if (!enderman.isNoAi()) {
                idleTheft(enderman, level);
            }
        }
    }

    private static LivingEntity effectiveTarget(EnderMan enderman, ServerLevel level) {
        LivingEntity target = enderman.getTarget();
        if (target != null) {
            return target;
        }
        CompoundTag data = enderman.getPersistentData();
        long now = level.getGameTime();
        if (now < data.getLong(NBT_AGGRO_LOCK)) {
            return null;
        }
        LivingEntity attacker = enderman.getLastHurtByMob();
        if (attacker == null) {
            return null;
        }
        if (now - enderman.getLastHurtByMobTimestamp() > 100L) {
            return null;
        }
        if (!isValidTarget(enderman, attacker)) {
            return null;
        }
        enderman.setTarget(attacker);
        return attacker;
    }

    private static boolean isValidTarget(EnderMan enderman, LivingEntity target) {
        if (target == null || !target.isAlive()) {
            return false;
        }
        if (target.level() != enderman.level()) {
            return false;
        }
        if (target instanceof EnderMan) {
            return false;
        }
        if (target instanceof EnderDragon || target instanceof WitherBoss || target instanceof Warden) {
            return false;
        }
        if (target instanceof Player player && (player.isCreative() || player.isSpectator())) {
            return false;
        }
        return true;
    }

    private static void syncCarriedCreeper(EnderMan enderman, State state) {
        if (state.carriedCreeper != null) {
            return;
        }
        for (Entity passenger : enderman.getPassengers()) {
            if (passenger instanceof Creeper creeper) {
                state.carriedCreeper = creeper.getUUID();
                return;
            }
        }
    }

    static void combatTick(EnderMan enderman, ServerLevel level, State state, LivingEntity target) {
        if (state.defender && state.teleportFxCooldown > 0) {
            state.teleportFxCooldown--;
        }

        if (!state.defender && state.carriedCreeper != null) {
            Creeper creeper = findCreeperByUuid(enderman, state.carriedCreeper);
            if (creeper == null || !creeper.isAlive()) {
                state.carriedCreeper = null;
            } else {
                deliverCreeper(enderman, level, state, creeper, target);
                return;
            }
        }

        // A creeper within range takes priority over attacking the player.
        if (!state.defender && target instanceof Player) {
            Creeper creeper = findNearbyCreeper(level, enderman, target);
            if (creeper != null && grabCreeper(enderman, state, creeper)) {
                deliverCreeper(enderman, level, state, creeper, target);
                return;
            }
        }

        if (state.timer > 0) {
            state.timer--;
            return;
        }

        if (state.phase == PHASE_APPROACH) {
            int[] budget = {Config.BREAK_PER_TICK.get()};
            SpotResult result = tryApproach(enderman, level, state, target, budget);
            if (result == SpotResult.READY) {
                if (Config.CANCEL_TARGET_INVULNERABILITY.get()) {
                    target.invulnerableTime = 0;
                }
                boolean hit = enderman.doHurtTarget(target);
                if (hit && state.defender) {
                    DefenderManager.applyTrueDamage(enderman, target);
                }
                if (target.isAlive() && level.random.nextDouble() < Config.GRAB_CHANCE.get()) {
                    boolean grabbed = false;
                    if (isRecentAttacker(enderman, target)) {
                        grabbed = liftAndDrop(level, target);
                    }
                    if (!grabbed) {
                        grabbed = tryGrabToHazard(level, target);
                    }
                    if (grabbed) {
                        if (state.defender) {
                            DefenderManager.onDefenderTargetGrabbed(enderman);
                            enderman.setTarget(null);
                            state.phase = PHASE_APPROACH;
                            state.timer = 0;
                            resetApproach(state);
                            return;
                        }
                        enderman.getPersistentData().putLong(NBT_AGGRO_LOCK, level.getGameTime() + 40L);
                        endCombat(enderman, level, state, true);
                        return;
                    }
                }
                state.phase = PHASE_RETREAT;
                state.timer = state.defender ? 0 : nextDelay(level.random);
                resetApproach(state);
            } else if (result == SpotResult.WAIT) {
                state.timer = 0;
            } else {
                state.timer = 5;
                resetApproach(state);
            }
            return;
        }

        Vec3 retreat = findRetreatSpot(enderman, level, target, state.defender);
        if (retreat != null) {
            if (state.defender) {
                teleportDefender(enderman, state, retreat.x, retreat.y, retreat.z);
            } else {
                teleportEntity(enderman, retreat.x, retreat.y, retreat.z);
            }
        }
        state.phase = PHASE_APPROACH;
        resetApproach(state);
        state.timer = state.defender ? 0 : nextDelay(level.random);
    }

    private static void resetApproach(State state) {
        state.pendingDir = -1;
        state.triedMask = 0;
        state.dirSeed = -1;
    }

    private static int nextDelay(RandomSource random) {
        int min = Config.TELEPORT_MIN.get();
        int max = Config.TELEPORT_MAX.get();
        if (min > max) {
            int tmp = min;
            min = max;
            max = tmp;
        }
        return min + random.nextInt(max - min + 1);
    }

    private static SpotResult tryApproach(EnderMan enderman, ServerLevel level, State state, LivingEntity target, int[] budget) {
        while (true) {
            if (state.pendingDir < 0) {
                int dir = pickDirection(state, level.random);
                if (dir < 0) {
                    return SpotResult.FAIL;
                }
                state.pendingDir = dir;
                state.triedMask |= 1 << dir;
            }

            SpotResult result = prepareSpot(enderman, level, target, state.pendingDir, budget, state.defender);
            if (result == SpotResult.FAIL) {
                state.pendingDir = -1;
                continue;
            }
            if (result == SpotResult.WAIT) {
                return SpotResult.WAIT;
            }

            Vec3 spot = spotFor(target, state.pendingDir);
            if (state.defender) {
                teleportDefender(enderman, state, spot.x, spot.y, spot.z);
            } else {
                teleportEntity(enderman, spot.x, spot.y, spot.z);
            }
            state.lastDir = state.pendingDir;
            state.pendingDir = -1;
            return SpotResult.READY;
        }
    }

    private static int pickDirection(State state, RandomSource random) {
        if (state.dirSeed < 0) {
            state.dirSeed = random.nextInt(8);
        }
        for (int pass = 0; pass < 2; pass++) {
            for (int k = 0; k < 8; k++) {
                int dir = (state.dirSeed + k * 3) & 7;
                if ((state.triedMask & (1 << dir)) != 0) {
                    continue;
                }
                if (pass == 0 && dir == state.lastDir) {
                    continue;
                }
                if (state.triedMask == 0xFF) {
                    return -1;
                }
                return dir;
            }
        }
        return -1;
    }

    private static Vec3 spotFor(LivingEntity target, int dir) {
        int[] offset = DIRS[dir];
        BlockPos base = target.blockPosition();
        return new Vec3(base.getX() + 0.5D + offset[0], target.getY(), base.getZ() + 0.5D + offset[1]);
    }

    private static SpotResult prepareSpot(EnderMan enderman, ServerLevel level, LivingEntity target, int dir, int[] budget, boolean defender) {
        int[] offset = DIRS[dir];
        BlockPos base = target.blockPosition();
        double x = base.getX() + 0.5D + offset[0];
        double z = base.getZ() + 0.5D + offset[1];
        double y = target.getY();
        AABB box = new AABB(x - 0.3D, y, z - 0.3D, x + 0.3D, y + 2.9D, z + 0.3D);

        List<BlockPos> toBreak = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(
                Mth.floor(box.minX), Mth.floor(box.minY), Mth.floor(box.minZ),
                Mth.floor(box.maxX), Mth.floor(box.maxY), Mth.floor(box.maxZ))) {
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            AABB unit = new AABB(pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1.0D, pos.getY() + 1.0D, pos.getZ() + 1.0D);
            if (!state.getFluidState().isEmpty()) {
                if (unit.intersects(box)) {
                    if (!defender) {
                        return SpotResult.FAIL;
                    }
                    if (!intersects(level, pos, state, box)) {
                        continue;
                    }
                    if (state.getDestroySpeed(level, pos) < 0.0F) {
                        return SpotResult.FAIL;
                    }
                    toBreak.add(pos.immutable());
                }
                continue;
            }
            if (!intersects(level, pos, state, box)) {
                continue;
            }
            if (state.getDestroySpeed(level, pos) < 0.0F) {
                return SpotResult.FAIL;
            }
            toBreak.add(pos.immutable());
        }

        if (!toBreak.isEmpty()) {
            if (budget[0] <= 0) {
                return SpotResult.WAIT;
            }
            int broken = 0;
            for (BlockPos pos : toBreak) {
                if (budget[0] <= 0) {
                    break;
                }
                level.destroyBlock(pos, true, enderman);
                budget[0]--;
                broken++;
            }
            if (broken < toBreak.size()) {
                return SpotResult.WAIT;
            }
        }

        // Break the minimal line-of-sight path to the target (drops are normal).
        Vec3 eye = new Vec3(x, y + 2.55D, z);
        Vec3 targetEye = target.getEyePosition(1.0F);
        for (int i = 0; i < 8; i++) {
            BlockHitResult hit = level.clip(new ClipContext(eye, targetEye,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, enderman));
            if (hit.getType() == HitResult.Type.MISS) {
                return SpotResult.READY;
            }
            BlockPos pos = hit.getBlockPos();
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                return SpotResult.READY;
            }
            if (state.getDestroySpeed(level, pos) < 0.0F) {
                return SpotResult.FAIL;
            }
            if (budget[0] <= 0) {
                return SpotResult.WAIT;
            }
            if (!level.destroyBlock(pos, true, enderman)) {
                return SpotResult.FAIL;
            }
            budget[0]--;
        }
        return SpotResult.WAIT;
    }

    private static boolean intersects(ServerLevel level, BlockPos pos, BlockState state, AABB box) {
        var shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            return false;
        }
        for (AABB part : shape.toAabbs()) {
            if (part.move(pos.getX(), pos.getY(), pos.getZ()).intersects(box)) {
                return true;
            }
        }
        return false;
    }

    private static Vec3 findRetreatSpot(EnderMan enderman, ServerLevel level, LivingEntity target, boolean defender) {
        BlockPos base = target.blockPosition();
        double min = defender ? Config.DEFENDER_RETREAT_MIN.get() : 4.0D;
        double max = defender ? Config.DEFENDER_RETREAT_MAX.get() : 8.0D;
        if (min > max) {
            double tmp = min;
            min = max;
            max = tmp;
        }
        for (int attempt = 0; attempt < 24; attempt++) {
            double angle = level.random.nextDouble() * Math.PI * 2.0D;
            double distance = min + level.random.nextDouble() * (max - min);
            double x = base.getX() + 0.5D + Math.cos(angle) * distance;
            double z = base.getZ() + 0.5D + Math.sin(angle) * distance;
            double y = target.getY() + level.random.nextInt(3) - 1;
            if (isFreeSpot(enderman, level, x, y, z, defender)) {
                return new Vec3(x, y, z);
            }
        }
        return null;
    }

    private static boolean isFreeSpot(EnderMan enderman, ServerLevel level, double x, double y, double z, boolean defender) {
        if (y < level.getMinBuildHeight() || y + 2.9D > level.getMaxBuildHeight()) {
            return false;
        }
        if (!level.hasChunkAt(BlockPos.containing(x, y, z))) {
            return false;
        }
        AABB box = new AABB(x - 0.3D, y, z - 0.3D, x + 0.3D, y + 2.9D, z + 0.3D);
        if (!level.noCollision(enderman, box)) {
            return false;
        }
        if (defender) {
            return true;
        }
        for (BlockPos pos : BlockPos.betweenClosed(
                Mth.floor(box.minX), Mth.floor(box.minY), Mth.floor(box.minZ),
                Mth.floor(box.maxX), Mth.floor(box.maxY), Mth.floor(box.maxZ))) {
            if (!level.getBlockState(pos).getFluidState().isEmpty()) {
                return false;
            }
        }
        BlockPos below = BlockPos.containing(x, y - 0.05D, z);
        return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    private static void teleportEntity(Entity entity, double x, double y, double z) {
        teleportEntity(entity, x, y, z, true);
    }

    private static void teleportEntity(Entity entity, double x, double y, double z, boolean playFx) {
        entity.teleportTo(x, y, z);
        entity.setDeltaMovement(Vec3.ZERO);
        entity.fallDistance = 0.0F;
        if (playFx && entity.level() instanceof ServerLevel level) {
            level.playSound(null, x, y, z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.0F, 1.0F);
            level.sendParticles(ParticleTypes.PORTAL, x, y + 1.0D, z, 24, 0.4D, 0.6D, 0.4D, 0.1D);
        }
    }

    private static void teleportDefender(EnderMan enderman, State state, double x, double y, double z) {
        boolean playFx = state.teleportFxCooldown <= 0;
        teleportEntity(enderman, x, y, z, playFx);
        if (playFx) {
            state.teleportFxCooldown = Config.DEFENDER_TELEPORT_FX_INTERVAL.get();
        }
    }

    private static void endCombat(EnderMan enderman, ServerLevel level, State state, boolean clearTarget) {
        if (state != null && state.carriedCreeper != null) {
            Creeper creeper = findCreeperByUuid(enderman, state.carriedCreeper);
            if (creeper != null) {
                releaseCreeper(enderman, creeper, null);
            }
        }
        releaseCreeperPassengers(enderman);
        STATES.remove(enderman.getUUID());
        enderman.getPersistentData().putBoolean(NBT_COMBAT, false);
        enderman.setNoAi(state != null && state.originalNoAi);
        if (clearTarget) {
            enderman.setTarget(null);
        }
    }

    private static void cleanupStale(EnderMan enderman) {
        releaseCreeperPassengers(enderman);
        STATES.remove(enderman.getUUID());
        enderman.getPersistentData().putBoolean(NBT_COMBAT, false);
        enderman.setNoAi(false);
        enderman.setTarget(null);
    }

    private static void cleanupDead(EnderMan enderman) {
        State state = STATES.remove(enderman.getUUID());
        if (state != null && state.carriedCreeper != null) {
            // death cleanup; no level needed for the marker reset
            enderman.getPersistentData().putBoolean(NBT_COMBAT, false);
        }
        releaseCreeperPassengers(enderman);
        enderman.getPersistentData().putBoolean(NBT_COMBAT, false);
        DefenderManager.cleanupRemoved(enderman);
    }

    static void releaseCreeperPassengers(EnderMan enderman) {
        for (Entity passenger : new ArrayList<>(enderman.getPassengers())) {
            if (passenger instanceof Creeper creeper) {
                releaseCreeper(enderman, creeper, null);
            }
        }
    }

    private static void releaseCreeper(EnderMan enderman, Creeper creeper, LivingEntity target) {
        if (creeper.getVehicle() == enderman) {
            creeper.stopRiding();
        }
        creeper.setNoAi(false);
        if (target instanceof Player) {
            creeper.setTarget(target);
        } else {
            creeper.setTarget(null);
        }
    }

    private static Creeper findCreeperByUuid(EnderMan enderman, UUID uuid) {
        if (uuid == null) {
            return null;
        }
        for (Entity passenger : enderman.getPassengers()) {
            if (passenger instanceof Creeper creeper && creeper.getUUID().equals(uuid)) {
                return creeper;
            }
        }
        return null;
    }

    private static Creeper findNearbyCreeper(ServerLevel level, EnderMan enderman, LivingEntity target) {
        long now = level.getGameTime();
        int radius = Config.CREEPER_RADIUS.get();
        List<Creeper> creepers = level.getEntitiesOfClass(Creeper.class,
                enderman.getBoundingBox().inflate(radius),
                c -> c.isAlive()
                        && c != target
                        && c.getVehicle() == null
                        && !c.isNoAi()
                        && c.distanceToSqr(enderman) <= (double) radius * radius
                        && c.getPersistentData().getLong(NBT_DELIVERED_UNTIL) <= now);
        Creeper best = null;
        double bestDist = Double.MAX_VALUE;
        for (Creeper creeper : creepers) {
            double dist = creeper.distanceToSqr(enderman);
            if (dist < bestDist) {
                bestDist = dist;
                best = creeper;
            }
        }
        return best;
    }

    private static boolean grabCreeper(EnderMan enderman, State state, Creeper creeper) {
        if (creeper.getVehicle() != null) {
            return false;
        }
        if (!creeper.startRiding(enderman, true)) {
            return false;
        }
        creeper.setNoAi(true);
        creeper.setTarget(null);
        creeper.setSwellDir(-1);
        state.carriedCreeper = creeper.getUUID();
        state.timer = 0;
        resetApproach(state);
        return true;
    }

    private static void deliverCreeper(EnderMan enderman, ServerLevel level, State state, Creeper creeper, LivingEntity target) {
        if (creeper.getVehicle() != enderman) {
            if (!creeper.startRiding(enderman, true)) {
                state.carriedCreeper = null;
                return;
            }
        }
        creeper.setNoAi(true);
        creeper.setTarget(null);
        creeper.setSwellDir(-1);

        int[] budget = {Config.BREAK_PER_TICK.get()};
        SpotResult result = tryApproach(enderman, level, state, target, budget);
        if (result == SpotResult.WAIT) {
            return;
        }
        if (result == SpotResult.FAIL) {
            releaseCreeper(enderman, creeper, null);
            state.carriedCreeper = null;
            state.timer = 5;
            resetApproach(state);
            return;
        }

        Vec3 pos = enderman.position();
        creeper.stopRiding();
        creeper.teleportTo(pos.x, pos.y, pos.z);
        creeper.setDeltaMovement(Vec3.ZERO);
        creeper.setNoAi(false);
        creeper.setTarget(target instanceof Player ? target : null);
        creeper.getPersistentData().putLong(NBT_DELIVERED_UNTIL, level.getGameTime() + Config.CREEPER_DELIVERY_COOLDOWN.get());
        state.carriedCreeper = null;

        Vec3 away = findRetreatSpot(enderman, level, target, false);
        if (away != null) {
            teleportEntity(enderman, away.x, away.y, away.z);
        }
        state.phase = PHASE_APPROACH;
        resetApproach(state);
        state.timer = nextDelay(level.random);
    }

    private static boolean isRecentAttacker(EnderMan enderman, LivingEntity target) {
        LivingEntity attacker = enderman.getLastHurtByMob();
        return attacker != null && attacker.getUUID().equals(target.getUUID());
    }

    private record DryColumn(int x, int z, int surfaceY) {
    }

    /**
     * Carries an attacker straight up above dry ground and lets it fall. The drop height is
     * 1.5 blocks per point of the victim's current health. The victim's own column is preferred;
     * nearby dry columns are tried only when the original column has water below.
     */
    private static boolean liftAndDrop(ServerLevel level, LivingEntity victim) {
        if (victim instanceof Player player && (player.isCreative() || player.isSpectator())) {
            return false;
        }
        if (victim.getHealth() <= 0.0F) {
            return false;
        }

        BlockPos origin = victim.blockPosition();
        DryColumn column = findDryColumn(level, origin, 8);
        if (column == null) {
            return false;
        }

        double lift = victim.getHealth() * 1.5D;
        double releaseY = column.surfaceY + lift;
        double maxY = level.getMaxBuildHeight() - 2.0D;
        if (releaseY > maxY) {
            releaseY = maxY;
        }
        if (releaseY <= level.getMinBuildHeight()) {
            return false;
        }

        if (victim.isPassenger()) {
            victim.stopRiding();
        }
        double targetX = column.x + 0.5D;
        double targetZ = column.z + 0.5D;
        if (victim instanceof ServerPlayer serverPlayer) {
            serverPlayer.teleportTo(level, targetX, releaseY, targetZ, serverPlayer.getYRot(), serverPlayer.getXRot());
        } else {
            victim.teleportTo(targetX, releaseY, targetZ);
        }
        victim.setDeltaMovement(Vec3.ZERO);
        victim.fallDistance = 0.0F;
        level.playSound(null, targetX, releaseY, targetZ, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.0F, 1.0F);
        level.sendParticles(ParticleTypes.PORTAL, targetX, releaseY + 1.0D, targetZ, 24, 0.4D, 0.6D, 0.4D, 0.1D);
        return true;
    }

    private static DryColumn findDryColumn(ServerLevel level, BlockPos origin, int maxRadius) {
        for (int radius = 0; radius <= maxRadius; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (radius > 0 && Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    int x = origin.getX() + dx;
                    int z = origin.getZ() + dz;
                    if (!level.hasChunkAt(new BlockPos(x, 0, z))) {
                        continue;
                    }
                    int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                    if (surfaceY <= level.getMinBuildHeight() || surfaceY >= level.getMaxBuildHeight()) {
                        continue;
                    }
                    BlockPos groundPos = new BlockPos(x, surfaceY - 1, z);
                    BlockState ground = level.getBlockState(groundPos);
                    if (ground.isAir() || !ground.getFluidState().isEmpty()) {
                        continue;
                    }
                    boolean hasWaterBelow = false;
                    for (int depth = 0; depth <= 3; depth++) {
                        if (!level.getBlockState(groundPos.below(depth)).getFluidState().isEmpty()) {
                            hasWaterBelow = true;
                            break;
                        }
                    }
                    if (hasWaterBelow) {
                        continue;
                    }
                    return new DryColumn(x, z, surfaceY);
                }
            }
        }
        return null;
    }

    private static boolean tryGrabToHazard(ServerLevel level, LivingEntity victim) {
        if (victim instanceof Player player && (player.isCreative() || player.isSpectator())) {
            return false;
        }

        BlockPos lava = findLava(level, victim.blockPosition(), Config.HAZARD_RADIUS.get());
        if (lava != null) {
            teleportVictim(level, victim, lava.getX() + 0.5D, lava.getY() + 1.0D, lava.getZ() + 0.5D);
            return true;
        }

        int x = Mth.floor(victim.getX());
        int z = Mth.floor(victim.getZ());
        if (level.hasChunkAt(new BlockPos(x, 0, z))) {
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            int y = top + Config.HIGH_PLACE_HEIGHT.get();
            if (y < level.getMaxBuildHeight() - 2) {
                teleportVictim(level, victim, x + 0.5D, y, z + 0.5D);
                return true;
            }
        }

        BlockPos wall = findWall(level, victim.blockPosition(), 8);
        if (wall != null) {
            teleportVictim(level, victim, wall.getX() + 0.5D, wall.getY(), wall.getZ() + 0.5D);
            return true;
        }
        return false;
    }

    private static BlockPos findLava(ServerLevel level, BlockPos center, int radius) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        BlockPos min = center.offset(-radius, -radius, -radius);
        BlockPos max = center.offset(radius, radius, radius);
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            if (!level.hasChunkAt(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (!state.is(Blocks.LAVA)) {
                continue;
            }
            if (!level.getBlockState(pos.above()).isAir()) {
                continue;
            }
            double dist = pos.distSqr(center);
            if (dist <= (double) radius * radius && dist < bestDist) {
                bestDist = dist;
                best = pos.immutable();
            }
        }
        return best;
    }

    private static BlockPos findWall(ServerLevel level, BlockPos center, int radius) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        BlockPos min = center.offset(-radius, 0, -radius);
        BlockPos max = center.offset(radius, 2, radius);
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            if (!level.hasChunkAt(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || state.hasBlockEntity() || !state.getFluidState().isEmpty()) {
                continue;
            }
            if (!state.isSuffocating(level, pos)) {
                continue;
            }
            double dist = pos.distSqr(center);
            if (dist < bestDist) {
                bestDist = dist;
                best = pos.immutable();
            }
        }
        return best;
    }

    private static void teleportVictim(ServerLevel level, LivingEntity victim, double x, double y, double z) {
        if (victim.isPassenger()) {
            victim.stopRiding();
        }
        if (victim instanceof ServerPlayer serverPlayer) {
            serverPlayer.teleportTo(level, x, y, z, serverPlayer.getYRot(), serverPlayer.getXRot());
        } else {
            victim.teleportTo(x, y, z);
        }
        victim.setDeltaMovement(Vec3.ZERO);
        victim.fallDistance = 0.0F;
        level.playSound(null, x, y, z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.0F, 1.0F);
        level.sendParticles(ParticleTypes.PORTAL, x, y + 1.0D, z, 24, 0.4D, 0.6D, 0.4D, 0.1D);
    }

    private static void idleTheft(EnderMan enderman, ServerLevel level) {
        CompoundTag data = enderman.getPersistentData();
        long now = level.getGameTime();
        if (now < data.getLong(NBT_NEXT_THEFT_SCAN)) {
            return;
        }
        data.putLong(NBT_NEXT_THEFT_SCAN, now + Config.HIGH_VALUE_SCAN_INTERVAL.get());
        if (now < data.getLong(NBT_THEFT_COOLDOWN)) {
            return;
        }

        Player nearest = null;
        double bestDist = 32.0D * 32.0D;
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }
            double dist = player.distanceToSqr(enderman);
            if (dist < bestDist) {
                bestDist = dist;
                nearest = player;
            }
        }
        if (nearest == null) {
            return;
        }

        BlockPos block = HighValueBlocks.find(level, nearest.blockPosition(), Config.HIGH_VALUE_RADIUS.get(), enderman);
        if (block == null) {
            return;
        }
        if (HighValueBlocks.stealAndRelocate(level, enderman, block)) {
            data.putLong(NBT_THEFT_COOLDOWN, now + Config.HIGH_VALUE_COOLDOWN.get());
        }
    }
}
