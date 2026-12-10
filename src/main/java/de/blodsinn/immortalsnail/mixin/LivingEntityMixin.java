package de.blodsinn.immortalsnail.mixin;

import de.blodsinn.immortalsnail.ImmortalSnail;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.ArmadilloEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Inject(method = "isClimbing", at = @At("HEAD"), cancellable = true)
    private void immortalSnail$reportWallClimbing(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ArmadilloEntity armadillo
            && armadillo.getCommandTags().contains(ImmortalSnail.SNAIL_TAG)) {
            cir.setReturnValue(armadillo.horizontalCollision);
        }
    }
}
