package de.blodsinn.immortalsnail.mixin;

import de.blodsinn.immortalsnail.SnailSurfaceAccess;

import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.ArmadilloEntity;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.RotationAxis;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Rotates only tagged snail armadillos. This is a client-side visual transform;
 * collision and path decisions remain authoritative on the server.
 */
@Mixin(LivingEntityRenderer.class)
public abstract class ArmadilloRenderMixin {
    @Inject(method = "setupTransforms", at = @At("HEAD"))
    private void immortalSnail$alignModelToSurface(
        LivingEntity entity,
        MatrixStack matrices,
        float animationProgress,
        float bodyYaw,
        float tickDelta,
        float scale,
        CallbackInfo ci
    ) {
        if (!(entity instanceof ArmadilloEntity armadillo)) return;
        int surfaceId = ((SnailSurfaceAccess) armadillo).immortalSnail$getSurfaceDirectionId();
        if (surfaceId < 0) return;

        Direction supportDirection = Direction.byId(surfaceId);
        matrices.translate(0.0, armadillo.getHeight() * 0.5, 0.0);
        switch (supportDirection) {
            case WEST -> matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-90.0F));
            case EAST -> matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(90.0F));
            case NORTH -> matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90.0F));
            case SOUTH -> matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-90.0F));
            case UP -> matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(180.0F));
            case DOWN -> { }
        }
        matrices.translate(0.0, -armadillo.getHeight() * 0.5, 0.0);
    }
}
