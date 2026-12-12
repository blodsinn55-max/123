package de.blodsinn.immortalsnail.ai;

import de.blodsinn.immortalsnail.ImmortalSnail;
import de.blodsinn.immortalsnail.mixin.SnailSurfaceAccess;
import net.minecraft.block.BlockState;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.passive.ArmadilloEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.RaycastContext;

import java.util.EnumSet;
import java.util.List;

public final class ImmortalSnailGoal extends Goal {
    private static final double TARGET_RANGE = 128.0;
    private static final int TARGET_REFRESH_INTERVAL_TICKS = 10;
    private static final double SURFACE_SPEED = 0.23;
    private static final double WAYPOINT_REACHED_DISTANCE = 0.32;
    private static final int REPATH_INTERVAL_TICKS = 12;
    private static final int STUCK_CHECK_INTERVAL_TICKS = 20;
    private static final int STUCK_TELEPORT_TICKS = 100;
    private static final int TELEPORT_COOLDOWN_TICKS = 100;
    private static final double TELEPORT_MIN_DISTANCE = 24.0;
    private static final double MAX_BREAK_DISTANCE = 2.6;
    private static final float MAX_BREAK_HARDNESS = 4.5F;
    private static final double KILL_HORIZONTAL_EXPANSION = 0.75;
    private static final double KILL_VERTICAL_EXPANSION = 0.65;

    private final ArmadilloEntity snail;
    private final SnailSurfacePathfinder pathfinder = new SnailSurfacePathfinder();

    private ServerPlayerEntity target;
    private int targetRefreshCooldown;
    private List<SnailSurfacePathfinder.SurfaceNode> path = List.of();
    private int pathIndex;
    private int repathCooldown;
    private int stuckCheckTicks;
    private int stuckTicks;
    private int teleportCooldown;
    private int blockBreakCooldown;
    private Vec3d lastStuckCheckPosition;

    public ImmortalSnailGoal(ArmadilloEntity snail) {
        this.snail = snail;
        setControls(EnumSet.of(Control.MOVE, Control.LOOK));
    }

    private boolean isOurSnail() {
        return snail.getCommandTags().contains(ImmortalSnail.SNAIL_TAG);
    }

    private SnailSurfaceAccess surfaceAccess() {
        return (SnailSurfaceAccess) snail;
    }

    private boolean isValidTarget(ServerPlayerEntity player) {
        return player.isAlive() && !player.isSpectator()
            && player.interactionManager.getGameMode() == GameMode.SURVIVAL;
    }

    private ServerPlayerEntity findNearestTarget(ServerWorld world) {
        ServerPlayerEntity nearest = null;
        double nearestDistanceSquared = TARGET_RANGE * TARGET_RANGE;
        for (ServerPlayerEntity player : world.getPlayers()) {
            if (!isValidTarget(player)) continue;
            double distance = snail.squaredDistanceTo(player);
            if (distance < nearestDistanceSquared) {
                nearestDistanceSquared = distance;
                nearest = player;
            }
        }
        return nearest;
    }

    @Override
    public boolean canStart() {
        if (!isOurSnail() || !(snail.getWorld() instanceof ServerWorld world)) return false;
        target = findNearestTarget(world);
        return target != null;
    }

    @Override
    public boolean shouldContinue() {
        return isOurSnail() && target != null && isValidTarget(target)
            && snail.squaredDistanceTo(target) <= TARGET_RANGE * TARGET_RANGE;
    }

    @Override
    public void start() {
        repathCooldown = 0;
        stuckCheckTicks = 0;
        stuckTicks = 0;
        targetRefreshCooldown = 0;
        teleportCooldown = 0;
        blockBreakCooldown = 0;
        lastStuckCheckPosition = snail.getPos();
        path = List.of();
        pathIndex = 0;
        snail.setNoGravity(true);
        snail.getNavigation().stop();
    }

    @Override
    public void stop() {
        target = null;
        path = List.of();
        snail.setNoGravity(false);
        snail.setVelocity(Vec3d.ZERO);
        snail.getNavigation().stop();
        surfaceAccess().immortalSnail$setSurfaceDirectionId(-1);
    }

