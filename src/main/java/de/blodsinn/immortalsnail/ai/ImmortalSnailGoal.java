package de.blodsinn.immortalsnail.ai;

import de.blodsinn.immortalsnail.ImmortalSnail;
import net.minecraft.block.BlockState;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.passive.ArmadilloEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.RaycastContext;

import java.util.EnumSet;

public class ImmortalSnailGoal extends Goal {
    private static final double TARGET_RANGE = 64.0;
    private static final double CHASE_SPEED = 0.85;
    private static final double WATER_SPEED = 0.16;
    private static final double MAX_BREAK_DISTANCE = 2.6;
    private static final float MAX_BREAK_HARDNESS = 4.5F;
    private static final int REPATH_INTERVAL = 10;
    private static final int BLOCK_BREAK_INTERVAL = 30;

    private final ArmadilloEntity snail;
    private ServerPlayerEntity target;
    private int repathCooldown;
    private int blockBreakCooldown;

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
        repathCooldown = 0;
        blockBreakCooldown = 0;
    }

    @Override
    public void stop() {
        target = null;
        snail.getNavigation().stop();
        snail.setSwimming(false);
        snail.setNoGravity(false);
    }

    @Override
    public void tick() {
        if (target == null || !isValidTarget(target)) {
            return;
        }

        snail.getLookControl().lookAt(target, 30.0F, 30.0F);

        if (blockBreakCooldown > 0) {
            blockBreakCooldown--;
        }

        // Armadillos do not swim toward targets reliably with their default ground movement.
        // In water, steer their velocity directly toward the player and disable gravity.
        if (snail.isTouchingWater()) {
            snail.getNavigation().stop();
            snail.setSwimming(true);
            snail.setNoGravity(true);

            Vec3d snailCenter = snail.getPos().add(0.0, snail.getHeight() * 0.5, 0.0);
            Vec3d targetCenter = target.getPos().add(0.0, target.getHeight() * 0.5, 0.0);
            Vec3d direction = targetCenter.subtract(snailCenter);

            if (direction.lengthSquared() > 0.0001) {
                snail.setVelocity(direction.normalize().multiply(WATER_SPEED));
            }
        } else {
            snail.setSwimming(false);
            snail.setNoGravity(false);

            if (--repathCooldown <= 0) {
                repathCooldown = REPATH_INTERVAL;
                updatePathOrBreakObstacle();
            }
        }

        if (snail.getBoundingBox().expand(0.15).intersects(target.getBoundingBox())) {
            target.kill();
            snail.discard();
        }
    }

    private void updatePathOrBreakObstacle() {
        if (target == null || !(snail.getWorld() instanceof ServerWorld serverWorld)) {
            return;
        }

        Path path = snail.getNavigation().findPathTo(target, 0);
        boolean reachesTarget = path != null && path.reachesTarget();

        if (path != null) {
            snail.getNavigation().startMovingAlong(path, CHASE_SPEED);
        } else {
            snail.getNavigation().stop();
        }

        if (!reachesTarget && blockBreakCooldown <= 0) {
            tryBreakBlockAhead(serverWorld);
            blockBreakCooldown = BLOCK_BREAK_INTERVAL;
        }
    }

    private void tryBreakBlockAhead(ServerWorld world) {
        Vec3d start = snail.getPos().add(0.0, Math.max(0.15, snail.getHeight() * 0.55), 0.0);
        Vec3d end = target.getPos().add(0.0, target.getHeight() * 0.5, 0.0);

        BlockHitResult hit = world.raycast(new RaycastContext(
            start,
            end,
            RaycastContext.ShapeType.COLLIDER,
            RaycastContext.FluidHandling.NONE,
            snail
        ));

        if (hit.getType() == HitResult.Type.BLOCK) {
            BlockPos hitPos = hit.getBlockPos();
            if (snail.squaredDistanceTo(Vec3d.ofCenter(hitPos)) <= MAX_BREAK_DISTANCE * MAX_BREAK_DISTANCE
                && isBreakable(world, hitPos)
                && world.breakBlock(hitPos, true, snail)) {
                return;
            }
        }

        // If the direct ray misses a low or offset obstacle, inspect a short strip
        // directly in front of the snail. Only one block is removed per cooldown.
        Vec3d horizontal = new Vec3d(
            target.getX() - snail.getX(),
            0.0,
            target.getZ() - snail.getZ()
        );

        if (horizontal.lengthSquared() < 0.0001) {
            return;
        }

        horizontal = horizontal.normalize();

        for (double distance = 0.75; distance <= MAX_BREAK_DISTANCE; distance += 0.5) {
            for (int height = 0; height <= 1; height++) {
                BlockPos candidate = BlockPos.ofFloored(
                    snail.getX() + horizontal.x * distance,
                    snail.getY() + height,
                    snail.getZ() + horizontal.z * distance
                );

                if (isBreakable(world, candidate) && world.breakBlock(candidate, true, snail)) {
                    return;
                }
            }
        }
    }

    private boolean isBreakable(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);

        if (state.isAir()
            || !state.blocksMovement()
            || state.hasBlockEntity()
            || !state.getFluidState().isEmpty()) {
            return false;
        }

        float hardness = state.getHardness(world, pos);
        if (hardness < 0.0F || hardness > MAX_BREAK_HARDNESS) {
            return false;
        }

        String blockId = Registries.BLOCK.getId(state.getBlock()).getPath();
        return !blockId.contains("ore")
            && !blockId.contains("ancient_debris")
            && !blockId.contains("spawner")
            && !blockId.contains("command_block")
            && !blockId.contains("structure_block")
            && !blockId.contains("jigsaw")
            && !blockId.contains("end_portal")
            && !blockId.contains("end_gateway")
            && !blockId.contains("reinforced_deepslate")
            && !blockId.equals("bedrock")
            && !blockId.equals("barrier");
    }
}
