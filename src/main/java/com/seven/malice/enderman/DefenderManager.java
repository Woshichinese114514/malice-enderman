package com.seven.malice.enderman;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class DefenderManager {
    private static final Map<UUID, DefenderState> STATES = new HashMap<>();
    private static final float EPSILON = 1.0E-4F;

    private static final String NBT_DEFENDER = "MaliceEndermanDefender";
    private static final String NBT_TARGET = "MaliceEndermanDefenderTarget";
    private static final String NBT_COOLDOWN = "MaliceEndermanDefenderCooldown";
    private static final String NBT_ORIGINAL_NOAI = "MaliceEndermanDefenderOriginalNoAi";
    private static final String NBT_NEXT_SCAN = "MaliceEndermanDefenderNextScan";

    private static final class DefenderState {
        final EndermanManager.State combat = new EndermanManager.State();
        UUID targetUuid;
        float baseline;
        float eventLoss;
        long nextScanGameTime;
        boolean bypassGuard;
        boolean deathrattleDone;
    }

    private DefenderManager() {
    }

    static void clearAll() {
        STATES.clear();
    }

    static void cleanupRemoved(EnderMan enderman) {
        DefenderState state = STATES.remove(enderman.getUUID());
        if (state != null) {
            EndermanManager.releaseCreeperPassengers(enderman);
        }
    }

    static boolean isDefending(EnderMan enderman) {
        return STATES.containsKey(enderman.getUUID())
                || enderman.getPersistentData().getBoolean(NBT_DEFENDER);
    }

    static boolean isCurrentDefenderTarget(LivingEntity target) {
        if (target == null || !(target.level() instanceof ServerLevel level)) {
            return false;
        }
        UUID targetId = target.getUUID();
        for (Map.Entry<UUID, DefenderState> entry : STATES.entrySet()) {
            DefenderState state = entry.getValue();
            if (!targetId.equals(state.targetUuid)) {
                continue;
            }
            Entity owner = level.getEntity(entry.getKey());
            if (owner instanceof EnderMan enderman
                    && !enderman.isRemoved()
                    && enderman.level() == target.level()
                    && isDefending(enderman)) {
                return true;
            }
        }
        return false;
    }

    private static DefenderState ensureState(EnderMan enderman) {
        UUID id = enderman.getUUID();
        DefenderState existing = STATES.get(id);
        if (existing != null) {
            return existing;
        }
        CompoundTag data = enderman.getPersistentData();
        if (!data.getBoolean(NBT_DEFENDER)) {
            return null;
        }
        DefenderState state = new DefenderState();
        state.combat.defender = true;
        state.combat.originalNoAi = data.getBoolean(NBT_ORIGINAL_NOAI);
        state.baseline = enderman.getHealth();
        if (data.hasUUID(NBT_TARGET)) {
            state.targetUuid = data.getUUID(NBT_TARGET);
        }
        STATES.put(id, state);
        return state;
    }

    static boolean tryEnter(EnderMan enderman, ServerLevel level) {
        if (enderman.isRemoved() || !enderman.isAlive() || enderman.isPassenger()
                || enderman.getTarget() != null || isDefending(enderman)) {
            return false;
        }
        CompoundTag data = enderman.getPersistentData();
        long now = level.getGameTime();
        if (now < data.getLong(NBT_COOLDOWN)) {
            return false;
        }
        if (now < data.getLong(NBT_NEXT_SCAN)) {
            return false;
        }
        data.putLong(NBT_NEXT_SCAN, now + Config.DEFENDER_SCAN_INTERVAL.get());
        LivingEntity target = findCandidate(enderman, level, Config.DEFENDER_DETECTION_RADIUS.get(), false);
        if (target == null) {
            return false;
        }

        DefenderState state = new DefenderState();
        state.combat.defender = true;
        state.combat.originalNoAi = enderman.isNoAi();
        state.baseline = enderman.getHealth();
        state.targetUuid = target.getUUID();
        state.nextScanGameTime = now + Config.DEFENDER_SCAN_INTERVAL.get();
        STATES.put(enderman.getUUID(), state);
        data.putBoolean(NBT_DEFENDER, true);
        data.putUUID(NBT_TARGET, target.getUUID());
        data.putBoolean(NBT_ORIGINAL_NOAI, state.combat.originalNoAi);

        enderman.setNoAi(true);
        enderman.setTarget(target);
        enderman.setLastHurtByMob(null);
        enderman.removeAllEffects();
        enderman.setRemainingFireTicks(0);
        enderman.setTicksFrozen(0);
        EndermanManager.releaseCreeperPassengers(enderman);
        return true;
    }

    static boolean tick(EnderMan enderman, ServerLevel level) {
        DefenderState state = ensureState(enderman);
        if (state == null) {
            return false;
        }
        if (enderman.isRemoved()) {
            cleanupRemoved(enderman);
            return false;
        }
        CompoundTag data = enderman.getPersistentData();
        if (!data.getBoolean(NBT_DEFENDER)) {
            STATES.remove(enderman.getUUID());
            return false;
        }

        applyHealthGuard(enderman, state);
        if (enderman.getHealth() <= 0.0F) {
            finishDeath(enderman, state);
            return true;
        }

        enderman.setNoAi(true);
        applyPassives(enderman);

        long now = level.getGameTime();
        LivingEntity target = resolveTrackedTarget(enderman, level, state);
        if (target == null) {
            enderman.setTarget(null);
            state.targetUuid = null;
            data.remove(NBT_TARGET);
            target = findCandidate(enderman, level, Config.DEFENDER_DETECTION_RADIUS.get(), false);
            if (target == null) {
                exitDefender(enderman, level, state);
                return true;
            }
            trackTarget(enderman, state, target);
            state.nextScanGameTime = now + Config.DEFENDER_SCAN_INTERVAL.get();
        } else if (!isHostile(target) && now >= state.nextScanGameTime) {
            state.nextScanGameTime = now + Config.DEFENDER_SCAN_INTERVAL.get();
            LivingEntity hostile = findCandidate(enderman, level, Config.DEFENDER_DETECTION_RADIUS.get(), true);
            if (hostile != null && hostile != target) {
                target = hostile;
                trackTarget(enderman, state, target);
            }
        }

        if (enderman.getTarget() != target) {
            enderman.setTarget(target);
        }
        EndermanManager.combatTick(enderman, level, state.combat, target);
        return true;
    }

    private static LivingEntity resolveTrackedTarget(EnderMan enderman, ServerLevel level, DefenderState state) {
        if (state.targetUuid != null) {
            Entity entity = level.getEntity(state.targetUuid);
            if (entity instanceof LivingEntity living && isCandidate(enderman, living)) {
                return living;
            }
        }
        LivingEntity current = enderman.getTarget();
        if (current != null && isCandidate(enderman, current)) {
            return current;
        }
        return null;
    }

    private static void trackTarget(EnderMan enderman, DefenderState state, LivingEntity target) {
        state.targetUuid = target.getUUID();
        enderman.getPersistentData().putUUID(NBT_TARGET, state.targetUuid);
        enderman.setTarget(target);
    }

    private static LivingEntity findCandidate(EnderMan owner, ServerLevel level, int radius, boolean hostilesOnly) {
        double radiusSqr = (double) radius * radius;
        List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class,
                owner.getBoundingBox().inflate(radius),
                living -> isCandidate(owner, living) && living.distanceToSqr(owner) <= radiusSqr);
        LivingEntity nearestHostile = null;
        LivingEntity nearestAny = null;
        double bestHostile = Double.MAX_VALUE;
        double bestAny = Double.MAX_VALUE;
        for (LivingEntity living : candidates) {
            double distance = living.distanceToSqr(owner);
            if (isHostile(living) && distance < bestHostile) {
                bestHostile = distance;
                nearestHostile = living;
            }
            if (!hostilesOnly && distance < bestAny) {
                bestAny = distance;
                nearestAny = living;
            }
        }
        if (hostilesOnly) {
            return nearestHostile;
        }
        return nearestHostile != null ? nearestHostile : nearestAny;
    }

    private static boolean isCandidate(EnderMan owner, LivingEntity living) {
        if (living == null || living == owner || !living.isAlive() || living.isRemoved()) {
            return false;
        }
        if (living.level() != owner.level()) {
            return false;
        }
        if (living instanceof Player || living instanceof EnderMan) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(living.getType());
        return id != null && !"minecraft".equals(id.getNamespace());
    }

    private static boolean isHostile(LivingEntity living) {
        if (living instanceof Enemy) {
            return true;
        }
        if (living.getType().getCategory() == MobCategory.MONSTER) {
            return true;
        }
        return living instanceof Mob mob && mob.getTarget() != null;
    }

    private static void applyPassives(EnderMan enderman) {
        enderman.setNoAi(true);
        enderman.removeAllEffects();
        enderman.setRemainingFireTicks(0);
        enderman.setTicksFrozen(0);
    }

    static void onDefenderTargetGrabbed(EnderMan enderman) {
        DefenderState state = ensureState(enderman);
        if (state == null) {
            return;
        }
        state.targetUuid = null;
        state.nextScanGameTime = 0L;
        enderman.getPersistentData().remove(NBT_TARGET);
    }

    static void applyTrueDamage(EnderMan enderman, LivingEntity target) {
        if (target == null || target == enderman || !target.isAlive() || target instanceof Player) {
            return;
        }
        float attack = (float) enderman.getAttributeValue(Attributes.ATTACK_DAMAGE);
        float amount = attack * 0.25F;
        if (!(amount > 0.0F)) {
            return;
        }
        float next = Math.max(0.0F, target.getHealth() - amount);
        target.setHealth(next);
        if (next <= 0.0F && !target.isRemoved()) {
            target.die(enderman.damageSources().mobAttack(enderman));
        }
    }

    static boolean onDefenderAttack(EnderMan enderman, DamageSource source) {
        if (!isDefending(enderman)) {
            return false;
        }
        DefenderState state = ensureState(enderman);
        if (state == null) {
            return false;
        }
        if (isExemptSource(source)) {
            state.bypassGuard = true;
            return false;
        }
        return isImmuneSource(source);
    }

    static float onDefenderDamaged(EnderMan enderman, DamageSource source, float amount) {
        if (!(amount > 0.0F) || !isDefending(enderman)) {
            return amount;
        }
        DefenderState state = ensureState(enderman);
        if (state == null) {
            return amount;
        }
        if (isExemptSource(source)) {
            state.bypassGuard = true;
            return amount;
        }
        if (isImmuneSource(source)) {
            return 0.0F;
        }
        double maxHealth = enderman.getMaxHealth();
        if (maxHealth <= 0.0D) {
            return 0.0F;
        }
        double reduction = damageReduction(enderman);
        double cap = maxHealth * Config.DEFENDER_DAMAGE_CAP_FRACTION.get();
        float result = (float) Math.min(amount * (1.0D - reduction), cap);
        if (result < 0.0F) {
            result = 0.0F;
        }
        state.eventLoss += result;
        return result;
    }

    static boolean onDefenderDeath(EnderMan enderman, DamageSource source) {
        if (!isDefending(enderman)) {
            return false;
        }
        DefenderState state = ensureState(enderman);
        if (state == null) {
            return false;
        }
        if (isExemptSource(source)) {
            triggerDeathrattle(enderman, state);
            removeDefender(enderman, state, false);
            return false;
        }
        if (enderman.getHealth() > 0.0F) {
            return true;
        }
        applyHealthGuard(enderman, state);
        if (enderman.getHealth() > 0.0F) {
            return true;
        }
        triggerDeathrattle(enderman, state);
        removeDefender(enderman, state, false);
        return false;
    }

    private static void finishDeath(EnderMan enderman, DefenderState state) {
        triggerDeathrattle(enderman, state);
        removeDefender(enderman, state, false);
        enderman.die(enderman.damageSources().generic());
    }

    private static void triggerDeathrattle(EnderMan enderman, DefenderState state) {
        if (state.deathrattleDone) {
            return;
        }
        state.deathrattleDone = true;
        if (!(enderman.level() instanceof ServerLevel level)) {
            return;
        }
        int radius = Config.DEFENDER_DEATH_RADIUS.get();
        double radiusSqr = (double) radius * radius;
        List<LivingEntity> victims = new ArrayList<>(level.getEntitiesOfClass(LivingEntity.class,
                enderman.getBoundingBox().inflate(radius),
                living -> isCandidate(enderman, living) && living.distanceToSqr(enderman) <= radiusSqr));
        float amount = Config.DEFENDER_DEATH_VOID_DAMAGE.get().floatValue();
        for (LivingEntity victim : victims) {
            if (victim.isRemoved()) {
                continue;
            }
            DamageSource source = victim.damageSources().fellOutOfWorld();
            victim.hurt(source, amount);
            if (victim.isAlive()) {
                victim.setHealth(0.0F);
                if (!victim.isRemoved()) {
                    victim.die(source);
                }
            }
        }
    }

    private static void exitDefender(EnderMan enderman, ServerLevel level, DefenderState state) {
        enderman.getPersistentData().putLong(NBT_COOLDOWN,
                level.getGameTime() + Config.DEFENDER_COOLDOWN.get());
        removeDefender(enderman, state, true);
    }

    private static void removeDefender(EnderMan enderman, DefenderState state, boolean restoreNoAi) {
        STATES.remove(enderman.getUUID());
        CompoundTag data = enderman.getPersistentData();
        data.putBoolean(NBT_DEFENDER, false);
        data.remove(NBT_TARGET);
        data.remove(NBT_ORIGINAL_NOAI);
        data.remove(NBT_NEXT_SCAN);
        enderman.setTarget(null);
        if (restoreNoAi) {
            enderman.setNoAi(state.combat.originalNoAi);
            enderman.setLastHurtByMob(null);
        }
        EndermanManager.releaseCreeperPassengers(enderman);
    }

    private static void applyHealthGuard(EnderMan enderman, DefenderState state) {
        if (state.bypassGuard) {
            state.bypassGuard = false;
            state.baseline = enderman.getHealth();
            state.eventLoss = 0.0F;
            return;
        }
        float current = enderman.getHealth();
        if (current >= state.baseline) {
            state.baseline = current;
            state.eventLoss = 0.0F;
            return;
        }
        float actualLoss = state.baseline - current;
        float allowedLoss = state.eventLoss + maxDamage(enderman);
        if (actualLoss <= allowedLoss + EPSILON) {
            state.baseline = current;
            state.eventLoss = 0.0F;
            return;
        }
        float restored = Math.max(0.0F, state.baseline - allowedLoss);
        enderman.setHealth(restored);
        state.baseline = restored;
        state.eventLoss = 0.0F;
    }

    private static float maxDamage(EnderMan enderman) {
        return (float) (enderman.getMaxHealth() * Config.DEFENDER_DAMAGE_CAP_FRACTION.get());
    }

    private static double damageReduction(EnderMan enderman) {
        double maxHealth = enderman.getMaxHealth();
        double health = enderman.getHealth();
        double maxReduction = Config.DEFENDER_MAX_DAMAGE_REDUCTION.get();
        double threshold = Config.DEFENDER_REDUCTION_HEALTH_FRACTION.get();
        if (health >= maxHealth) {
            return 0.0D;
        }
        if (health <= maxHealth * threshold) {
            return maxReduction;
        }
        double span = maxHealth * (1.0D - threshold);
        if (span <= 0.0D) {
            return maxReduction;
        }
        double reduction = maxReduction * (maxHealth - health) / span;
        return Math.max(0.0D, Math.min(maxReduction, reduction));
    }

    private static boolean isExemptSource(DamageSource source) {
        return source.is(DamageTypes.GENERIC_KILL) || source.is(DamageTypes.FELL_OUT_OF_WORLD);
    }

    private static boolean isImmuneSource(DamageSource source) {
        return source.is(DamageTypeTags.IS_DROWNING)
                || source.is(DamageTypes.LAVA)
                || source.is(DamageTypeTags.IS_FREEZING)
                || source.is(DamageTypeTags.IS_FALL);
    }

    public static float clampSetHealthForMixin(LivingEntity entity, float newHealth) {
        if (!(entity instanceof EnderMan enderman) || entity.level() == null
                || entity.level().isClientSide) {
            return newHealth;
        }
        if (!(newHealth < enderman.getHealth()) || !strictSetHealthEnabled()) {
            return newHealth;
        }
        DefenderState state = ensureState(enderman);
        if (state == null || state.bypassGuard) {
            return newHealth;
        }
        float floor = Math.max(0.0F, enderman.getHealth() - maxDamage(enderman));
        return Math.max(newHealth, floor);
    }

    private static boolean strictSetHealthEnabled() {
        try {
            return Config.DEFENDER_STRICT_SET_HEALTH.get();
        } catch (RuntimeException exception) {
            return false;
        }
    }
}
