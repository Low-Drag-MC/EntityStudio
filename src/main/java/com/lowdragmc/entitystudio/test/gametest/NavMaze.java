package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.core.navigation.NavPath;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * <b>A maze for navigation to be tested, measured and shown in</b> (doc 50 §5.7) — made from a seed, the same every
 * time: rooms joined by a randomized depth-first walk (so one way between any two), then a share of its dead ends
 * knocked through ("braided"), so most ways have a second.
 *
 * <p>Flat, or on <b>rising and falling ground</b>: each room a floor height of its own, a block from the room it was
 * reached from — joined by stairs, or a slab half way — with carpet, moss and snow on some floors; and a few of the
 * knocked-through ways two blocks apart, which is a drop one way and a wall the other.
 *
 * <p>Knows its own answer: {@link #distance} is the fewest blocks between two places, by breadth-first search over the
 * same grid — what a search is held to.
 *
 * <p>Laid out in columns {@code 0 .. size-1} across and along; built on a stone floor at {@code base}, its walls high
 * enough that nothing is stood on top of them.
 */
public final class NavMaze {

    /** How high a room's floor may rise above the lowest. */
    public static final int MAX_HEIGHT = 3;
    /**
     * How high a wall stands above the floor's base — its top two blocks over the highest place a body stands (a
     * room's floor, a stair's top), out of a jump's reach, so nothing is stood on top of one.
     */
    public static final int WALL_HEIGHT = MAX_HEIGHT + 2;

    /** What a passage between two rooms of different heights is. */
    public static final byte LEVEL = 0;

    public static final byte STAIRS = 1;
    public static final byte SLAB = 2;
    /** Two blocks down to the other room: dropped down, never climbed. */
    public static final byte DROP = 3;

    /** The floor's colour by its height, so the ground's shape shows from above. */
    private static final Block[] FLOORS = {
        Blocks.BLACK_CONCRETE, Blocks.BLUE_TERRACOTTA, Blocks.GREEN_TERRACOTTA, Blocks.BROWN_TERRACOTTA
    };

    public final int rooms;
    /** How wide a corridor is, in blocks. */
    public final int width;
    /** Blocks a side. */
    public final int size;

    private final boolean[] open;
    private final int[] height;
    private final byte[] passage;
    /** Which way a passage's stairs climb, by column; null elsewhere. */
    private final Direction[] climbs;
    /** What lies on a room's floor: 0 nothing, 1 carpet, 2 moss carpet, 3..5 one to three layers of snow. */
    private final byte[] cover;

    private NavMaze(int rooms, int width) {
        this.rooms = rooms;
        this.width = width;
        this.size = rooms * (width + 1) + 1;
        this.open = new boolean[size * size];
        this.height = new int[size * size];
        this.passage = new byte[size * size];
        this.climbs = new Direction[size * size];
        this.cover = new byte[size * size];
    }

    /**
     * A maze of {@code rooms} × {@code rooms} rooms, corridors {@code width} wide, from {@code seed}; {@code braid} of
     * its dead ends knocked through; on rising and falling ground when {@code hills}.
     */
    public static NavMaze generate(int rooms, int width, long seed, double braid, boolean hills) {
        NavMaze maze = new NavMaze(rooms, width);
        SplittableRandom random = new SplittableRandom(seed);
        int[] roomHeight = new int[rooms * rooms];
        for (int i = 0; i < rooms; i++) {
            for (int j = 0; j < rooms; j++) {
                maze.fillRoom(i, j, 0);
            }
        }
        boolean[] visited = new boolean[rooms * rooms];
        ArrayDeque<Integer> stack = new ArrayDeque<>();
        stack.push(0);
        visited[0] = true;
        int[] order = new int[4];
        while (!stack.isEmpty()) {
            int room = stack.peek();
            int i = room / rooms;
            int j = room % rooms;
            int found = 0;
            for (int side = 0; side < 4; side++) {
                int ni = i + (side == 0 ? 1 : side == 1 ? -1 : 0);
                int nj = j + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (ni >= 0 && nj >= 0 && ni < rooms && nj < rooms && !visited[ni * rooms + nj]) {
                    order[found++] = ni * rooms + nj;
                }
            }
            if (found == 0) {
                stack.pop();
                continue;
            }
            int next = order[random.nextInt(found)];
            visited[next] = true;
            if (hills) {
                int step = random.nextInt(5) - 2; // a block down two times in five, level one, a block up two
                roomHeight[next] = Math.clamp(roomHeight[room] + Integer.signum(step), 0, MAX_HEIGHT);
            }
            maze.fillRoom(next / rooms, next % rooms, roomHeight[next]);
            maze.join(room, next, roomHeight, random, false);
            stack.push(next);
        }
        // braid: knock dead ends through to a neighbour — where the heights let a way be made at all
        for (int room = 0; room < rooms * rooms; room++) {
            if (maze.exits(room) != 1 || random.nextDouble() >= braid) {
                continue;
            }
            int i = room / rooms;
            int j = room % rooms;
            List<Integer> closed = new ArrayList<>();
            for (int side = 0; side < 4; side++) {
                int ni = i + (side == 0 ? 1 : side == 1 ? -1 : 0);
                int nj = j + (side == 2 ? 1 : side == 3 ? -1 : 0);
                if (ni >= 0
                        && nj >= 0
                        && ni < rooms
                        && nj < rooms
                        && !maze.joined(room, ni * rooms + nj)
                        && Math.abs(roomHeight[room] - roomHeight[ni * rooms + nj]) <= 2) {
                    closed.add(ni * rooms + nj);
                }
            }
            if (!closed.isEmpty()) {
                maze.join(room, closed.get(random.nextInt(closed.size())), roomHeight, random, true);
            }
        }
        if (hills) {
            for (int room = 0; room < rooms * rooms; room++) {
                int kind = random.nextInt(8);
                if (kind >= 1 && kind <= 5) {
                    maze.coverRoom(room / rooms, room % rooms, (byte) kind);
                }
            }
        }
        return maze;
    }

    /**
     * An open field as wide as a maze of {@code rooms} rooms {@code width} wide would be — every column open and level,
     * no walls: {@link #close} columns of it for the walls a test wants, then build it.
     */
    public static NavMaze field(int rooms, int width) {
        NavMaze field = new NavMaze(rooms, width);
        Arrays.fill(field.open, true);
        return field;
    }

    /** The same maze, to change a plan of without changing this one. */
    public NavMaze copy() {
        NavMaze copy = new NavMaze(rooms, width);
        System.arraycopy(open, 0, copy.open, 0, open.length);
        System.arraycopy(height, 0, copy.height, 0, height.length);
        System.arraycopy(passage, 0, copy.passage, 0, passage.length);
        System.arraycopy(climbs, 0, copy.climbs, 0, climbs.length);
        System.arraycopy(cover, 0, copy.cover, 0, cover.length);
        return copy;
    }

    // ---- the plan ----

    private int index(int x, int z) {
        return z * size + x;
    }

    /** The first column of room {@code i} across, or {@code j} along. */
    public int roomStart(int i) {
        return 1 + i * (width + 1);
    }

    private void fillRoom(int i, int j, int h) {
        for (int dx = 0; dx < width; dx++) {
            for (int dz = 0; dz < width; dz++) {
                int at = index(roomStart(i) + dx, roomStart(j) + dz);
                open[at] = true;
                height[at] = h;
            }
        }
    }

    private void coverRoom(int i, int j, byte kind) {
        for (int dx = 0; dx < width; dx++) {
            for (int dz = 0; dz < width; dz++) {
                cover[index(roomStart(i) + dx, roomStart(j) + dz)] = kind;
            }
        }
    }

    /** The columns of the wall between two side-by-side rooms. */
    private int[] between(int a, int b) {
        int ai = a / rooms;
        int aj = a % rooms;
        int bi = b / rooms;
        int bj = b % rooms;
        int[] columns = new int[width];
        for (int k = 0; k < width; k++) {
            if (ai != bi) {
                columns[k] = index(roomStart(Math.min(ai, bi)) + width, roomStart(aj) + k);
            } else {
                columns[k] = index(roomStart(ai) + k, roomStart(Math.min(aj, bj)) + width);
            }
        }
        return columns;
    }

    private boolean joined(int a, int b) {
        return open[between(a, b)[0]];
    }

    private int exits(int room) {
        int i = room / rooms;
        int j = room % rooms;
        int count = 0;
        for (int side = 0; side < 4; side++) {
            int ni = i + (side == 0 ? 1 : side == 1 ? -1 : 0);
            int nj = j + (side == 2 ? 1 : side == 3 ? -1 : 0);
            if (ni >= 0 && nj >= 0 && ni < rooms && nj < rooms && joined(room, ni * rooms + nj)) {
                count++;
            }
        }
        return count;
    }

    /** Knocks through the wall between rooms {@code a} and {@code b}, the way across made to suit their heights. */
    private void join(int a, int b, int[] roomHeight, SplittableRandom random, boolean braided) {
        int low = Math.min(roomHeight[a], roomHeight[b]);
        int rise = Math.abs(roomHeight[a] - roomHeight[b]);
        int higher = roomHeight[a] > roomHeight[b] ? a : b;
        Direction up = direction(higher == a ? b : a, higher);
        byte kind = rise == 0 ? LEVEL : rise == 2 ? DROP : braided || random.nextInt(3) == 0 ? SLAB : STAIRS;
        for (int column : between(a, b)) {
            open[column] = true;
            passage[column] = kind;
            climbs[column] = kind == STAIRS ? up : null;
            // a passage's floor: a level one is its rooms'; stairs and a slab stand on the lower's and climb from it;
            // a drop's is the higher's, two blocks over the lower
            height[column] = kind == DROP ? low + 2 : low;
        }
    }

    /** Which way room {@code to} lies from room {@code from}, side by side. */
    private Direction direction(int from, int to) {
        int di = to / rooms - from / rooms;
        int dj = to % rooms - from % rooms;
        return di > 0 ? Direction.EAST : di < 0 ? Direction.WEST : dj > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    public boolean isOpen(int x, int z) {
        return x >= 0 && z >= 0 && x < size && z < size && open[index(x, z)];
    }

    /**
     * Where a body stands in column ({@code x}, {@code z}), in blocks above the floor's base: the top of its floor,
     * a stair's or a slab's top for a passage — what it is walked onto from — and what lies on it ignored.
     */
    public double stand(int x, int z) {
        int at = index(x, z);
        return switch (passage[at]) {
            case STAIRS -> height[at] + 2;
            case SLAB -> height[at] + 1.5;
            default -> height[at] + 1;
        };
    }

    /** The middle of room ({@code i}, {@code j})'s first column: x, then z. */
    public int[] room(int i, int j) {
        return new int[] {roomStart(i), roomStart(j)};
    }

    // ---- the oracle ----

    /**
     * The fewest blocks from one column to another, a step across or along at a time, the way a body walks it: onto
     * a column at most a block higher (stairs, a slab, a jump) or as much as three lower — or −1 when there is none.
     */
    public int distance(int fromX, int fromZ, int toX, int toZ) {
        return isOpen(toX, toZ) ? steps(fromX, fromZ)[index(toX, toZ)] : -1;
    }

    /** The most blocks a walk from a column to anywhere it can get to takes: the longest a walk from there can be. */
    public int farthest(int fromX, int fromZ) {
        int farthest = 0;
        for (int each : steps(fromX, fromZ)) {
            farthest = Math.max(farthest, each);
        }
        return farthest;
    }

    /**
     * How near column ({@code toX}, {@code toZ}) a walk from column ({@code fromX}, {@code fromZ}) can end: the
     * least distance across between its middle and the middle of any column there is a way to — where a walker that
     * cannot get to it at best stops.
     */
    public double nearestReachable(int fromX, int fromZ, int toX, int toZ) {
        int[] steps = steps(fromX, fromZ);
        double nearest = Double.MAX_VALUE;
        for (int at = 0; at < size * size; at++) {
            if (steps[at] >= 0) {
                nearest = Math.min(nearest, Math.hypot(at % size - toX, at / size - toZ));
            }
        }
        return nearest;
    }

    /**
     * Breadth-first from a column: each column's steps from it, −1 where never reached — and nothing reached from a
     * shut column, which no body stands in (maze review T1: a passage shut round the walker still "left a way round"
     * from it).
     */
    private int[] steps(int fromX, int fromZ) {
        int[] steps = new int[size * size];
        Arrays.fill(steps, -1);
        if (!isOpen(fromX, fromZ)) {
            return steps;
        }
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        steps[index(fromX, fromZ)] = 0;
        queue.add(index(fromX, fromZ));
        int[][] moves = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            int at = queue.poll();
            int x = at % size;
            int z = at / size;
            for (int[] move : moves) {
                int nx = x + move[0];
                int nz = z + move[1];
                if (!isOpen(nx, nz) || steps[index(nx, nz)] >= 0) {
                    continue;
                }
                double rise = stand(nx, nz) - stand(x, z);
                if (rise > 1.0 || rise < -3.0) {
                    continue;
                }
                steps[index(nx, nz)] = steps[at] + 1;
                queue.add(index(nx, nz));
            }
        }
        return steps;
    }

    /**
     * The columns of the passage column ({@code x}, {@code z}) is in — the gap in the wall between two side-by-side
     * rooms, knocked through or not — or null for a column inside a room, a corner post or the outside wall.
     */
    public int[][] passageAt(int x, int z) {
        int pitch = width + 1;
        boolean acrossLine = x % pitch == 0;
        boolean alongLine = z % pitch == 0;
        if (acrossLine == alongLine || x <= 0 || z <= 0 || x >= size - 1 || z >= size - 1) {
            return null;
        }
        int[][] columns = new int[width][];
        for (int k = 0; k < width; k++) {
            columns[k] = acrossLine
                    ? new int[] {x, roomStart((z - 1) / pitch) + k}
                    : new int[] {roomStart((x - 1) / pitch) + k, z};
        }
        return columns;
    }

    /**
     * The first passage {@code path} comes into {@code ahead} blocks or more on from the body — at ({@code bodyX},
     * {@code bodyZ}), walking to point {@code from} — whose shutting still leaves a way from column {@code at} to
     * {@code goal}; or null. Never one within a block and a half of the body, which a wall built there would shut it
     * in. The path and the body are the world's; the maze stands at ({@code originX}, {@code originZ}) in it.
     *
     * <p>⚠️ Measured from the body, not from the start of the segment it is on: a straightened segment runs through
     * room after room, and counted from its start, "six on" was the column the body stood in — or one behind it, where
     * a wall changes nothing it would walk into, only the sections its path was found through, and a new path came
     * just the same (maze review T1).
     */
    public int[][] passageOnPath(
            NavPath path,
            int from,
            double originX,
            double originZ,
            double bodyX,
            double bodyZ,
            double ahead,
            int[] at,
            int[] goal) {
        double along = 0;
        int first = Math.max(1, from);
        for (int i = first; i < path.size(); i++) {
            double ax = path.x(i - 1);
            double az = path.z(i - 1);
            double dx = path.x(i) - ax;
            double dz = path.z(i) - az;
            double length = Math.hypot(dx, dz);
            // on the segment the body is on, from beside it
            double t0 = i == first ? beside(ax, az, dx, dz, bodyX, bodyZ) : 0;
            int samples = Math.max(1, (int) Math.ceil(length * (1 - t0) * 4));
            for (int s = 1; s <= samples; s++) {
                along += length * (1 - t0) / samples;
                if (along < ahead) {
                    continue;
                }
                double t = t0 + (1 - t0) * s / samples;
                int x = (int) Math.floor(ax + dx * t - originX);
                int z = (int) Math.floor(az + dz * t - originZ);
                int[][] passage = passageAt(x, z);
                // come into that far on, not merely still in it there
                if (passage == null
                        || !isOpen(x, z)
                        || near(passage, bodyX - originX, bodyZ - originZ, 1.5)
                        || enters(path, from, originX, originZ, bodyX, bodyZ, passage) < ahead) {
                    continue;
                }
                NavMaze without = copy();
                for (int[] column : passage) {
                    without.close(column[0], column[1]);
                }
                if (without.distance(at[0], at[1], goal[0], goal[1]) > 0) {
                    return passage;
                }
            }
        }
        return null;
    }

    /** Whether any column of {@code passage} has its middle within {@code reach} of (x, z). */
    private static boolean near(int[][] passage, double x, double z, double reach) {
        for (int[] column : passage) {
            if (Math.hypot(column[0] + 0.5 - x, column[1] + 0.5 - z) <= reach) {
                return true;
            }
        }
        return false;
    }

    /**
     * How far on along {@code path} the body — at ({@code bodyX}, {@code bodyZ}), walking to point {@code from} —
     * first comes into any of {@code columns}, in blocks across from beside it; −1 when it never does. Exact: each
     * segment clipped against each column's square, so a long straightened segment cannot step over a wall a block
     * thick between two samples (maze review T2). The path and the body are the world's; the maze stands at
     * ({@code originX}, {@code originZ}) in it.
     */
    public static double enters(
            NavPath path, int from, double originX, double originZ, double bodyX, double bodyZ, int[][] columns) {
        double along = 0;
        int first = Math.max(1, from);
        for (int i = first; i < path.size(); i++) {
            double ax = path.x(i - 1) - originX;
            double az = path.z(i - 1) - originZ;
            double dx = path.x(i) - path.x(i - 1);
            double dz = path.z(i) - path.z(i - 1);
            double length = Math.hypot(dx, dz);
            double t0 = i == first ? beside(ax, az, dx, dz, bodyX - originX, bodyZ - originZ) : 0;
            double entry = Double.MAX_VALUE;
            for (int[] column : columns) {
                entry = Math.min(entry, entry(ax, az, dx, dz, t0, column[0], column[1]));
            }
            if (entry <= 1) {
                return along + (entry - t0) * length;
            }
            along += (1 - t0) * length;
        }
        return -1;
    }

    /** Whether {@code path} anywhere comes into any of {@code columns} — exactly, as {@link #enters}. */
    public static boolean crosses(NavPath path, double originX, double originZ, int[][] columns) {
        return path.size() > 1 && enters(path, 1, originX, originZ, path.x(0), path.z(0), columns) >= 0;
    }

    /** Where along segment (a, a + d), 0 to 1, a point at (x, z) is beside. */
    static double beside(double ax, double az, double dx, double dz, double x, double z) {
        double lengthSquared = dx * dx + dz * dz;
        return lengthSquared < 1.0E-12 ? 1 : Math.clamp(((x - ax) * dx + (z - az) * dz) / lengthSquared, 0.0, 1.0);
    }

    /**
     * Where, from {@code t0} on to 1, segment (a, a + d) first comes into the square of column ({@code x},
     * {@code z}), its edges included; {@link Double#MAX_VALUE} when it does not.
     */
    private static double entry(double ax, double az, double dx, double dz, double t0, int x, int z) {
        double[] range = {t0, 1};
        return clip(ax, dx, x, range) && clip(az, dz, z, range) ? range[0] : Double.MAX_VALUE;
    }

    /** Narrows {@code range} to where a + d·t lies between {@code low} and a block over it; false if nowhere does. */
    private static boolean clip(double a, double d, int low, double[] range) {
        if (Math.abs(d) < 1.0E-12) {
            return a >= low && a <= low + 1;
        }
        double t1 = (low - a) / d;
        double t2 = (low + 1 - a) / d;
        range[0] = Math.max(range[0], Math.min(t1, t2));
        range[1] = Math.min(range[1], Math.max(t1, t2));
        return range[0] <= range[1];
    }

    /** Every gap in a wall between two side-by-side rooms that is not knocked through: its columns each. */
    public List<int[][]> shutPassages() {
        List<int[][]> shut = new ArrayList<>();
        for (int a = 0; a < rooms * rooms; a++) {
            int i = a / rooms;
            int j = a % rooms;
            for (int b : new int[] {i + 1 < rooms ? a + rooms : -1, j + 1 < rooms ? a + 1 : -1}) {
                if (b >= 0 && !joined(a, b)) {
                    int[] columns = between(a, b);
                    int[][] each = new int[columns.length][];
                    for (int k = 0; k < columns.length; k++) {
                        each[k] = new int[] {columns[k] % size, columns[k] / size};
                    }
                    shut.add(each);
                }
            }
        }
        return shut;
    }

    /** Shuts column ({@code x}, {@code z}) in the plan — as a wall built there does in the world. */
    public void close(int x, int z) {
        open[index(x, z)] = false;
    }

    /** Opens column ({@code x}, {@code z}) in the plan, level with {@code like}'s floor. */
    public void openLike(int x, int z, int likeX, int likeZ) {
        int at = index(x, z);
        open[at] = true;
        height[at] = height[index(likeX, likeZ)];
        passage[at] = LEVEL;
    }

    /** The floor of column ({@code x}, {@code z}), by its height — to build an opened passage with. */
    public BlockState floorAt(int x, int z) {
        return FLOORS[Math.min(height[index(x, z)], FLOORS.length - 1)].defaultBlockState();
    }

    /** How high column ({@code x}, {@code z})'s floor is, in blocks over the lowest. */
    public int heightAt(int x, int z) {
        return height[index(x, z)];
    }

    // ---- building ----

    /** Where a block goes: x and z in the maze's columns, y above its floor's base. */
    @FunctionalInterface
    public interface Builder {
        void set(int x, int y, int z, BlockState state);
    }

    /** Builds it: the floor's base at y 0, floors and passages on it, walls round them. */
    public void build(Builder builder) {
        BlockState wall = Blocks.STONE_BRICKS.defaultBlockState();
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                int at = index(x, z);
                if (!open[at]) {
                    builder.set(x, 0, z, wall);
                    for (int y = 1; y <= WALL_HEIGHT; y++) {
                        builder.set(x, y, z, wall);
                    }
                    continue;
                }
                int h = height[at];
                BlockState floor = FLOORS[Math.min(h, FLOORS.length - 1)].defaultBlockState();
                for (int y = 0; y <= h; y++) {
                    builder.set(x, y, z, floor);
                }
                int above = h + 1;
                switch (passage[at]) {
                    case STAIRS ->
                        builder.set(
                                x,
                                above++,
                                z,
                                Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, climbs[at]));
                    case SLAB ->
                        builder.set(
                                x,
                                above++,
                                z,
                                Blocks.STONE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM));
                    default -> {
                        BlockState lying =
                                switch (cover[at]) {
                                    case 1 -> Blocks.GRAY_CARPET.defaultBlockState();
                                    case 2 -> Blocks.MOSS_CARPET.defaultBlockState();
                                    case 3, 4, 5 ->
                                        Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, cover[at] - 2);
                                    default -> null;
                                };
                        if (lying != null) {
                            builder.set(x, above++, z, lying);
                        }
                    }
                }
                for (int y = above; y <= WALL_HEIGHT; y++) {
                    builder.set(x, y, z, Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    /** How many columns rise above the lowest, and how many passages are stairs, slabs and drops — for a log. */
    public String describe() {
        int[] kinds = new int[4];
        int raised = 0;
        for (int at = 0; at < size * size; at++) {
            if (open[at]) {
                kinds[passage[at]]++;
                raised += height[at] > 0 && passage[at] == LEVEL ? 1 : 0;
            }
        }
        // a passage is a corridor's width of columns
        return rooms + "×" + rooms + " rooms, " + width + " wide, " + size + " blocks a side; " + raised
                + " raised columns; passages: " + kinds[STAIRS] / width + " stairs, " + kinds[SLAB] / width
                + " slabs, " + kinds[DROP] / width + " drops";
    }
}
