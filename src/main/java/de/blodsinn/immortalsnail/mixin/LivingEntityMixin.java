package de.blodsinn.immortalsnail.mixin;

import de.blodsinn.immortalsnail.SnailSurfaceAccess;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.ArmadilloEntity;
import net.minecraft.util.math.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Inject(method = "isClimbing", at = @At("HEAD"), cancellable = true)
    private void immortalSnail$reportSurfaceClimbing(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ArmadilloEntity armadillo) {
            // Command tags are not a reliable client-side marker. The tracked
            // surface value is synchronized and is -1 for ordinary armadillos.
            int surfaceId = ((SnailSurfaceAccess) armadillo).immortalSnail$getSurfaceDirectionId();
            cir.setReturnValue(surfaceId >= 0 && surfaceId != Direction.DOWN.getId());
        }
    }
}
