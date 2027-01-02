package com.seven.malice.enderman;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingBreatheEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.living.LivingHealEvent;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = MaliceEndermanMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DefenderEventHandler {
    private DefenderEventHandler() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingAttack(LivingAttackEvent event) {
        if (event.isCanceled() || event.getEntity().level().isClientSide) {
            return;
        }
        if (event.getEntity() instanceof EnderMan enderman
                && DefenderManager.onDefenderAttack(enderman, event.getSource())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingDamage(LivingDamageEvent event) {
        if (event.isCanceled() || event.getEntity().level().isClientSide) {
            return;
        }
        if (event.getEntity() instanceof EnderMan enderman) {
            DamageSource source = event.getSource();
            event.setAmount(DefenderManager.onDefenderDamaged(enderman, source, event.getAmount()));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.isCanceled() || event.getEntity().level().isClientSide) {
            return;
        }
        if (event.getEntity() instanceof EnderMan enderman
                && DefenderManager.onDefenderDeath(enderman, event.getSource())) {
            event.setCanceled(true);
            enderman.deathTime = 0;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingFall(LivingFallEvent event) {
        if (!event.getEntity().level().isClientSide
                && event.getEntity() instanceof EnderMan enderman
                && DefenderManager.isDefending(enderman)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingKnockBack(LivingKnockBackEvent event) {
        if (!event.getEntity().level().isClientSide
                && event.getEntity() instanceof EnderMan enderman
                && DefenderManager.isDefending(enderman)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingBreathe(LivingBreatheEvent event) {
        if (!event.getEntity().level().isClientSide
                && event.getEntity() instanceof EnderMan enderman
                && DefenderManager.isDefending(enderman)) {
            event.setCanBreathe(true);
            event.setCanRefillAir(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingHeal(LivingHealEvent event) {
        if (!event.getEntity().level().isClientSide
                && DefenderManager.isCurrentDefenderTarget(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onEffectApplicable(MobEffectEvent.Applicable event) {
        LivingEntity entity = event.getEntity();
        if (entity.level().isClientSide) {
            return;
        }
        if (entity instanceof EnderMan enderman && DefenderManager.isDefending(enderman)) {
            event.setResult(Event.Result.DENY);
            return;
        }
        if (DefenderManager.isCurrentDefenderTarget(entity)
                && event.getEffectInstance().getEffect().isBeneficial()) {
            event.setResult(Event.Result.DENY);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityTeleport(EntityTeleportEvent event) {
        if (event.getEntity().level() == null || event.getEntity().level().isClientSide) {
            return;
        }
        if (event.getEntity() instanceof LivingEntity living
                && DefenderManager.isCurrentDefenderTarget(living)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingChangeTarget(LivingChangeTargetEvent event) {
        if (!event.getEntity().level().isClientSide
                && DefenderManager.isCurrentDefenderTarget(event.getEntity())) {
            event.setCanceled(true);
        }
    }
}
