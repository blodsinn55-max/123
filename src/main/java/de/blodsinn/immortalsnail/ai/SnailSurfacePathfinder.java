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

public final class SnailSurfacePathfinder {
    private static final int MAX_EXPANSIONS = 7000;
    private static final int SEARCH_HORIZONTAL_RADIUS = 26;
    private static final int SEARCH_VERTICAL_RADIUS = 14;

    public record SurfaceNode(BlockPos airBlock, Direction supportDirection) {
        public SurfaceNode {
            airBlock = airBlock.toImmutable();
        }
    }

    private record OpenNode(SurfaceNode node, double score) {}

    public List<Vec3d> findPath(ServerWorld world, Entity entity, Vec3d start, Vec3d destination) {
        Map<SurfaceNode, Boolean> validityCache = new HashMap<>();
        Set<SurfaceNode> starts = findNearbyNodes(world, entity, BlockPos.ofFloored(start), 2, validityCache);
        Set<SurfaceNode> goals = findNearbyNodes(world, entity, BlockPos.ofFloored(destination), 3, validityCache);

        if (starts.isEmpty() || goals.isEmpty()) {
            return List.of();
        }

        Set<SurfaceNode> goalSet = new HashSet<>(goals);
        PriorityQueue<OpenNode> open = new PriorityQueue<>(Comparator.comparingDouble(OpenNode::score));
        Map<SurfaceNode, Double> cost = new HashMap<>();
        Map<SurfaceNode, SurfaceNode> previous = new HashMap<>();
        Set<SurfaceNode> closed = new HashSet<>();

        for (SurfaceNode startNode : starts) {
            cost.put(startNode, 0.0);
            open.add(new OpenNode(startNode, heuristic(startNode, goals)));
        }

        SurfaceNode reached = null;
        int expanded = 0;

        while (!open.isEmpty() && expanded < MAX_EXPANSIONS) {
            SurfaceNode current = open.poll().node();
            if (!closed.add(current)) {
                continue;
            }

            if (goalSet.contains(current)) {
                reached = current;
                break;
            }

            expanded++;
            for (SurfaceNode next : getNeighbours(world, entity, current, validityCache)) {
                if (closed.contains(next) || !insideSearchArea(next.airBlock(), BlockPos.ofFloored(start))) {
                    continue;
                }

                double nextCost = cost.get(current) + movementCost(current, next);
                if (nextCost >= cost.getOrDefault(next, Double.POSITIVE_INFINITY)) {
                    continue;
                }

                cost.put(next, nextCost);
                previous.put(next, current);
                open.add(new OpenNode(next, nextCost + heuristic(next, goals)));
            }
        }

        if (reached == null) {
            return List.of();
        }

        List<SurfaceNode> nodes = new ArrayList<>();
        SurfaceNode cursor = reached;
        nodes.add(cursor);
        while (previous.containsKey(cursor)) {
            cursor = previous.get(cursor);
            nodes.add(cursor);
        }
        Collections.reverse(nodes);

        List<Vec3d> points = new ArrayList<>(nodes.size());
        for (SurfaceNode node : nodes) {
            points.add(surfacePosition(entity, node));
        }
        return points;
    }

