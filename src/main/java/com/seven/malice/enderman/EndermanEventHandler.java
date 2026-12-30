package com.seven.malice.enderman;

import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = MaliceEndermanMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class EndermanEventHandler {
    private EndermanEventHandler() {
    }

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        if (event.getEntity() instanceof EnderMan enderman && !enderman.level().isClientSide) {
            EndermanManager.tick(enderman);
        }
    }

    @SubscribeEvent
    public static void onMount(EntityMountEvent event) {
        if (!event.isMounting() || !(event.getEntityMounting() instanceof EnderMan)) {
            return;
        }
        Object mounted = event.getEntityBeingMounted();
        if (mounted instanceof Boat || mounted instanceof AbstractMinecart) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        EndermanManager.clearAll();
    }
}
