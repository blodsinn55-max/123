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
import net.minecraft.util.math.Box;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.RaycastContext;

import java.util.EnumSet;
import java.util.List;

public class ImmortalSnailGoal extends Goal {
    private static final double TARGET_RANGE = 128.0;
    private static final double CHASE_SPEED = 0.85;
    private static final double WATER_SPEED = 0.16;
    private static final double WALL_CLIMB_SPEED = 0.18;
    private static final double WALL_CLIMB_HORIZONTAL_SPEED = 0.08;
    private static final double KILL_HORIZONTAL_EXPANSION = 0.75;
    private static final double KILL_VERTICAL_EXPANSION = 0.65;
    private static final double MAX_BREAK_DISTANCE = 2.6;
    private static final float MAX_BREAK_HARDNESS = 4.5F;
    private static final int BLOCK_BREAK_INTERVAL = 20;
    private static final int STUCK_TICKS_BEFORE_BREAK = 20;
    private static final double MIN_STUCK_WINDOW_PROGRESS_SQUARED = 0.45 * 0.45;
    private static final double HORIZONTAL_PROGRESS_SQUARED = 0.0064;
    private static final double VERTICAL_CLIMB_PROGRESS = 0.12;

    private final ArmadilloEntity snail;
    private final ImmortalSnailPathfinder pathfinder;

    private ServerPlayerEntity target;
    private List<ImmortalSnailPathfinder.Waypoint> plannedPath = List.of();
    private int waypointIndex;
    private int planningCooldown;
    private int waterRepathCooldown;
    private int blockBreakCooldown;
    private int ticksWithoutProgress;
    private Vec3d lastProgressPosition;
    private Vec3d stuckWindowStartPosition;
    private int stuckWindowTicks;
    private BlockPos lastPlannedTarget;
    private boolean routeFailed;
    private boolean wallClimbing;
    private boolean waterExitMode;
    private Vec3d shoreExitTarget;
    private int climbingGraceTicks;

    public ImmortalSnailGoal(ArmadilloEntity snail) {
        this.snail = snail;
        this.pathfinder = new ImmortalSnailPathfinder(snail);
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
            && ((target != null && isValidTarget(target)
                    && snail.squaredDistanceTo(target) <= TARGET_RANGE * TARGET_RANGE)
                || climbingGraceTicks > 0);
    }

    @Override
    public void start() {
        plannedPath = List.of();
        waypointIndex = 0;
        planningCooldown = 0;
        waterRepathCooldown = 0;
        blockBreakCooldown = 0;
        ticksWithoutProgress = 0;
        lastProgressPosition = snail.getPos();
        stuckWindowStartPosition = snail.getPos();
        stuckWindowTicks = 0;
        lastPlannedTarget = null;
        routeFailed = false;
        wallClimbing = false;
        waterExitMode = false;
        shoreExitTarget = null;
        climbingGraceTicks = 0;
        snail.setNoGravity(false);
    }

    @Override
    public void stop() {
        target = null;
        plannedPath = List.of();
        snail.getNavigation().stop();
        snail.setSwimming(false);
        snail.setNoGravity(false);
        snail.setJumping(false);
        wallClimbing = false;
        waterExitMode = false;
        shoreExitTarget = null;
    }

