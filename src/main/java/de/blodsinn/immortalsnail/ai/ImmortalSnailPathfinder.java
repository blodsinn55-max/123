package de.blodsinn.immortalsnail.ai;

import net.minecraft.block.BlockState;
import net.minecraft.entity.passive.ArmadilloEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * A small 3D A* pathfinder for the tagged snail.
 *
 * A waypoint is either a normal supported ground position (wallFace == null)
 * or a position attached to one of the four horizontal wall faces.
 */
public final class ImmortalSnailPathfinder {
    private static final Direction[] HORIZONTAL_DIRECTIONS = {
        Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };

    private static final int HORIZONTAL_MARGIN = 16;
    private static final int VERTICAL_MARGIN = 32;
    private static final int MAX_VISITED_NODES = 30000;

    private static final double KILL_HORIZONTAL_EXPANSION = 0.75;
    private static final double KILL_VERTICAL_EXPANSION = 0.65;

    private final ArmadilloEntity snail;

    public ImmortalSnailPathfinder(ArmadilloEntity snail) {
        this.snail = snail;
    }

    public record Waypoint(BlockPos pos, Direction wallFace) {
    }

    private record OpenNode(Waypoint waypoint, double cost, double estimatedTotal) {
    }

    private record Bounds(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        boolean contains(BlockPos pos) {
            return pos.getX() >= minX && pos.getX() <= maxX
                && pos.getY() >= minY && pos.getY() <= maxY
                && pos.getZ() >= minZ && pos.getZ() <= maxZ;
        }
    }

    public List<Waypoint> findPath(ServerWorld world, PlayerEntity target) {
        // Prefer ordinary ground and connected-wall paths. Detached-platform
        // climbs are attempted only if the normal search cannot find a route.
        List<Waypoint> normalPath = findPath(world, target, false);
        if (!normalPath.isEmpty()) return normalPath;
        return findPath(world, target, true);
    }

    private List<Waypoint> findPath(
        ServerWorld world,
        PlayerEntity target,
        boolean allowFloatingPlatformFallback
    ) {
        BlockPos start = snail.getBlockPos();
        BlockPos targetPos = target.getBlockPos();

        Bounds bounds = new Bounds(
            Math.min(start.getX(), targetPos.getX()) - HORIZONTAL_MARGIN,
            Math.max(start.getX(), targetPos.getX()) + HORIZONTAL_MARGIN,
            Math.max(world.getBottomY(), Math.min(start.getY(), targetPos.getY()) - VERTICAL_MARGIN),
            Math.min(world.getTopY() - 1, Math.max(start.getY(), targetPos.getY()) + VERTICAL_MARGIN),
            Math.min(start.getZ(), targetPos.getZ()) - HORIZONTAL_MARGIN,
            Math.max(start.getZ(), targetPos.getZ()) + HORIZONTAL_MARGIN
        );

        Map<BlockPos, List<Waypoint>> stateCache = new HashMap<>();
        Map<Waypoint, Double> costs = new HashMap<>();
        Map<Waypoint, Waypoint> cameFrom = new HashMap<>();

        PriorityQueue<OpenNode> open = new PriorityQueue<>(
            Comparator.comparingDouble(OpenNode::estimatedTotal)
                .thenComparingDouble(OpenNode::cost)
        );

        List<Waypoint> startStates = getStatesAt(world, start, stateCache);
        if (startStates.isEmpty()) {
            // The mob may be falling or just leaving a wall. Allow the search to
            // begin at its current position and connect to the next valid surface.
            startStates = List.of(new Waypoint(start, null));
        }

        for (Waypoint startState : startStates) {
            costs.put(startState, 0.0);
            open.add(new OpenNode(startState, 0.0, heuristic(startState, target)));
        }

        Box targetArea = target.getBoundingBox().expand(
            KILL_HORIZONTAL_EXPANSION,
            KILL_VERTICAL_EXPANSION,
            KILL_HORIZONTAL_EXPANSION
        );

        int visited = 0;
        Waypoint found = null;

        while (!open.isEmpty() && visited < MAX_VISITED_NODES) {
            OpenNode currentEntry = open.poll();
            Waypoint current = currentEntry.waypoint();

            double bestKnownCost = costs.getOrDefault(current, Double.POSITIVE_INFINITY);
            if (currentEntry.cost() > bestKnownCost + 0.0001) {
                continue;
            }

            visited++;

            if (boxFor(current).intersects(targetArea)) {
                found = current;
                break;
            }

            for (OpenNode neighbor : getNeighbors(
                world, current, target, bounds, stateCache, allowFloatingPlatformFallback
            )) {
                Waypoint next = neighbor.waypoint();
                double nextCost = bestKnownCost + neighbor.cost();
                if (nextCost >= costs.getOrDefault(next, Double.POSITIVE_INFINITY)) {
                    continue;
                }

                costs.put(next, nextCost);
                cameFrom.put(next, current);
                open.add(new OpenNode(
                    next,
                    nextCost,
                    nextCost + heuristic(next, target)
                ));
            }
        }

        if (found == null) {
            return List.of();
        }

        LinkedList<Waypoint> result = new LinkedList<>();
        Waypoint cursor = found;
        result.addFirst(cursor);

        while (cameFrom.containsKey(cursor)) {
            cursor = cameFrom.get(cursor);
            result.addFirst(cursor);
        }

        return List.copyOf(result);
    }

