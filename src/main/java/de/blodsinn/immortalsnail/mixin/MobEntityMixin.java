package de.blodsinn.immortalsnail.mixin;

import de.blodsinn.immortalsnail.ai.ImmortalSnailGoal;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.ArmadilloEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MobEntity.class)
public abstract class MobEntityMixin {
    @Inject(method = "initGoals", at = @At("TAIL"))
    private void immortalSnail$addChaseGoal(CallbackInfo ci) {
        if ((Object) this instanceof ArmadilloEntity armadillo) {
            ((MobEntityAccessor) this).immortalSnail$getGoalSelector()
                .add(0, new ImmortalSnailGoal(armadillo));
        }
    }
}