    @Override
    public void tick() {
        if (target == null || !isValidTarget(target)) {
            maintainWallAttachmentWithoutTarget();
            return;
        }

        snail.getLookControl().lookAt(target, 30.0F, 30.0F);

        if (blockBreakCooldown > 0) {
            blockBreakCooldown--;
        }

        // Once the snail starts leaving water for a dry target, keep it in
        // shore-exit mode until it is fully on solid ground. This prevents the
        // 3D pathfinder from immediately selecting a submerged wall to climb.
        if (target.isTouchingWater()) {
            waterExitMode = false;
            shoreExitTarget = null;
        } else if (snail.isTouchingWater()) {
            waterExitMode = true;
        }

        if (waterExitMode && !target.isTouchingWater()) {
            if (!snail.isTouchingWater() && snail.isOnGround()) {
                waterExitMode = false;
                shoreExitTarget = null;
                snail.setSwimming(false);
                snail.setNoGravity(false);
                updatePlannedPath();
                followPlannedPathOrFallback();
                updateBlockedClimbBlockBreaking();
            } else {
                plannedPath = List.of();
                waypointIndex = 0;
                routeFailed = false;
                wallClimbing = false;
                snail.setNoGravity(false);
                snail.setSwimming(snail.isTouchingWater());
                snail.getNavigation().stop();

                if (shoreExitTarget == null || --waterRepathCooldown <= 0) {
                    shoreExitTarget = findNearestDryShorePosition((ServerWorld) snail.getWorld());
                    waterRepathCooldown = 10;
                }

                if (shoreExitTarget != null) {
                    swimTowardShore(shoreExitTarget);
                } else {
                    if (waterRepathCooldown <= 0) {
                        snail.getNavigation().startMovingTo(target, CHASE_SPEED);
                        waterRepathCooldown = 10;
                    }
                    followCurrentPathThroughWater();
                }
            }
        } else if (snail.isTouchingWater()) {
            plannedPath = List.of();
            waypointIndex = 0;
            routeFailed = false;
            wallClimbing = false;
            snail.setNoGravity(false);
            snail.setSwimming(true);

            if (--waterRepathCooldown <= 0) {
                snail.getNavigation().startMovingTo(target, CHASE_SPEED);
                waterRepathCooldown = 10;
            }
            followCurrentPathThroughWater();
        } else {
            snail.setSwimming(false);
            updatePlannedPath();
            followPlannedPathOrFallback();
            updateBlockedClimbBlockBreaking();
        }

        updateProgressTracking();

        if (snail.getBoundingBox()
            .expand(KILL_HORIZONTAL_EXPANSION, KILL_VERTICAL_EXPANSION, KILL_HORIZONTAL_EXPANSION)
            .intersects(target.getBoundingBox())) {
            target.kill();
            snail.discard();
        }
    }

    private void updatePlannedPath() {
        if (!(snail.getWorld() instanceof ServerWorld serverWorld)) {
            return;
        }

        if (planningCooldown > 0) {
            planningCooldown--;
        }

        BlockPos targetBlock = target.getBlockPos();
        boolean targetChangedBlock = lastPlannedTarget == null || !lastPlannedTarget.equals(targetBlock);
        boolean pathFinished = !plannedPath.isEmpty() && waypointIndex >= plannedPath.size();
        boolean shouldReplan = targetChangedBlock
            || (plannedPath.isEmpty() && planningCooldown <= 0)
            || (pathFinished && planningCooldown <= 0)
            || (ticksWithoutProgress >= STUCK_TICKS_BEFORE_BREAK && planningCooldown <= 0);

        if (!shouldReplan) {
            return;
        }

        plannedPath = pathfinder.findPath(serverWorld, target);
        lastPlannedTarget = targetBlock;
        waypointIndex = plannedPath.size() > 1 ? 1 : 0;
        routeFailed = plannedPath.isEmpty();

        int verticalDifference = Math.abs(target.getBlockY() - snail.getBlockY());
        planningCooldown = verticalDifference >= 4 ? 10 : 20;

        snail.getNavigation().stop();

        if (!routeFailed) {
            ticksWithoutProgress = 0;
        } else {
            // SpiderNavigation remains as a fallback if the custom search cannot
            // find a supported 3D route in the current terrain.
            snail.getNavigation().startMovingTo(target, CHASE_SPEED);
        }
    }

