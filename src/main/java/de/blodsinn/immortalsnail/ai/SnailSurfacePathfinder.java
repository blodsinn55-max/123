package de.blodsinn.immortalsnail.ai;

import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * A* over real block surfaces. Each node describes the air cell occupied by
 * the snail and the direction from that cell towards its supporting block.
 *
 * DOWN = floor, UP = ceiling, horizontal directions = walls.
 */
public final class SnailSurfacePathfinder {
    private static final int MAX_EXPANSIONS = 6000;
    private static final int SEARCH_HORIZONTAL_RADIUS = 24;
    private static final int SEARCH_VERTICAL_RADIUS = 18;
    private static final double MAX_START_DISTANCE = 1.05;
    private static final double MAX_EDGE_LENGTH = 1.55;

    public record SurfaceNode(BlockPos airBlock, Direction supportDirection) {
        public SurfaceNode {
            airBlock = airBlock.toImmutable();
        }
    }

    private record OpenNode(SurfaceNode node, double score) {}

    public List<SurfaceNode> findPath(
        ServerWorld world,
        Entity entity,
        Vec3d start,
        Vec3d destination
    ) {
        BlockPos startBlock = BlockPos.ofFloored(start);
        Set<SurfaceNode> starts = findStartNodes(world, entity, start);
        Set<SurfaceNode> goals = findNearbyNodes(world, entity, BlockPos.ofFloored(destination), 3);
        if (starts.isEmpty() || goals.isEmpty()) return List.of();

        Set<SurfaceNode> goalSet = new HashSet<>(goals);
        PriorityQueue<OpenNode> open = new PriorityQueue<>(Comparator.comparingDouble(OpenNode::score));
        Map<SurfaceNode, Double> costs = new HashMap<>();
        Map<SurfaceNode, SurfaceNode> previous = new HashMap<>();
        Set<SurfaceNode> closed = new HashSet<>();
        Map<SurfaceNode, Boolean> validityCache = new HashMap<>();
        Map<SurfaceNode, Vec3d> positionCache = new HashMap<>();

        for (SurfaceNode node : starts) {
            double initialCost = start.distanceTo(getNodePosition(entity, node));
            costs.put(node, initialCost);
            open.add(new OpenNode(node, initialCost + heuristic(node, goals)));
        }

        SurfaceNode reached = null;
        int expanded = 0;
        while (!open.isEmpty() && expanded < MAX_EXPANSIONS) {
            SurfaceNode current = open.poll().node();
            if (!closed.add(current)) continue;
            if (goalSet.contains(current)) {
                reached = current;
                break;
            }
            expanded++;

            for (SurfaceNode next : getNeighbours(
                world, entity, current, startBlock, validityCache, positionCache
            )) {
                if (closed.contains(next)) continue;
                double nextCost = costs.get(current)
                    + movementCost(current, next, entity, positionCache);
                if (nextCost >= costs.getOrDefault(next, Double.POSITIVE_INFINITY)) continue;
                costs.put(next, nextCost);
                previous.put(next, current);
                open.add(new OpenNode(next, nextCost + heuristic(next, goals)));
            }
        }

        if (reached == null) return List.of();

        List<SurfaceNode> result = new ArrayList<>();
        for (SurfaceNode cursor = reached; cursor != null; cursor = previous.get(cursor)) {
            result.add(cursor);
        }
        Collections.reverse(result);
        return List.copyOf(result);
    }

    public Vec3d getNodePosition(Entity entity, SurfaceNode node) {
        BlockPos air = node.airBlock();
        double halfWidth = entity.getWidth() * 0.5;
        double x = air.getX() + 0.5;
        double y = air.getY();
        double z = air.getZ() + 0.5;

        switch (node.supportDirection()) {
            case UP -> y = air.getY() + 1.0 - entity.getHeight();
            case WEST -> x = air.getX() + halfWidth;
            case EAST -> x = air.getX() + 1.0 - halfWidth;
            case NORTH -> z = air.getZ() + halfWidth;
            case SOUTH -> z = air.getZ() + 1.0 - halfWidth;
            case DOWN -> { }
        }
        return new Vec3d(x, y, z);
    }

