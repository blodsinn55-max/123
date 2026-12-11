package de.blodsinn.immortalsnail.ai;

import de.blodsinn.immortalsnail.ImmortalSnail;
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
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.RaycastContext;

import java.util.EnumSet;

public final class ImmortalSnailGoal extends Goal {
    private static final double TARGET_RANGE = 128.0;
    private static final double CHASE_SPEED = 1.05;
    private static final double LUNGE_MIN_DISTANCE = 2.2;
    private static final double LUNGE_MAX_DISTANCE = 5.0;
    private static final double LUNGE_HORIZONTAL_SPEED = 0.62;
    private static final double LUNGE_UPWARD_SPEED = 0.28;
    private static final int LUNGE_COOLDOWN_TICKS = 32;
    private static final int REPATH_INTERVAL_TICKS = 10;
    private static final int STUCK_CHECK_INTERVAL_TICKS = 20;
    private static final int STUCK_TELEPORT_TICKS = 100;
    private static final int TELEPORT_COOLDOWN_TICKS = 100;
    private static final double TELEPORT_MIN_DISTANCE = 24.0;
    private static final double MAX_BREAK_DISTANCE = 2.6;
    private static final float MAX_BREAK_HARDNESS = 4.5F;
    private static final double KILL_HORIZONTAL_EXPANSION = 0.75;
    private static final double KILL_VERTICAL_EXPANSION = 0.65;

    private final ArmadilloEntity snail;

    private ServerPlayerEntity target;
    private int repathCooldown;
    private int lungeCooldown;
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

    private boolean isValidTarget(ServerPlayerEntity player) {
        return player.isAlive()
            && !player.isSpectator()
            && player.interactionManager.getGameMode() == GameMode.SURVIVAL;
    }

    private ServerPlayerEntity findNearestTarget(ServerWorld world) {
        ServerPlayerEntity nearest = null;
        double nearestDistanceSquared = TARGET_RANGE * TARGET_RANGE;

        for (ServerPlayerEntity player : world.getPlayers()) {
            if (!isValidTarget(player)) {
                continue;
            }

            double distanceSquared = snail.squaredDistanceTo(player);
            if (distanceSquared < nearestDistanceSquared) {
                nearestDistanceSquared = distanceSquared;
                nearest = player;
            }
        }

        return nearest;
    }

    @Override
    public boolean canStart() {
        if (!isOurSnail() || !(snail.getWorld() instanceof ServerWorld world)) {
            return false;
        }

        target = findNearestTarget(world);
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
        lungeCooldown = 0;
        stuckCheckTicks = 0;
        stuckTicks = 0;
        teleportCooldown = 0;
        blockBreakCooldown = 0;
        lastStuckCheckPosition = snail.getPos();
        snail.setNoGravity(false);
    }

    @Override
    public void stop() {
        target = null;
        snail.getNavigation().stop();
        snail.setNoGravity(false);
        snail.setSwimming(false);
    }

    @Override
    public void tick() {
        if (!(snail.getWorld() instanceof ServerWorld world)) {
            return;
        }

        if (target == null || !isValidTarget(target)
            || snail.squaredDistanceTo(target) > TARGET_RANGE * TARGET_RANGE) {
            target = findNearestTarget(world);
            if (target == null) {
                snail.getNavigation().stop();
                return;
            }
            repathCooldown = 0;
        }

        snail.getLookControl().lookAt(target, 30.0F, 30.0F);

        if (lungeCooldown > 0) lungeCooldown--;
        if (teleportCooldown > 0) teleportCooldown--;
        if (blockBreakCooldown > 0) blockBreakCooldown--;

        double distanceSquared = snail.squaredDistanceTo(target);

        // Contact remains the actual capture condition. The lunge only helps
        // the snail close the final few blocks instead of replacing navigation.
        if (snail.getBoundingBox()
            .expand(KILL_HORIZONTAL_EXPANSION, KILL_VERTICAL_EXPANSION, KILL_HORIZONTAL_EXPANSION)
            .intersects(target.getBoundingBox())) {
            target.kill();
            snail.discard();
            return;
        }

        if (distanceSquared >= LUNGE_MIN_DISTANCE * LUNGE_MIN_DISTANCE
            && distanceSquared <= LUNGE_MAX_DISTANCE * LUNGE_MAX_DISTANCE
            && lungeCooldown <= 0
            && hasLineOfSight(world)) {
            performLunge();
        }

        if (repathCooldown <= 0) {
            snail.getNavigation().startMovingTo(target, CHASE_SPEED);
            repathCooldown = REPATH_INTERVAL_TICKS;
        } else {
            repathCooldown--;
        }

        updateStuckDetection(world, distanceSquared);
    }

