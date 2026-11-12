package com.lowdragmc.entitystudio.test.gametest;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.Vec3;

/**
 * <b>An obstacle course for a body following somebody</b> (doc 50 §5.11, G3c's second commit) — the same every time,
 * for the GameTest, the uitest and the multi-client scenario alike, as {@link NavMaze} is for its three.
 *
 * <p>A corridor three blocks wide along +x, walled in on both sides and at both ends, high enough that nothing goes
 * over or round what is in it. In order: a start; <b>stairs up</b>, two; a <b>slab</b>, half a block and then another,
 * no jump; <b>moss carpet</b>; a <b>wooden door</b>, shut, in a wall across the corridor; a block up with no stairs —
 * <b>a jump</b>; <b>three blocks down</b>; a <b>ladder</b>, four up, the only way on; <b>stairs down</b>, three; <b>water</b>
 * two deep, its banks level with its top; the end.
 *
 * <p>Laid out in the course's own blocks: x along it, {@code 0 .. LENGTH-1}; z across, {@code 0 .. WIDTH-1}; y up from
 * its base, where the lowest floor's blocks are. Its walls stand at x {@code -1} and {@code LENGTH}, z {@code -1} and
 * {@code WIDTH}. {@link #way} is where somebody walking it puts their feet, along its middle.
 */
public final class NavCourse {

    /** Blocks along it. */
    public static final int LENGTH = 40;
    /** Blocks across it. */
    public static final int WIDTH = 3;
    /** How high its walls stand: well over anything in it and out of a jump's reach from its highest floor. */
    public static final int WALL_TOP = 11;
    /** The middle of the corridor, across. */
    public static final double MIDDLE = WIDTH / 2.0;

    /** The door: the column it stands in, across the corridor's middle. */
    public static final int DOOR_X = 13;
    /** The ladder: the column it hangs in, against the wall of the next. */
    public static final int LADDER_X = 23;
    /** The water's first and last columns. */
    public static final int WATER_FROM = 31;

    public static final int WATER_TO = 35;

    /**
     * The leader's pace along {@link #way}, blocks a second — a little over a body's walk, 4.317: the body chases the
     * whole way, finding its way again as the leader goes on.
     */
    public static final double LEADER_SPEED = 4.5;
    /**
     * How far along the way the leader starts. ⚠️ Well ahead: the way climbs and drops where the body only walks on, so
     * the leader gains on it along the way and loses on it across — straight up the ladder it gains nothing across at
     * all — and three blocks let the body catch it at the ladder's foot, its move over half way (obstacle course review
     * M1).
     */
    public static final double HEAD_START = 6.0;

    /** A place along it worth stopping to look at, and what is there. */
    public record Station(String name, double x) {}

    /** Where to look, in order. */
    public static final List<Station> STATIONS = List.of(
            new Station("stairs up", 4.5),
            new Station("slab", 8.5),
            new Station("moss carpet", 11.5),
            new Station("door", DOOR_X + 0.5),
            new Station("jump", 17.5),
            new Station("drop", 20.5),
            new Station("ladder", LADDER_X + 0.5),
            new Station("stairs down", 28.5),
            new Station("water", (WATER_FROM + WATER_TO) / 2.0 + 0.5),
            new Station("end", LENGTH - 1.5));

    private NavCourse() {}

    /** Where a block goes: x along the course, y up from its base, z across. */
    @FunctionalInterface
    public interface Builder {
        void set(int x, int y, int z, BlockState state);
    }

