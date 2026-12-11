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
 * Server-side A* pathfinder over supported surfaces.
 *
 * A node represents an air cell and the face of the neighbouring block that
 * supports the snail. DOWN is a floor, UP is a ceiling, and the four
 * horizontal directions are walls.
 */
public final class SnailSurfacePathfinder {
    private static final int MAX_EXPANSIONS = 9000;
    private static final int SEARCH_HORIZONTAL_RADIUS = 28;
    private static final int SEARCH_VERTICAL_RADIUS = 20;
    private static final double MAX_CORNER_STEP = 1.45;

    public record SurfaceNode(BlockPos airBlock, Direction supportDirection) {
        public SurfaceNode {
            airBlock = airBlock.toImmutable();
        }
    }

    private record OpenNode(SurfaceNode node, double score) {}

    public List<Vec3d> findPath(ServerWorld world, Entity entity, Vec3d start, Vec3d destination) {
        BlockPos startBlock = BlockPos.ofFloored(start);
        Set<SurfaceNode> starts = findNearbyNodes(world, entity, startBlock, 2);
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
            costs.put(node, 0.0);
            open.add(new OpenNode(node, heuristic(node, goals)));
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

            for (SurfaceNode next : getNeighbours(world, entity, current, startBlock,
                validityCache, positionCache)) {
                if (closed.contains(next)) continue;
                double nextCost = costs.get(current) + movementCost(current, next, positionCache, entity);
                if (nextCost >= costs.getOrDefault(next, Double.POSITIVE_INFINITY)) continue;
                costs.put(next, nextCost);
                previous.put(next, current);
                open.add(new OpenNode(next, nextCost + heuristic(next, goals)));
            }
        }

        if (reached == null) return List.of();

        List<SurfaceNode> nodes = new ArrayList<>();
        for (SurfaceNode cursor = reached; cursor != null; cursor = previous.get(cursor)) {
            nodes.add(cursor);
        }
        Collections.reverse(nodes);

        List<Vec3d> points = new ArrayList<>(nodes.size());
        for (SurfaceNode node : nodes) points.add(position(entity, node, positionCache));
        return List.copyOf(points);
    }

    private Set<SurfaceNode> findNearbyNodes(ServerWorld world, Entity entity, BlockPos center, int radius) {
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
        List<SurfaceNode> result = new ArrayList<>(24);
        for (Direction move : Direction.values()) {
            BlockPos nextAir = current.airBlock().offset(move);
            if (!insideSearchArea(nextAir, start)) continue;
            if (!world.isChunkLoaded(nextAir.getX() >> 4, nextAir.getZ() >> 4)) continue;

            for (Direction support : Direction.values()) {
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
        Vec3d a = position(entity, from, positionCache);
        Vec3d b = position(entity, to, positionCache);
        double distance = a.distanceTo(b);
        if (distance > MAX_CORNER_STEP) return false;

        // A face change is only possible around a real block edge/corner.
        if (from.supportDirection() != to.supportDirection()) {
            BlockPos aSupport = from.airBlock().offset(from.supportDirection());
            BlockPos bSupport = to.airBlock().offset(to.supportDirection());
            int manhattan = Math.abs(aSupport.getX() - bSupport.getX())
                + Math.abs(aSupport.getY() - bSupport.getY())
                + Math.abs(aSupport.getZ() - bSupport.getZ());
            if (manhattan > 2) return false;
        }

        // Test the whole short transition, not just its endpoints. This stops
        // A* from cutting diagonally through a solid corner.
        int samples = Math.max(2, (int) Math.ceil(distance / 0.20));
        for (int i = 1; i < samples; i++) {
            double t = (double) i / samples;
            Vec3d sample = a.lerp(b, t);
            Box box = makeBox(entity, sample);
            BlockPos check = BlockPos.ofFloored(sample);
            if (!world.isChunkLoaded(check.getX() >> 4, check.getZ() >> 4)
                || !world.isSpaceEmpty(entity, box)) return false;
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
            if (!support.blocksMovement() || support.getCollisionShape(world, supportPos).isEmpty()) return false;
            return world.isSpaceEmpty(entity, makeBox(entity, position(entity, key, new HashMap<>())));
        });
    }

    private Vec3d position(Entity entity, SurfaceNode node, Map<SurfaceNode, Vec3d> cache) {
        return cache.computeIfAbsent(node, key -> {
            BlockPos air = key.airBlock();
            double halfWidth = entity.getWidth() * 0.5;
            double x = air.getX() + 0.5;
            double y = air.getY();
            double z = air.getZ() + 0.5;

            switch (key.supportDirection()) {
                case UP -> y = air.getY() + 1.0 - entity.getHeight();
                case WEST -> x = air.getX() + halfWidth;
                case EAST -> x = air.getX() + 1.0 - halfWidth;
                case NORTH -> z = air.getZ() + halfWidth;
                case SOUTH -> z = air.getZ() + 1.0 - halfWidth;
                case DOWN -> { }
            }
            return new Vec3d(x, y, z);
        });
    }

    private Box makeBox(Entity entity, Vec3d feet) {
        double half = entity.getWidth() * 0.5;
        return new Box(feet.x - half, feet.y, feet.z - half,
            feet.x + half, feet.y + entity.getHeight(), feet.z + half);
    }

    private boolean insideSearchArea(BlockPos pos, BlockPos start) {
        return Math.abs(pos.getX() - start.getX()) <= SEARCH_HORIZONTAL_RADIUS
            && Math.abs(pos.getZ() - start.getZ()) <= SEARCH_HORIZONTAL_RADIUS
            && Math.abs(pos.getY() - start.getY()) <= SEARCH_VERTICAL_RADIUS;
    }

    private double movementCost(
        SurfaceNode from,
        SurfaceNode to,
        Map<SurfaceNode, Vec3d> positions,
        Entity entity
    ) {
        double distance = position(entity, from, positions).distanceTo(position(entity, to, positions));
        return distance + (from.supportDirection() == to.supportDirection() ? 0.0 : 0.35);
    }

    private double heuristic(SurfaceNode node, Set<SurfaceNode> goals) {
        double best = Double.POSITIVE_INFINITY;
        for (SurfaceNode goal : goals) {
            double dx = Math.abs(node.airBlock().getX() - goal.airBlock().getX());
            double dy = Math.abs(node.airBlock().getY() - goal.airBlock().getY());
            double dz = Math.abs(node.airBlock().getZ() - goal.airBlock().getZ());
            best = Math.min(best, dx + dy + dz);
        }
        return best;
    }
}