    private boolean hasLineOfSight(ServerWorld world) {
        Vec3d start = snail.getPos().add(0.0, snail.getHeight() * 0.55, 0.0);
        Vec3d end = target.getPos().add(0.0, target.getHeight() * 0.5, 0.0);

        BlockHitResult hit = world.raycast(new RaycastContext(
            start,
            end,
            RaycastContext.ShapeType.COLLIDER,
            RaycastContext.FluidHandling.NONE,
            snail
        ));

        return hit.getType() == HitResult.Type.MISS;
    }

    private void performLunge() {
        Vec3d direction = target.getPos().subtract(snail.getPos());
        Vec3d horizontal = new Vec3d(direction.x, 0.0, direction.z);

        if (horizontal.lengthSquared() < 0.0001) {
            return;
        }

        horizontal = horizontal.normalize();
        snail.getNavigation().stop();
        snail.setVelocity(
            horizontal.x * LUNGE_HORIZONTAL_SPEED,
            Math.max(snail.getVelocity().y, LUNGE_UPWARD_SPEED),
            horizontal.z * LUNGE_HORIZONTAL_SPEED
        );
        lungeCooldown = LUNGE_COOLDOWN_TICKS;
    }

    private void updateStuckDetection(ServerWorld world, double distanceSquared) {
        stuckCheckTicks++;

        if (stuckCheckTicks < STUCK_CHECK_INTERVAL_TICKS) {
            return;
        }

        double movedSquared = snail.getPos().squaredDistanceTo(lastStuckCheckPosition);
        boolean tryingToMove = !snail.getNavigation().isIdle()
            || distanceSquared > 9.0;

        if (tryingToMove && movedSquared < 0.16) {
            stuckTicks += STUCK_CHECK_INTERVAL_TICKS;
        } else {
            stuckTicks = 0;
        }

        lastStuckCheckPosition = snail.getPos();
        stuckCheckTicks = 0;

        if (stuckTicks >= STUCK_CHECK_INTERVAL_TICKS && blockBreakCooldown <= 0) {
            if (tryBreakBlockAhead(world)) {
                stuckTicks = 0;
                repathCooldown = 0;
            }
            blockBreakCooldown = STUCK_CHECK_INTERVAL_TICKS;
        }

        if (stuckTicks >= STUCK_TELEPORT_TICKS
            && distanceSquared >= TELEPORT_MIN_DISTANCE * TELEPORT_MIN_DISTANCE
            && teleportCooldown <= 0
            && tryTeleportNearTarget(world)) {
            stuckTicks = 0;
            repathCooldown = 0;
            teleportCooldown = TELEPORT_COOLDOWN_TICKS;
        }
    }

    private boolean tryTeleportNearTarget(ServerWorld world) {
        BlockPos targetPos = target.getBlockPos();
        double halfWidth = snail.getWidth() * 0.5;

        // Search only a small ring around the player. Never teleport into the
        // player's collision box, inside a block, or into an unloaded chunk.
        int[][] offsets = {
            {3, 0}, {-3, 0}, {0, 3}, {0, -3},
            {3, 2}, {3, -2}, {-3, 2}, {-3, -2},
            {2, 3}, {-2, 3}, {2, -3}, {-2, -3}
        };

        for (int dy = 1; dy >= -1; dy--) {
            for (int[] offset : offsets) {
                BlockPos feet = targetPos.add(offset[0], dy, offset[1]);

                if (!world.isChunkLoaded(feet.getX() >> 4, feet.getZ() >> 4)) {
                    continue;
                }

                double x = feet.getX() + 0.5;
                double y = feet.getY();
                double z = feet.getZ() + 0.5;

                Box candidate = new Box(
                    x - halfWidth, y, z - halfWidth,
                    x + halfWidth, y + snail.getHeight(), z + halfWidth
                );

                if (candidate.intersects(target.getBoundingBox())
                    || !world.isSpaceEmpty(snail, candidate)
                    || world.findSupportingBlockPos(snail, candidate).isEmpty()) {
                    continue;
                }

                snail.getNavigation().stop();
                snail.requestTeleport(x, y, z);
                snail.setVelocity(Vec3d.ZERO);
                return true;
            }
        }

        return false;
    }

    private boolean tryBreakBlockAhead(ServerWorld world) {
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

        BlockPos pos = hit.getBlockPos();
        if (snail.squaredDistanceTo(Vec3d.ofCenter(pos))
            > MAX_BREAK_DISTANCE * MAX_BREAK_DISTANCE) {
            return false;
        }

        return isBreakable(world, pos) && world.breakBlock(pos, true, snail);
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

        String id = Registries.BLOCK.getId(state.getBlock()).getPath();
        return !id.contains("ore")
            && !id.contains("ancient_debris")
            && !id.contains("spawner")
            && !id.contains("command_block")
            && !id.contains("structure_block")
            && !id.contains("jigsaw")
            && !id.contains("end_portal")
            && !id.contains("end_gateway")
            && !id.contains("reinforced_deepslate")
            && !id.equals("bedrock")
            && !id.equals("barrier");
    }
}