    private void followPlannedPathOrFallback() {
        if (routeFailed || plannedPath.isEmpty()) {
            followSpiderFallback();
            return;
        }

        while (waypointIndex < plannedPath.size()) {
            ImmortalSnailPathfinder.Waypoint waypoint = plannedPath.get(waypointIndex);
            Vec3d point = pathfinder.getWaypointPosition(waypoint);

            double dx = point.x - snail.getX();
            double dz = point.z - snail.getZ();
            double dy = point.y - snail.getY();

            if (dx * dx + dz * dz <= 0.0256 && Math.abs(dy) <= 0.20) {
                waypointIndex++;
            } else {
                break;
            }
        }

        if (waypointIndex >= plannedPath.size()) {
            return;
        }

        ImmortalSnailPathfinder.Waypoint waypoint = plannedPath.get(waypointIndex);
        Vec3d destination = pathfinder.getWaypointPosition(waypoint);

        double dx = destination.x - snail.getX();
        double dy = destination.y - snail.getY();
        double dz = destination.z - snail.getZ();
        double horizontalLength = Math.sqrt(dx * dx + dz * dz);

        boolean needsClimbing = waypoint.wallFace() != null || Math.abs(dy) > 0.25;

        if (needsClimbing) {
            wallClimbing = true;
            climbingGraceTicks = 30;
            snail.setNoGravity(true);
            snail.setJumping(false);
            // Cancel any previous ground MoveControl target so it cannot overwrite
            // the manually controlled wall/ledge velocity later in this tick.
            snail.getMoveControl().moveTo(destination.x, destination.y, destination.z, 0.0);

            double velocityX = 0.0;
            double velocityZ = 0.0;

            if (horizontalLength > 0.001) {
                velocityX = dx / horizontalLength * WALL_CLIMB_HORIZONTAL_SPEED;
                velocityZ = dz / horizontalLength * WALL_CLIMB_HORIZONTAL_SPEED;
            }

            double velocityY = 0.0;
            if (dy > 0.20) {
                velocityY = WALL_CLIMB_SPEED;
            } else if (dy < -0.20) {
                velocityY = -WALL_CLIMB_SPEED * 0.75;
            }

            snail.setVelocity(velocityX, velocityY, velocityZ);
        } else {
            wallClimbing = false;
            if (climbingGraceTicks > 0) {
                climbingGraceTicks--;
            }
            snail.setNoGravity(climbingGraceTicks > 0);
            snail.setJumping(false);
            snail.getMoveControl().moveTo(
                destination.x,
                destination.y,
                destination.z,
                CHASE_SPEED
            );
        }
    }

    private void followSpiderFallback() {
        Path path = snail.getNavigation().getCurrentPath();

        boolean pathNeedsHigherStep = path != null
            && !path.isFinished()
            && path.getNodePosition(snail).y > snail.getY() + 0.45;

        boolean targetIsHigher = target.getY() > snail.getY() + 0.45;
        boolean wallBlocksTarget = hasSolidBlockBetweenSnailAndTarget();

        wallClimbing = snail.horizontalCollision
            && (targetIsHigher || pathNeedsHigherStep || wallBlocksTarget);

        if (wallClimbing) {
            snail.setNoGravity(true);
            snail.setJumping(false);

            Vec3d horizontalTarget = path != null && !path.isFinished()
                ? path.getNodePosition(snail)
                : target.getPos();

            Vec3d direction = new Vec3d(
                horizontalTarget.x - snail.getX(),
                0.0,
                horizontalTarget.z - snail.getZ()
            );

            Vec3d horizontalVelocity = direction.lengthSquared() > 0.0001
                ? direction.normalize().multiply(WALL_CLIMB_HORIZONTAL_SPEED)
                : Vec3d.ZERO;

            snail.setVelocity(
                horizontalVelocity.x,
                WALL_CLIMB_SPEED,
                horizontalVelocity.z
            );
        } else {
            snail.setNoGravity(false);
            snail.setJumping(false);
        }
    }

