package de.blodsinn.immortalsnail.ai;

import de.blodsinn.immortalsnail.ImmortalSnail;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.passive.ArmadilloEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;

import java.util.EnumSet;

public class ImmortalSnailGoal extends Goal {
    private static final double TARGET_RANGE = 64.0;
    private static final double CHASE_SPEED = 0.85;

    private final ArmadilloEntity snail;
    private ServerPlayerEntity target;
    private int pathUpdateCooldown;

    public ImmortalSnailGoal(ArmadilloEntity snail) {
        this.snail = snail;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    private boolean isOurSnail() {
        return snail.getCommandTags().contains(ImmortalSnail.SNAIL_TAG);
    }

    private boolean isValidTarget(ServerPlayerEntity player) {
        return player.isAlive()
            && !player.isSpectator()
            && player.interactionManager.getGameMode() == GameMode.SURVIVAL;
    }

    private ServerPlayerEntity findNearestSurvivalPlayer() {
        if (!(snail.getWorld() instanceof ServerWorld serverWorld)) {
            return null;
        }

        ServerPlayerEntity nearest = null;
        double nearestDistanceSquared = TARGET_RANGE * TARGET_RANGE;

        for (ServerPlayerEntity player : serverWorld.getPlayers()) {
            if (!isValidTarget(player)) {
                continue;
            }

            double distanceSquared = snail.squaredDistanceTo(player);
            if (distanceSquared <= nearestDistanceSquared) {
                nearestDistanceSquared = distanceSquared;
                nearest = player;
            }
        }

        return nearest;
    }

    @Override
    public boolean canStart() {
        if (!isOurSnail()) {
            return false;
        }

        target = findNearestSurvivalPlayer();
        return target != null;
    }

    @Override
    public boolean shouldContinue() {
        return isOurSnail()
            && target != null
            && isValidTarget(target)
            && snail.squaredDistanceTo(target) <= TARGET_RANGE * TARGET_RANGE;
    }

    @Override
    public void start() {
        pathUpdateCooldown = 0;
    }

    @Override
    public void stop() {
        target = null;
        snail.getNavigation().stop();
    }

    @Override
    public void tick() {
        if (target == null || !isValidTarget(target)) {
            return;
        }

        snail.getLookControl().lookAt(target, 30.0F, 30.0F);

        // A tagged snail sinks through water instead of remaining trapped at the surface.
        // Once it reaches the floor, normal ground movement takes over again.
        if (snail.isTouchingWater() && !snail.isOnGround()) {
            Vec3d velocity = snail.getVelocity();
            double sinkingVelocity = Math.max(-0.14, Math.min(velocity.y, -0.08));
            snail.setVelocity(velocity.x, sinkingVelocity, velocity.z);
        }

        if (--pathUpdateCooldown <= 0) {
            pathUpdateCooldown = 10;
            snail.getNavigation().startMovingTo(target, CHASE_SPEED);
        }

        if (snail.getBoundingBox().expand(0.15).intersects(target.getBoundingBox())) {
            target.kill();
            snail.discard();
        }
    }
}