    public Vec3d getWaypointPosition(Waypoint waypoint) {
        BlockPos pos = waypoint.pos();
        double x = pos.getX() + 0.5;
        double z = pos.getZ() + 0.5;
        double halfWidth = snail.getWidth() * 0.5;

        Direction face = waypoint.wallFace();
        if (face == Direction.EAST) {
            x = pos.getX() + 1.0 - halfWidth - 0.01;
        } else if (face == Direction.WEST) {
            x = pos.getX() + halfWidth + 0.01;
        } else if (face == Direction.SOUTH) {
            z = pos.getZ() + 1.0 - halfWidth - 0.01;
        } else if (face == Direction.NORTH) {
            z = pos.getZ() + halfWidth + 0.01;
        }

        return new Vec3d(x, pos.getY(), z);
    }

    private List<OpenNode> getNeighbors(
        ServerWorld world,
        Waypoint current,
        PlayerEntity target,
        Bounds bounds,
        Map<BlockPos, List<Waypoint>> stateCache,
        boolean allowFloatingPlatformFallback
    ) {
        List<OpenNode> result = new ArrayList<>();
        BlockPos pos = current.pos();

        // Switching between a floor position and a wall position at the same
        // block coordinate lets the route turn onto a wall or step back onto a ledge.
        for (Waypoint samePosition : getStatesAt(world, pos, stateCache)) {
            if (!samePosition.equals(current)) {
                addNeighbor(result, samePosition, 0.35, target);
            }
        }

        if (current.wallFace() == null) {
            // Normal movement: walk across supported ground and allow one-block
            // rises/drops. Wall states at the destination begin a climb.
            for (Direction direction : HORIZONTAL_DIRECTIONS) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos nextPos = pos.offset(direction).add(0, dy, 0);
                    if (!bounds.contains(nextPos)) continue;
                    for (Waypoint next : getStatesAt(world, nextPos, stateCache)) {
                        double moveCost = dy == 0 ? 1.0 : 1.55;
                        if (next.wallFace() != null) moveCost += 0.25;
                        addNeighbor(result, next, moveCost, target);
                    }
                }
            }