    @Override
    public void tick() {
        if (!(snail.getWorld() instanceof ServerWorld world)) return;

        boolean targetNeedsRefresh = target == null
            || !isValidTarget(target)
            || snail.squaredDistanceTo(target) > TARGET_RANGE * TARGET_RANGE;

        if (targetNeedsRefresh || --targetRefreshCooldown <= 0) {
            ServerPlayerEntity nearest = findNearestTarget(world);
            if (nearest != target) {
                target = nearest;
                path = List.of();
                pathIndex = 0;
                repathCooldown = 0;
                stuckTicks = 0;
                stuckCheckTicks = 0;
                lastStuckCheckPosition = snail.getPos();
            }

            targetRefreshCooldown = TARGET_REFRESH_INTERVAL_TICKS;
            if (target == null) {
                snail.setVelocity(Vec3d.ZERO);
                return;
            }
        }

        snail.setNoGravity(true);
        if (teleportCooldown > 0) teleportCooldown--;
        if (blockBreakCooldown > 0) blockBreakCooldown--;

        if (snail.getBoundingBox()
            .expand(KILL_HORIZONTAL_EXPANSION, KILL_VERTICAL_EXPANSION, KILL_HORIZONTAL_EXPANSION)
            .intersects(target.getBoundingBox())) {
            target.kill();
            target = findNearestTarget(world);
            path = List.of();
            pathIndex = 0;
            repathCooldown = 0;
            targetRefreshCooldown = TARGET_REFRESH_INTERVAL_TICKS;
            stuckTicks = 0;
            stuckCheckTicks = 0;
            lastStuckCheckPosition = snail.getPos();
            if (target == null) snail.setVelocity(Vec3d.ZERO);
            return;
        }

        if (repathCooldown <= 0 || (!path.isEmpty() && pathIndex >= path.size())) {
            calculatePath(world);
            repathCooldown = REPATH_INTERVAL_TICKS;
        } else {
            repathCooldown--;
        }

        followSurfacePath();
        updateStuckDetection(world);
    }

    private void calculatePath(ServerWorld world) {
        Vec3d destination = target.getPos();
        Vec3d toward = destination.subtract(snail.getPos());
        if (toward.length() > 22.0) {
            destination = snail.getPos().add(toward.normalize().multiply(22.0));
        }

        List<SnailSurfacePathfinder.SurfaceNode> calculated =
            pathfinder.findPath(world, snail, snail.getPos(), destination);

        if (!calculated.isEmpty()) {
            path = calculated;
            // Do not skip the first node. The first node is the verified
            // connection between the snail's real position and the surface graph.
            pathIndex = 0;
        } else {
            path = List.of();
            pathIndex = 0;
            snail.setVelocity(Vec3d.ZERO);
            // Keep gravity disabled: dropping off a wall because one path
            // search failed would destroy the attachment state.
        }
    }

    private void followSurfacePath() {
        if (path.isEmpty() || pathIndex >= path.size()) {
            snail.setVelocity(Vec3d.ZERO);
            return;
        }

        Vec3d position = snail.getPos();
        while (pathIndex < path.size()) {
            SnailSurfacePathfinder.SurfaceNode node = path.get(pathIndex);
            Vec3d waypoint = pathfinder.getNodePosition(snail, node);
            if (position.squaredDistanceTo(waypoint)
                >= WAYPOINT_REACHED_DISTANCE * WAYPOINT_REACHED_DISTANCE) break;

            surfaceAccess().immortalSnail$setSurfaceDirectionId(node.supportDirection().getId());
            pathIndex++;
        }

        if (pathIndex >= path.size()) {
            snail.setVelocity(Vec3d.ZERO);
            return;
        }

        SnailSurfacePathfinder.SurfaceNode nextNode = path.get(pathIndex);

        // Update the synchronized surface orientation before moving along this
        // edge. Previously it changed only after reaching a waypoint, so the
        // rendered armadillo stayed upright during the entire wall transition.
        // The server remains authoritative; this value is only used by the
        // client renderer and climbing-state mixin.
        surfaceAccess().immortalSnail$setSurfaceDirectionId(
            nextNode.supportDirection().getId()
        );

        Vec3d waypoint = pathfinder.getNodePosition(snail, nextNode);
        Vec3d difference = waypoint.subtract(position);

        if (difference.lengthSquared() < 0.0001) {
            snail.setVelocity(Vec3d.ZERO);
            return;
        }

        Vec3d desired = difference.normalize().multiply(SURFACE_SPEED);
        if (Math.abs(desired.x) + Math.abs(desired.z) > 0.0001) {
            float yaw = (float) (MathHelper.atan2(desired.z, desired.x) * 57.2957763671875) - 90.0F;
            snail.setYaw(yaw);
            snail.setHeadYaw(yaw);
        }

        Vec3d smoothed = snail.getVelocity().multiply(0.42).add(desired.multiply(0.58));
        snail.setVelocity(smoothed);
        snail.velocityModified = true;
    }

