package de.blodsinn.immortalsnail.mixin;

import de.blodsinn.immortalsnail.ImmortalSnail;
import de.blodsinn.immortalsnail.ai.ImmortalSnailGoal;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.brain.Brain;
import net.minecraft.entity.passive.ArmadilloEntity;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Brain.class)
public abstract class BrainMixin {
    @Inject(
        method = "tick(Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/entity/LivingEntity;)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private void immortalSnail$disableVanillaArmadilloBrain(
        ServerWorld world,
        LivingEntity entity,
        CallbackInfo ci
    ) {
        if (entity instanceof ArmadilloEntity armadillo
            && armadillo.getCommandTags().contains(ImmortalSnail.SNAIL_TAG)) {

            MobEntityAccessor accessor = (MobEntityAccessor) armadillo;

            // Keep only our chase goal. Clear both vanilla goal queues so the
            // armadillo's normal wandering, panic and other movement AI cannot fight it.
            accessor.immortalSnail$getGoalSelector()
                .clear(goal -> !(goal instanceof ImmortalSnailGoal));
            accessor.immortalSnail$getTargetSelector().clear(goal -> true);

            // The tagged snail is driven exclusively by ImmortalSnailGoal.
            ci.cancel();
        }
    }
}
