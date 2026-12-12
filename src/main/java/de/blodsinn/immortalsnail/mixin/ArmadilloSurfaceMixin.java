package de.blodsinn.immortalsnail.mixin;

import de.blodsinn.immortalsnail.SnailSurfaceAccess;

import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.passive.ArmadilloEntity;
import net.minecraft.util.math.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ArmadilloEntity.class)
public abstract class ArmadilloSurfaceMixin implements SnailSurfaceAccess {
    @Unique
    private static final TrackedData<Integer> IMMORTAL_SNAIL_SURFACE =
        DataTracker.registerData(ArmadilloEntity.class, TrackedDataHandlerRegistry.INTEGER);

    @Inject(method = "initDataTracker", at = @At("TAIL"))
    private void immortalSnail$registerSurfaceData(DataTracker.Builder builder, CallbackInfo ci) {
        builder.add(IMMORTAL_SNAIL_SURFACE, -1);
    }

    @Override
    public int immortalSnail$getSurfaceDirectionId() {
        return ((ArmadilloEntity) (Object) this).getDataTracker().get(IMMORTAL_SNAIL_SURFACE);
    }

    @Override
    public void immortalSnail$setSurfaceDirectionId(int directionId) {
        ArmadilloEntity armadillo = (ArmadilloEntity) (Object) this;
        int safeId = directionId < 0 || directionId >= Direction.values().length ? -1 : directionId;
        if (armadillo.getDataTracker().get(IMMORTAL_SNAIL_SURFACE) != safeId) {
            armadillo.getDataTracker().set(IMMORTAL_SNAIL_SURFACE, safeId);
        }
    }
}