    /**
     * Builds it — every block of its box, air included, so whatever stood there before is gone. Its walls are glass:
     * somebody beside it sees the body inside.
     */
    public static void build(Builder builder) {
        BlockState wall = Blocks.GLASS.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int x = -1; x <= LENGTH; x++) {
            for (int z = -1; z <= WIDTH; z++) {
                boolean side = x == -1 || x == LENGTH || z == -1 || z == WIDTH;
                for (int y = 0; y <= WALL_TOP; y++) {
                    builder.set(x, y, z, side ? wall : air);
                }
            }
        }
        for (int x = 0; x < LENGTH; x++) {
            for (int z = 0; z < WIDTH; z++) {
                column(builder, x, z, wall);
            }
        }
    }

    /** What stands in column ({@code x}, {@code z}). */
    private static void column(Builder builder, int x, int z, BlockState wall) {
        BlockState ground = Blocks.SMOOTH_STONE.defaultBlockState();
        int top = groundTop(x);
        for (int y = 0; y < top; y++) {
            builder.set(x, y, z, ground);
        }
        if (x == 4 || x == 5) {
            builder.set(x, top, z, stairs(Direction.EAST));
        } else if (x >= 27 && x <= 29) {
            builder.set(x, top, z, stairs(Direction.WEST));
        } else if (x == 8) {
            builder.set(
                    x, top, z, Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM));
        } else if (x >= 10 && x <= 12) {
            builder.set(x, top, z, Blocks.MOSS_CARPET.defaultBlockState());
        } else if (x == DOOR_X) {
            // a wall across, its one way through a door in the middle, shut
            if (z == 1) {
                BlockState door = Blocks.OAK_DOOR
                        .defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.EAST)
                        .setValue(DoorBlock.HINGE, DoorHingeSide.LEFT)
                        .setValue(DoorBlock.OPEN, false);
                builder.set(x, top, z, door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
                builder.set(x, top + 1, z, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
                for (int y = top + 2; y <= WALL_TOP; y++) {
                    builder.set(x, y, z, wall);
                }
            } else {
                for (int y = top; y <= WALL_TOP; y++) {
                    builder.set(x, y, z, wall);
                }
            }
        } else if (x == LADDER_X && z == 1) {
            // against the next column's wall, from the floor to its top: the only way up
            for (int y = top; y < groundTop(LADDER_X + 1); y++) {
                builder.set(x, y, z, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.WEST));
            }
        } else if (x >= WATER_FROM && x <= WATER_TO) {
            builder.set(x, top, z, Blocks.WATER.defaultBlockState());
            builder.set(x, top + 1, z, Blocks.WATER.defaultBlockState());
        }
    }

    /** Stairs climbing toward {@code up}. */
    private static BlockState stairs(Direction up) {
        return Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, up);
    }

    /**
     * How many solid blocks column {@code x} stands on its base — the stairs, slab, carpet, door, ladder and water above
     * them: the y of the first of those, the door's lower half in the door's column.
     */
    public static int groundTop(int x) {
        if (x <= 4) {
            return 1;
        } else if (x == 5) {
            return 2;
        } else if (x <= 8) {
            return 3;
        } else if (x <= 16) {
            return 4;
        } else if (x <= 19) {
            return 5;
        } else if (x <= 23) {
            return 2;
        } else if (x <= 26) {
            return 6;
        } else if (x <= 29) {
            return 5 - (x - 27);
        } else if (x == 30) {
            return 3;
        } else if (x <= WATER_TO) {
            return 1;
        }
        return 3;
    }

    /**
     * <b>Where somebody walking it puts their feet</b>, corner by corner along its middle: up the stairs and the slab
     * step by step, through the door, up onto the block before going on, off the ledge before dropping, up the ladder,
     * down the stairs, into the water and across it at its top, out up the bank, to the end. In the course's blocks.
     * Every leg stays out of what is solid — a player walked along it is never put inside a block (obstacle course
     * review M1: the drop's leg went through the ledge, the jump's through the block's corner).
     */
    public static List<Vec3> way() {
        List<Vec3> way = new ArrayList<>();
        double z = MIDDLE;
        // the start, and up the stairs over each step's edge
        way.add(new Vec3(0.5, 1, z));
        way.add(new Vec3(3.5, 1, z));
        way.add(new Vec3(4.0, 1.5, z));
        way.add(new Vec3(4.5, 2.0, z));
        way.add(new Vec3(5.0, 2.5, z));
        way.add(new Vec3(5.5, 3.0, z));
        // the slab, half a block and another
        way.add(new Vec3(7.5, 3.0, z));
        way.add(new Vec3(8.0, 3.5, z));
        way.add(new Vec3(8.5, 3.5, z));
        way.add(new Vec3(9.0, 4.0, z));
        // the carpet, the door, and up onto the block — up first, a body's half width short of it
        way.add(new Vec3(16.6, 4.0, z));
        way.add(new Vec3(16.6, 5.0, z));
        // past the ledge by a body's half width, and down
        way.add(new Vec3(20.4, 5.0, z));
        way.add(new Vec3(20.4, 2.0, z));
        // up the ladder, and onto its wall
        way.add(new Vec3(LADDER_X + 0.5, 2.0, z));
        way.add(new Vec3(LADDER_X + 0.5, 6.0, z));
        way.add(new Vec3(26.5, 6.0, z));
        // down the stairs over each step's edge
        way.add(new Vec3(27.5, 6.0, z));
        way.add(new Vec3(28.0, 5.5, z));
        way.add(new Vec3(28.5, 5.0, z));
        way.add(new Vec3(29.0, 4.5, z));
        way.add(new Vec3(29.5, 4.0, z));
        way.add(new Vec3(30.0, 3.5, z));
        way.add(new Vec3(30.5, 3.0, z));
        // into the water, across it at its top, and out up the bank
        way.add(new Vec3(31.0, 2.9, z));
        way.add(new Vec3(WATER_FROM + 0.5, 2.4, z));
        way.add(new Vec3(WATER_TO + 0.5, 2.4, z));
        way.add(new Vec3(WATER_TO + 0.95, 3.0, z));
        way.add(new Vec3(LENGTH - 1.5, 3.0, z));
        return way;
    }

    /** Where the way starts and ends. */
    public static Vec3 start() {
        return way().getFirst();
    }

    public static Vec3 end() {
        return way().getLast();
    }

    /** How long the way is, blocks along its corners — a drop counting nothing ({@link #leg}). */
    public static double length() {
        List<Vec3> way = way();
        double length = 0;
        for (int i = 1; i < way.size(); i++) {
            length += leg(way.get(i - 1), way.get(i));
        }
        return length;
    }

    /**
     * How far a leg takes to walk, blocks. ⚠️ A drop — straight down — takes nothing: a fall is over in a few ticks,
     * and somebody walked down one at a walk would hang in the air over it for most of a second, more than the 2.5
     * blocks a goal is put on the ground from, over the ground — and a body following them that looked for a way
     * again just then would find none and give up, as Unreal's does (a goal projected no further,
     * {@code DefaultQueryExtent}). Which is real, and not what this course is for.
     */
    private static double leg(Vec3 from, Vec3 to) {
        boolean drop = to.y < from.y && Math.abs(to.x - from.x) < 1.0E-6 && Math.abs(to.z - from.z) < 1.0E-6;
        return drop ? 0.0 : to.distanceTo(from);
    }

    /** The place {@code distance} blocks along the way — its end, past it. */
    public static Vec3 along(double distance) {
        List<Vec3> way = way();
        double left = Math.max(0, distance);
        for (int i = 1; i < way.size(); i++) {
            Vec3 from = way.get(i - 1);
            Vec3 to = way.get(i);
            double leg = leg(from, to);
            if (left < leg || leg > 0 && left == leg) {
                return from.add(to.subtract(from).scale(left / leg));
            }
            left -= leg;
        }
        return way.getLast();
    }
}