    private void maintainWallAttachmentWithoutTarget() {
        if (snail.horizontalCollision) {
            climbingGraceTicks = 30;
            wallClimbing = true;
            snail.setNoGravity(true);
            snail.setJumping(false);
            snail.setVelocity(0.0, 0.0, 0.0);
        } else if (climbingGraceTicks > 0) {
            climbingGraceTicks--;
            wallClimbing = true;
            snail.setNoGravity(true);
            snail.setJumping(false);
            snail.setVelocity(0.0, 0.0, 0.0);
        } else {
            wallClimbing = false;
            snail.setNoGravity(false);
        }
    }


    /**
     * Watches movement over a whole interval while the snail is climbing or
     * colliding. Tiny repeated movements no longer reset the stuck timer:
     * only meaningful net movement over the interval counts as progress.
     */
    private void updateBlockedClimbBlockBreaking() {
        if (!(snail.getWorld() instanceof ServerWorld serverWorld)) {
            return;
        }

        boolean monitorForObstruction = routeFailed
            || wallClimbing
            || snail.horizontalCollision
            || snail.verticalCollision;

        if (!monitorForObstruction) {
            stuckWindowTicks = 0;
            stuckWindowStartPosition = snail.getPos();
            return;
        }

        if (stuckWindowStartPosition == null) {
            stuckWindowStartPosition = snail.getPos();
        }

        stuckWindowTicks++;
        if (stuckWindowTicks < STUCK_TICKS_BEFORE_BREAK) {
            return;
        }

        double netMovementSquared = snail.getPos()
            .subtract(stuckWindowStartPosition)
            .lengthSquared();

        if (netMovementSquared < MIN_STUCK_WINDOW_PROGRESS_SQUARED
            && blockBreakCooldown <= 0) {

            boolean removedBlock = tryBreakBlockDirectlyAhead(serverWorld);
            blockBreakCooldown = BLOCK_BREAK_INTERVAL;

            if (removedBlock) {
                ticksWithoutProgress = 0;
                lastProgressPosition = snail.getPos();
                plannedPath = List.of();
                waypointIndex = 0;
                planningCooldown = 0;
                routeFailed = false;
            }
        }

        stuckWindowStartPosition = snail.getPos();
        stuckWindowTicks = 0;
    }

    private void updateProgressTracking() {
        Vec3d current = snail.getPos();
        if (lastProgressPosition == null) {
            lastProgressPosition = current;
            ticksWithoutProgress = 0;
            return;
        }

        double horizontalDistanceSquared = new Vec3d(
            current.x - lastProgressPosition.x,
            0.0,
            current.z - lastProgressPosition.z
        ).lengthSquared();

        boolean horizontalProgress = horizontalDistanceSquared >= HORIZONTAL_PROGRESS_SQUARED;
        boolean verticalClimbProgress = wallClimbing
            && Math.abs(current.y - lastProgressPosition.y) >= VERTICAL_CLIMB_PROGRESS;

        if (horizontalProgress || verticalClimbProgress) {
            lastProgressPosition = current;
            ticksWithoutProgress = 0;
        } else {
            ticksWithoutProgress++;
        }
    }

    private boolean hasSolidBlockBetweenSnailAndTarget() {
        Vec3d start = snail.getPos().add(0.0, snail.getHeight() * 0.55, 0.0);
        Vec3d end = target.getPos().add(0.0, target.getHeight() * 0.5, 0.0);

        BlockHitResult hit = snail.getWorld().raycast(new RaycastContext(
            start,
            end,
            RaycastContext.ShapeType.COLLIDER,
            RaycastContext.FluidHandling.NONE,
            snail
        ));

        return hit.getType() == HitResult.Type.BLOCK;
    }