    private Set<SurfaceNode> findNearbyNodes(ServerWorld world, Entity entity, BlockPos center, int radius, Map<SurfaceNode, Boolean> validityCache) {
        Set<SurfaceNode> result = new HashSet<>();

        for (int dy = -radius; dy <= radius; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dy * dy + dz * dz > radius * radius + 1) {
                        continue;
                    }

                    BlockPos air = center.add(dx, dy, dz);
                    if (!world.isChunkLoaded(air.getX() >> 4, air.getZ() >> 4)) {
                        continue;
                    }

                    for (Direction support : Direction.values()) {
                        SurfaceNode node = new SurfaceNode(air, support);
                        if (isValidNodeCached(world, entity, node, validityCache)) {
                            result.add(node);
                        }
                    }
                }
            }
        }

        return result;
    }

    private List<SurfaceNode> getNeighbours(ServerWorld world, Entity entity, SurfaceNode current, Map<SurfaceNode, Boolean> validityCache) {
        List<SurfaceNode> result = new ArrayList<>(18);

        // A node can change face while staying in the same air block at a corner.
        for (Direction support : Direction.values()) {
            if (support != current.supportDirection()) {
                SurfaceNode turn = new SurfaceNode(current.airBlock(), support);
                if (isValidNode(world, entity, turn)) {
                    result.add(turn);
                }
            }
        }

        // Move one block in any of the six directions, then attach to any
        // solid face of the new air cell. This creates a true 3D surface graph.
        for (Direction move : Direction.values()) {
            BlockPos nextAir = current.airBlock().offset(move);
            if (!world.isChunkLoaded(nextAir.getX() >> 4, nextAir.getZ() >> 4)) {
                continue;
            }

            for (Direction support : Direction.values()) {
                SurfaceNode next = new SurfaceNode(nextAir, support);
                if (isValidNode(world, entity, next)) {
                    result.add(next);
                }
            }
        }

        return result;
    }

    private boolean isValidNodeCached(ServerWorld world, Entity entity, SurfaceNode node, Map<SurfaceNode, Boolean> cache) {
        return cache.computeIfAbsent(node, key -> isValidNode(world, entity, key));
    }

    private boolean isValidNode(ServerWorld world, Entity entity, SurfaceNode node) {
        BlockPos supportPos = node.airBlock().offset(node.supportDirection());
        BlockState supportState = world.getBlockState(supportPos);

        if (!supportState.blocksMovement()
            || supportState.getCollisionShape(world, supportPos).isEmpty()) {
            return false;
        }

        Vec3d position = surfacePosition(entity, node);
        Box box = makeBox(entity, position);

        return world.isSpaceEmpty(entity, box);
    }

    private Vec3d surfacePosition(Entity entity, SurfaceNode node) {
        BlockPos air = node.airBlock();
        double halfWidth = entity.getWidth() * 0.5;
        double x = air.getX() + 0.5;
        double y = air.getY();
        double z = air.getZ() + 0.5;

        switch (node.supportDirection()) {
            case DOWN -> { /* floor: feet stay at the bottom of the air cell */ }
            case UP -> y = air.getY() + 1.0 - entity.getHeight();
            case WEST -> x = air.getX() + halfWidth;
            case EAST -> x = air.getX() + 1.0 - halfWidth;
            case NORTH -> z = air.getZ() + halfWidth;
            case SOUTH -> z = air.getZ() + 1.0 - halfWidth;
        }

        return new Vec3d(x, y, z);
    }

    private Box makeBox(Entity entity, Vec3d feetPosition) {
        double halfWidth = entity.getWidth() * 0.5;
        return new Box(
            feetPosition.x - halfWidth,
            feetPosition.y,
            feetPosition.z - halfWidth,
            feetPosition.x + halfWidth,
            feetPosition.y + entity.getHeight(),
            feetPosition.z + halfWidth
        );
    }

    private boolean insideSearchArea(BlockPos pos, BlockPos start) {
        return Math.abs(pos.getX() - start.getX()) <= SEARCH_HORIZONTAL_RADIUS
            && Math.abs(pos.getZ() - start.getZ()) <= SEARCH_HORIZONTAL_RADIUS
            && Math.abs(pos.getY() - start.getY()) <= SEARCH_VERTICAL_RADIUS;
    }

    private double movementCost(SurfaceNode from, SurfaceNode to) {
        double distance = Math.sqrt(from.airBlock().getSquaredDistance(to.airBlock()));
        return distance + (from.supportDirection() == to.supportDirection() ? 0.0 : 0.45);
    }

    private double heuristic(SurfaceNode node, Set<SurfaceNode> goals) {
        double best = Double.POSITIVE_INFINITY;
        for (SurfaceNode goal : goals) {
            double distance = Math.abs(node.airBlock().getX() - goal.airBlock().getX())
                + Math.abs(node.airBlock().getY() - goal.airBlock().getY())
                + Math.abs(node.airBlock().getZ() - goal.airBlock().getZ());
            if (node.supportDirection() != goal.supportDirection()) {
                distance += 0.25;
            }
            best = Math.min(best, distance);
        }
        return best;
    }
}