    private void updateStuckDetection(ServerWorld world) {
        if (++stuckCheckTicks < STUCK_CHECK_INTERVAL_TICKS) return;
        double movedSquared = snail.getPos().squaredDistanceTo(lastStuckCheckPosition);
        boolean hasNextWaypoint = !path.isEmpty() && pathIndex < path.size();
        if (hasNextWaypoint && movedSquared < 0.16) stuckTicks += STUCK_CHECK_INTERVAL_TICKS;
        else stuckTicks = 0;

        lastStuckCheckPosition = snail.getPos();
        stuckCheckTicks = 0;

        if (stuckTicks >= STUCK_CHECK_INTERVAL_TICKS && blockBreakCooldown <= 0) {
            if (tryBreakBlockAhead(world)) {
                path = List.of();
                repathCooldown = 0;
                stuckTicks = 0;
            }
            blockBreakCooldown = STUCK_CHECK_INTERVAL_TICKS;
        }

        if (stuckTicks >= STUCK_TELEPORT_TICKS
            && snail.squaredDistanceTo(target) >= TELEPORT_MIN_DISTANCE * TELEPORT_MIN_DISTANCE
            && teleportCooldown <= 0 && tryTeleportNearTarget(world)) {
            path = List.of();
            repathCooldown = 0;
            stuckTicks = 0;
            teleportCooldown = TELEPORT_COOLDOWN_TICKS;
        }
    }

    private boolean tryTeleportNearTarget(ServerWorld world) {
        BlockPos targetPos = target.getBlockPos();
        double half = snail.getWidth() * 0.5;
        int[][] offsets = {
            {3, 0}, {-3, 0}, {0, 3}, {0, -3},
            {3, 2}, {3, -2}, {-3, 2}, {-3, -2},
            {2, 3}, {-2, 3}, {2, -3}, {-2, -3}
        };

        for (int dy = 1; dy >= -1; dy--) {
            for (int[] offset : offsets) {
                BlockPos feet = targetPos.add(offset[0], dy, offset[1]);
                if (!world.isChunkLoaded(feet.getX() >> 4, feet.getZ() >> 4)) continue;
                double x = feet.getX() + 0.5;
                double y = feet.getY();
                double z = feet.getZ() + 0.5;
                Box box = new Box(x - half, y, z - half,
                    x + half, y + snail.getHeight(), z + half);
                if (box.intersects(target.getBoundingBox()) || !world.isSpaceEmpty(snail, box)
                    || world.findSupportingBlockPos(snail, box).isEmpty()) continue;

                snail.getNavigation().stop();
                snail.requestTeleport(x, y, z);
                snail.setVelocity(Vec3d.ZERO);
                snail.setNoGravity(true);
                surfaceAccess().immortalSnail$setSurfaceDirectionId(0);
                return true;
            }
        }
        return false;
    }

    private boolean tryBreakBlockAhead(ServerWorld world) {
        Vec3d start = snail.getPos().add(0.0, snail.getHeight() * 0.55, 0.0);
        Vec3d end = target.getPos().add(0.0, target.getHeight() * 0.5, 0.0);
        BlockHitResult hit = world.raycast(new RaycastContext(start, end,
            RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, snail));
        if (hit.getType() != HitResult.Type.BLOCK) return false;
        BlockPos pos = hit.getBlockPos();
        if (snail.squaredDistanceTo(Vec3d.ofCenter(pos)) > MAX_BREAK_DISTANCE * MAX_BREAK_DISTANCE) return false;
        return isBreakable(world, pos) && world.breakBlock(pos, true, snail);
    }

    private boolean isBreakable(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (state.isAir() || !state.blocksMovement() || state.hasBlockEntity()
            || !state.getFluidState().isEmpty()) return false;
        float hardness = state.getHardness(world, pos);
        if (hardness < 0.0F || hardness > MAX_BREAK_HARDNESS) return false;
        String id = Registries.BLOCK.getId(state.getBlock()).getPath();
        return !id.contains("ore") && !id.contains("ancient_debris")
            && !id.contains("spawner") && !id.contains("command_block")
            && !id.contains("structure_block") && !id.contains("jigsaw")
            && !id.contains("end_portal") && !id.contains("end_gateway")
            && !id.contains("reinforced_deepslate")
            && !id.equals("bedrock") && !id.equals("barrier");
    }
}