    /**
     * Finds the closest dry, supported position around the snail. This gives
     * the swimmer a concrete shoreline destination instead of asking the
     * ground navigator to route through the water.
     */
    private Vec3d findNearestDryShorePosition(ServerWorld world) {
        BlockPos origin = snail.getBlockPos();
        double halfWidth = snail.getWidth() * 0.5;
        Vec3d best = null;
        double bestDistanceSquared = Double.POSITIVE_INFINITY;

        int radius = 12;
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                if (x * x + z * z > radius * radius) {
                    continue;
                }

                for (int y = -2; y <= 2; y++) {
                    BlockPos feetPos = origin.add(x, y, z);
                    if (!world.isChunkLoaded(feetPos.getX() >> 4, feetPos.getZ() >> 4)) {
                        continue;
                    }

                    if (!world.getBlockState(feetPos).getFluidState().isEmpty()
                        || !isAdjacentToWater(world, feetPos)) {
                        continue;
                    }

                    double centerX = feetPos.getX() + 0.5;
                    double centerZ = feetPos.getZ() + 0.5;
                    Box candidateBox = new Box(
                        centerX - halfWidth, feetPos.getY(), centerZ - halfWidth,
                        centerX + halfWidth, feetPos.getY() + snail.getHeight(),
                        centerZ + halfWidth
                    );

                    if (!world.isSpaceEmpty(snail, candidateBox)
                        || world.findSupportingBlockPos(snail, candidateBox).isEmpty()) {
                        continue;
                    }

                    Vec3d candidate = new Vec3d(centerX, feetPos.getY(), centerZ);
                    double distanceSquared = candidate.squaredDistanceTo(snail.getPos());
                    if (distanceSquared < bestDistanceSquared) {
                        bestDistanceSquared = distanceSquared;
                        best = candidate;
                    }
                }
            }
        }

        return best;
    }

    private boolean isAdjacentToWater(ServerWorld world, BlockPos feetPos) {
        BlockPos[] positions = {
            feetPos.north(), feetPos.south(), feetPos.east(), feetPos.west(),
            feetPos.down().north(), feetPos.down().south(),
            feetPos.down().east(), feetPos.down().west()
        };

        for (BlockPos pos : positions) {
            if (!world.getBlockState(pos).getFluidState().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private void swimTowardShore(Vec3d shore) {
        Vec3d horizontal = new Vec3d(
            shore.x - snail.getX(),
            0.0,
            shore.z - snail.getZ()
        );

        Vec3d horizontalVelocity = horizontal.lengthSquared() > 0.0001
            ? horizontal.normalize().multiply(WATER_SPEED)
            : Vec3d.ZERO;

        double verticalDifference = shore.y - snail.getY();
        double verticalVelocity = Math.max(-0.08, Math.min(0.12, verticalDifference * 0.08));

        // A small upward bias helps the snail reach the water surface instead
        // of swimming horizontally against the edge of the shore.
        if (snail.getEyeY() < shore.y + snail.getHeight() * 0.5) {
            verticalVelocity = Math.max(verticalVelocity, 0.04);
        }

        snail.setVelocity(horizontalVelocity.x, verticalVelocity, horizontalVelocity.z);
    }

    private void followCurrentPathThroughWater() {
        Path path = snail.getNavigation().getCurrentPath();

        if (path == null || path.isFinished()) {
            return;
        }

        Vec3d pathNode = path.getNodePosition(snail);
        Vec3d snailCenter = snail.getPos().add(0.0, snail.getHeight() * 0.5, 0.0);
        Vec3d direction = pathNode.add(0.0, snail.getHeight() * 0.5, 0.0).subtract(snailCenter);

        if (direction.lengthSquared() > 0.0001) {
            snail.setVelocity(direction.normalize().multiply(WATER_SPEED));
        }
    }

    private boolean tryBreakBlockDirectlyAhead(ServerWorld world) {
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
            return false;
        }

        BlockPos hitPos = hit.getBlockPos();

        if (snail.squaredDistanceTo(Vec3d.ofCenter(hitPos)) > MAX_BREAK_DISTANCE * MAX_BREAK_DISTANCE) {
            return false;
        }

        return isBreakable(world, hitPos) && world.breakBlock(hitPos, true, snail);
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