    private Set<SurfaceNode> findStartNodes(ServerWorld world, Entity entity, Vec3d start) {
        Set<SurfaceNode> result = new HashSet<>();
        BlockPos center = BlockPos.ofFloored(start);
        Map<SurfaceNode, Boolean> cache = new HashMap<>();

        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos air = center.add(dx, dy, dz);
                    for (Direction support : Direction.values()) {
                        SurfaceNode node = new SurfaceNode(air, support);
                        if (!isValidNode(world, entity, node, cache)) continue;
                        Vec3d nodePos = getNodePosition(entity, node);
                        if (start.distanceTo(nodePos) > MAX_START_DISTANCE) continue;
                        if (!isTransitionClear(world, entity, start, nodePos)) continue;
                        result.add(node);
                    }
                }
            }
        }
        return result;
    }

    private Set<SurfaceNode> findNearbyNodes(
        ServerWorld world,
        Entity entity,
        BlockPos center,
        int radius
    ) {
        Set<SurfaceNode> result = new HashSet<>();
        Map<SurfaceNode, Boolean> cache = new HashMap<>();
        for (int dy = -radius; dy <= radius; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dy * dy + dz * dz > radius * radius + 1) continue;
                    BlockPos air = center.add(dx, dy, dz);
                    for (Direction support : Direction.values()) {
                        SurfaceNode node = new SurfaceNode(air, support);
                        if (isValidNode(world, entity, node, cache)) result.add(node);
                    }
                }
            }
        }
        return result;
    }

    private List<SurfaceNode> getNeighbours(
        ServerWorld world,
        Entity entity,
        SurfaceNode current,
        BlockPos start,
        Map<SurfaceNode, Boolean> validityCache,
        Map<SurfaceNode, Vec3d> positionCache
    ) {
        List<SurfaceNode> result = new ArrayList<>(42);

        // A floor/wall/ceiling transition happens at the same air cell.
        // The previous implementation never considered these edges, so a
        // normal floor-to-wall corner was often unreachable.
        for (Direction support : Direction.values()) {
            if (support == current.supportDirection()
                || support == current.supportDirection().getOpposite()) continue;
            SurfaceNode turned = new SurfaceNode(current.airBlock(), support);
            if (isValidNode(world, entity, turned, validityCache)
                && isConnected(world, entity, current, turned, positionCache)) {
                result.add(turned);
            }
        }

        // Move one air cell in any of the six directions while staying on,
        // or turning onto, a supported surface.
        for (Direction move : Direction.values()) {
            BlockPos nextAir = current.airBlock().offset(move);
            if (!insideSearchArea(nextAir, start)) continue;
            if (!world.isChunkLoaded(nextAir.getX() >> 4, nextAir.getZ() >> 4)) continue;

            for (Direction support : Direction.values()) {
                if (support == current.supportDirection().getOpposite()) continue;
                SurfaceNode next = new SurfaceNode(nextAir, support);
                if (!isValidNode(world, entity, next, validityCache)) continue;
                if (isConnected(world, entity, current, next, positionCache)) result.add(next);
            }
        }
        return result;
    }

    private boolean isConnected(
        ServerWorld world,
        Entity entity,
        SurfaceNode from,
        SurfaceNode to,
        Map<SurfaceNode, Vec3d> positionCache
    ) {
        if (from.supportDirection().getOpposite() == to.supportDirection()) return false;

        Vec3d a = positionCache.computeIfAbsent(from, n -> getNodePosition(entity, n));
        Vec3d b = positionCache.computeIfAbsent(to, n -> getNodePosition(entity, n));
        double distance = a.distanceTo(b);
        if (distance > MAX_EDGE_LENGTH) return false;

        if (from.supportDirection() != to.supportDirection()) {
            BlockPos aSupport = from.airBlock().offset(from.supportDirection());
            BlockPos bSupport = to.airBlock().offset(to.supportDirection());
            int dx = Math.abs(aSupport.getX() - bSupport.getX());
            int dy = Math.abs(aSupport.getY() - bSupport.getY());
            int dz = Math.abs(aSupport.getZ() - bSupport.getZ());
            if (dx > 1 || dy > 1 || dz > 1 || dx + dy + dz > 2) return false;
        }

        return isTransitionClear(world, entity, a, b);
    }

    private boolean isTransitionClear(ServerWorld world, Entity entity, Vec3d from, Vec3d to) {
        double distance = from.distanceTo(to);
        int samples = Math.max(2, (int) Math.ceil(distance / 0.15));
        for (int i = 1; i < samples; i++) {
            Vec3d sample = from.lerp(to, (double) i / samples);
            BlockPos check = BlockPos.ofFloored(sample);
            if (!world.isChunkLoaded(check.getX() >> 4, check.getZ() >> 4)
                || !world.isSpaceEmpty(entity, makeBox(entity, sample))) return false;
        }
        return true;
    }

    private boolean isValidNode(
        ServerWorld world,
        Entity entity,
        SurfaceNode node,
        Map<SurfaceNode, Boolean> cache
    ) {
        return cache.computeIfAbsent(node, key -> {
            BlockPos supportPos = key.airBlock().offset(key.supportDirection());
            if (!world.isChunkLoaded(supportPos.getX() >> 4, supportPos.getZ() >> 4)) return false;

            BlockState support = world.getBlockState(supportPos);
            Direction contactedFace = key.supportDirection().getOpposite();
            if (!support.isSolidSurface(world, supportPos, entity, contactedFace)) return false;

            Vec3d position = getNodePosition(entity, key);
            return world.isSpaceEmpty(entity, makeBox(entity, position));
        });
    }

    private Box makeBox(Entity entity, Vec3d feet) {
        double half = entity.getWidth() * 0.5;
        return new Box(
            feet.x - half, feet.y, feet.z - half,
            feet.x + half, feet.y + entity.getHeight(), feet.z + half
        );
    }

    private boolean insideSearchArea(BlockPos pos, BlockPos start) {
        return Math.abs(pos.getX() - start.getX()) <= SEARCH_HORIZONTAL_RADIUS
            && Math.abs(pos.getZ() - start.getZ()) <= SEARCH_HORIZONTAL_RADIUS
            && Math.abs(pos.getY() - start.getY()) <= SEARCH_VERTICAL_RADIUS;
    }

    private double movementCost(
        SurfaceNode from,
        SurfaceNode to,
        Entity entity,
        Map<SurfaceNode, Vec3d> positions
    ) {
        Vec3d a = positions.computeIfAbsent(from, n -> getNodePosition(entity, n));
        Vec3d b = positions.computeIfAbsent(to, n -> getNodePosition(entity, n));
        double distance = a.distanceTo(b);
        return distance + (from.supportDirection() == to.supportDirection() ? 0.0 : 0.18);
    }

    private double heuristic(SurfaceNode node, Set<SurfaceNode> goals) {
        double best = Double.POSITIVE_INFINITY;
        for (SurfaceNode goal : goals) {
            double dx = node.airBlock().getX() - goal.airBlock().getX();
            double dy = node.airBlock().getY() - goal.airBlock().getY();
            double dz = node.airBlock().getZ() - goal.airBlock().getZ();
            best = Math.min(best, Math.sqrt(dx * dx + dy * dy + dz * dz));
        }
        return best;
    }
}
