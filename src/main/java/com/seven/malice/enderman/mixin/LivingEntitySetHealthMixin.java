package com.seven.malice.enderman.mixin;

import com.seven.malice.enderman.DefenderManager;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(LivingEntity.class)
public abstract class LivingEntitySetHealthMixin {
    @ModifyVariable(method = "setHealth(F)V", at = @At("HEAD"), argsOnly = true)
    private float maliceenderman$clampSetHealth(float health) {
        return DefenderManager.clampSetHealthForMixin((LivingEntity) (Object) this, health);
    }
}
