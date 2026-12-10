package de.blodsinn.immortalsnail.mixin;

import net.minecraft.entity.ai.goal.GoalSelector;
import net.minecraft.entity.ai.pathing.EntityNavigation;
import net.minecraft.entity.mob.MobEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MobEntity.class)
public interface MobEntityAccessor {
    @Accessor("goalSelector")
    GoalSelector immortalSnail$getGoalSelector();

    @Accessor("targetSelector")
    GoalSelector immortalSnail$getTargetSelector();

    @Accessor("navigation")
    void immortalSnail$setNavigation(EntityNavigation navigation);
}
