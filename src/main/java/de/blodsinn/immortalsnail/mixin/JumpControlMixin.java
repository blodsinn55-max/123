package de.blodsinn.immortalsnail.mixin;

import de.blodsinn.immortalsnail.ImmortalSnail;
import net.minecraft.entity.ai.control.JumpControl;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.ArmadilloEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(JumpControl.class)
public abstract class JumpControlMixin {
    @Shadow @Final private MobEntity entity;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void immortalSnail$disableTaggedSnailJumps(CallbackInfo ci) {
        if (entity instanceof ArmadilloEntity armadillo
            && armadillo.getCommandTags().contains(ImmortalSnail.SNAIL_TAG)) {
            armadillo.setJumping(false);
            ci.cancel();
        }
    }
}