            // Connect to the side of floating platforms even if their wall does
            // not extend down to the floor. The segment must be collision-free.
            if (allowFloatingPlatformFallback && target.getY() > pos.getY() + 1.5) {
                for (Direction direction : HORIZONTAL_DIRECTIONS) {
                    for (int dy = 2; dy <= 24; dy++) {
                        BlockPos nextPos = pos.offset(direction).add(0, dy, 0);
                        if (!bounds.contains(nextPos)) continue;
                        for (Waypoint next : getStatesAt(world, nextPos, stateCache)) {
                            if (next.wallFace() != null
                                && isFloatingPlatformEdge(world, next)
                                && hasClearClimbCorridor(world, current, next)) {
                                addNeighbor(result, next, 2.0 + dy * 0.18, target);
                            }
                        }
                    }
                }
            }
        } else {
            // While attached to a wall, move vertically on that same face.
            for (int dy : new int[]{-1, 1}) {
                BlockPos nextPos = pos.add(0, dy, 0);
                if (!bounds.contains(nextPos)) {
                    continue;
                }

                Waypoint next = new Waypoint(nextPos, current.wallFace());
                if (getStatesAt(world, nextPos, stateCache).contains(next)) {
                    addNeighbor(result, next, 1.25, target);
                }
            }

            // Follow the wall sideways, turn corners, or step diagonally up onto
            // the top of a ledge. This is what the vanilla spider fallback lacks.
            for (Direction direction : HORIZONTAL_DIRECTIONS) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos nextPos = pos.offset(direction).add(0, dy, 0);
                    if (!bounds.contains(nextPos)) {
                        continue;
                    }

                    for (Waypoint next : getStatesAt(world, nextPos, stateCache)) {
                        if (next.wallFace() == null && dy == 0) {
                            continue;
                        }

                        double moveCost = next.wallFace() == current.wallFace() ? 1.0 : 1.4;
                        if (dy != 0) {
                            moveCost += 0.35;
                        }
                        addNeighbor(result, next, moveCost, target);
                    }
                }
            }
        }

        return result;
    }

    private void addNeighbor(
        List<OpenNode> result,
        Waypoint waypoint,
        double moveCost,
        PlayerEntity target
    ) {
        result.add(new OpenNode(waypoint, moveCost, heuristic(waypoint, target)));
    }

    private boolean isFloatingPlatformEdge(ServerWorld world, Waypoint waypoint) {
        Direction face = waypoint.wallFace();
        if (face == null) return false;

        // The block forming the climbable face must be the bottom edge of a
        // horizontal platform: solid at this level, but no solid continuation
        // directly underneath. This rejects ordinary tower walls, whose side
        // blocks continue downward, while retaining detached platform edges.
        BlockPos sideBlock = waypoint.pos().offset(face);
        BlockPos belowSideBlock = sideBlock.down();
        if (!world.isChunkLoaded(belowSideBlock.getX() >> 4, belowSideBlock.getZ() >> 4)) {
            return false;
        }

        BlockState sideState = world.getBlockState(sideBlock);
        BlockState belowState = world.getBlockState(belowSideBlock);
        return sideState.isSolidBlock(world, sideBlock)
            && !belowState.isSolidBlock(world, belowSideBlock);
    }

    private boolean hasClearClimbCorridor(ServerWorld world, Waypoint from, Waypoint to) {
        Vec3d start = getWaypointPosition(from);
        Vec3d end = getWaypointPosition(to);
        double distance = Math.sqrt(start.squaredDistanceTo(end));
        int samples = Math.max(2, (int) Math.ceil(distance * 2.0));
        double half = snail.getWidth() * 0.5;
        for (int i = 1; i < samples; i++) {
            double t = (double) i / samples;
            double x = start.x + (end.x - start.x) * t;
            double y = start.y + (end.y - start.y) * t;
            double z = start.z + (end.z - start.z) * t;
            Box sample = new Box(x - half, y, z - half,
                x + half, y + snail.getHeight(), z + half);
            if (!world.isSpaceEmpty(snail, sample)) return false;
        }
        return true;
    }

    private List<Waypoint> getStatesAt(
        ServerWorld world,
        BlockPos pos,
        Map<BlockPos, List<Waypoint>> stateCache
    ) {
        List<Waypoint> cached = stateCache.get(pos);
        if (cached != null) {
            return cached;
        }

        if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) {
            stateCache.put(pos, List.of());
            return List.of();
        }

        List<Waypoint> states = new ArrayList<>();

        Waypoint ground = new Waypoint(pos, null);
        Box groundBox = boxFor(ground);
        if (world.isSpaceEmpty(snail, groundBox)
            && world.findSupportingBlockPos(snail, groundBox).isPresent()) {
            states.add(ground);
        }

        for (Direction face : HORIZONTAL_DIRECTIONS) {
            Waypoint wall = new Waypoint(pos, face);
            BlockPos wallBlockPos = pos.offset(face);

            if (!world.isChunkLoaded(wallBlockPos.getX() >> 4, wallBlockPos.getZ() >> 4)) {
                continue;
            }

            BlockState wallState = world.getBlockState(wallBlockPos);
            if (wallState.isSolidBlock(world, wallBlockPos)
                && world.isSpaceEmpty(snail, boxFor(wall))) {
                states.add(wall);
            }
        }

        List<Waypoint> immutable = List.copyOf(states);
        stateCache.put(pos, immutable);
        return immutable;
    }

    private Box boxFor(Waypoint waypoint) {
        Vec3d feet = getWaypointPosition(waypoint);
        double halfWidth = snail.getWidth() * 0.5;

        return new Box(
            feet.x - halfWidth,
            feet.y,
            feet.z - halfWidth,
            feet.x + halfWidth,
            feet.y + snail.getHeight(),
            feet.z + halfWidth
        );
    }

    private double heuristic(Waypoint waypoint, PlayerEntity target) {
        Vec3d point = getWaypointPosition(waypoint);
        double reachX = target.getWidth() * 0.5 + snail.getWidth() * 0.5
            + KILL_HORIZONTAL_EXPANSION;
        double reachY = target.getHeight() * 0.5 + snail.getHeight() * 0.5
            + KILL_VERTICAL_EXPANSION;
        double reachZ = target.getWidth() * 0.5 + snail.getWidth() * 0.5
            + KILL_HORIZONTAL_EXPANSION;

        double dx = Math.max(0.0, Math.abs(point.x - target.getX()) - reachX);
        double dy = Math.max(0.0, Math.abs(point.y + snail.getHeight() * 0.5
            - (target.getY() + target.getHeight() * 0.5)) - reachY);
        double dz = Math.max(0.0, Math.abs(point.z - target.getZ()) - reachZ);

        return dx + dz + dy * 1.2;
    }
}
