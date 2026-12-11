package de.blodsinn.immortalsnail.mixin;

import de.blodsinn.immortalsnail.ai.ImmortalSnailGoal;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.ArmadilloEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ArmadilloEntity inherits its goal initialization from MobEntity in 1.21.1.
 * Injecting into ArmadilloEntity.initGoals therefore fails because that
 * method is not declared on the subclass. Hook the declaring superclass and
 * only add our goal to armadillos.
 */
@Mixin(MobEntity.class)
public abstract class ArmadilloEntityMixin {
    @Inject(method = "initGoals", at = @At("TAIL"))
    private void immortalSnail$addChaseGoal(CallbackInfo ci) {
        MobEntity mob = (MobEntity) (Object) this;
        if (!(mob instanceof ArmadilloEntity armadillo)) {
            return;
        }

        ((MobEntityAccessor) mob).immortalSnail$getGoalSelector()
            .add(1, new ImmortalSnailGoal(armadillo));
    }
}
