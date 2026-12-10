package de.blodsinn.immortalsnail.mixin;

import de.blodsinn.immortalsnail.ImmortalSnail;
import de.blodsinn.immortalsnail.ai.ImmortalSnailGoal;
import net.minecraft.entity.ai.pathing.SpiderNavigation;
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

    @Inject(method = "tickNewAi", at = @At("HEAD"))
    private void immortalSnail$takeOverTaggedArmadilloAi(CallbackInfo ci) {
        MobEntity mob = (MobEntity) (Object) this;
        if (!(mob instanceof ArmadilloEntity armadillo)
            || !armadillo.getCommandTags().contains(ImmortalSnail.SNAIL_TAG)) {
            return;
        }

        MobEntityAccessor accessor = (MobEntityAccessor) this;

        accessor.immortalSnail$getGoalSelector()
            .clear(goal -> !(goal instanceof ImmortalSnailGoal));
        accessor.immortalSnail$getTargetSelector().clear(goal -> true);

        if (!(mob.getNavigation() instanceof SpiderNavigation)) {
            SpiderNavigation spiderNavigation = new SpiderNavigation(mob, mob.getWorld());
            spiderNavigation.setCanSwim(true);
            accessor.immortalSnail$setNavigation(spiderNavigation);
        }
    }
}
