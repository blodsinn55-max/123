package de.blodsinn.immortalsnail.ai;

import de.blodsinn.immortalsnail.ImmortalSnail;
import net.minecraft.block.BlockState;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.entity.passive.ArmadilloEntity;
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
    private static final double KILL_HORIZONTAL_EXPANSION = 0.75;
    private static final double KILL_VERTICAL_EXPANSION = 0.65;
    private static final double MAX_BREAK_DISTANCE = 2.6;
    private static final float MAX_BREAK_HARDNESS = 4.5F;
    private static final int REPATH_INTERVAL = 10;
    private static final int BLOCK_BREAK_INTERVAL = 30;
    private static final int STUCK_TICKS_BEFORE_BREAK = 100;
    private static final double PROGRESS_DISTANCE_SQUARED = 0.04;

    private final ArmadilloEntity snail;
    private ServerPlayerEntity target;
    private int repathCooldown;
    private int blockBreakCooldown;
    private int ticksWithoutProgress;
    private Vec3d lastProgressPosition;

    public ImmortalSnailGoal(ArmadilloEntity snail) {
        this.snail = snail;
        this.setControls(EnumSet.of(Control.MOVE, Control.LOOK));

        // Let the vanilla path navigator plan routes through water as well.
        this.snail.getNavigation().setCanSwim(true);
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
        ticksWithoutProgress = 0;
        lastProgressPosition = snail.getPos();
    }

    @Override
    public void stop() {
        target = null;
        snail.getNavigation().stop();
        snail.setSwimming(false);
    }

    @Override
    public void tick() {
        if (target == null || !isValidTarget(target)) {
            return;
        }

        snail.getLookControl().lookAt(target, 30.0F, 30.0F);
        updateProgressTracking();

        if (blockBreakCooldown > 0) {
            blockBreakCooldown--;
        }

        if (--repathCooldown <= 0) {
            repathCooldown = REPATH_INTERVAL;
            updatePathOrBreakObstacle();
        }

        if (snail.isTouchingWater()) {
            snail.setSwimming(true);
            followCurrentPathThroughWater();
        } else {
            snail.setSwimming(false);
        }

        // Reaching the same block as the player is not enough: use a generous
        // collision check so the snail keeps closing the final small gap.
        if (snail.getBoundingBox()
            .expand(KILL_HORIZONTAL_EXPANSION, KILL_VERTICAL_EXPANSION, KILL_HORIZONTAL_EXPANSION)
            .intersects(target.getBoundingBox())) {
            target.kill();
            snail.discard();
        }
    }

    private void updateProgressTracking() {
        Vec3d currentPosition = snail.getPos();

        if (lastProgressPosition == null
            || currentPosition.squaredDistanceTo(lastProgressPosition) >= PROGRESS_DISTANCE_SQUARED) {
            lastProgressPosition = currentPosition;
            ticksWithoutProgress = 0;
        } else {
            ticksWithoutProgress++;
        }
    }

    private void updatePathOrBreakObstacle() {
        if (target == null || !(snail.getWorld() instanceof ServerWorld serverWorld)) {
            return;
        }

        Path path = snail.getNavigation().findPathTo(target, 0);

        // A partial path is still a usable path. Follow it instead of breaking
        // blocks merely because the pathfinder has not reached the final target yet.
        if (path != null) {
            snail.getNavigation().startMovingAlong(path, CHASE_SPEED);
            return;
        }

        snail.getNavigation().stop();

        // Only consider breaking a block after the snail has genuinely made
        // no progress for a while and the pathfinder returns no path at all.
        if (ticksWithoutProgress >= STUCK_TICKS_BEFORE_BREAK && blockBreakCooldown <= 0) {
            tryBreakBlockDirectlyAhead(serverWorld);
            blockBreakCooldown = BLOCK_BREAK_INTERVAL;
            ticksWithoutProgress = 0;
            lastProgressPosition = snail.getPos();
        }
    }

    private void followCurrentPathThroughWater() {
        Path path = snail.getNavigation().getCurrentPath();

        if (path == null || path.isFinished()) {
            return;
        }

        // Follow the current vanilla path node, not the player position.
        // The small velocity assist keeps the existing swimming speed while
        // respecting corners and detours selected by pathfinding.
        Vec3d pathNode = path.getNodePosition(snail);
        Vec3d snailCenter = snail.getPos().add(0.0, snail.getHeight() * 0.5, 0.0);
        Vec3d direction = pathNode.add(0.0, snail.getHeight() * 0.5, 0.0).subtract(snailCenter);

        if (direction.lengthSquared() > 0.0001) {
            Vec3d waterVelocity = direction.normalize().multiply(WATER_SPEED);
            snail.setVelocity(waterVelocity);
        }
    }

    private void tryBreakBlockDirectlyAhead(ServerWorld world) {
        Vec3d start = snail.getPos().add(0.0, snail.getHeight() * 0.55, 0.0);
        Vec3d end = target.getPos().add(0.0, target.getHeight() * 0.5, 0.0);

        BlockHitResult hit = world.raycast(new RaycastContext(
            start,
            end,
            RaycastContext.ShapeType.COLLIDER,
            RaycastContext.FluidHandling.NONE,
            snail
        ));

        if (hit.getType() != HitResult.Type.BLOCK) {
            return;
        }

        BlockPos hitPos = hit.getBlockPos();

        // Never clear blocks that are not immediately in the snail's way.
        if (snail.squaredDistanceTo(Vec3d.ofCenter(hitPos)) > MAX_BREAK_DISTANCE * MAX_BREAK_DISTANCE) {
            return;
        }

        if (isBreakable(world, hitPos)) {
            world.breakBlock(hitPos, true, snail);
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
