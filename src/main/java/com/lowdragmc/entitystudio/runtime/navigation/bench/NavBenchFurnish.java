package com.lowdragmc.entitystudio.runtime.navigation.bench;

import com.lowdragmc.entitystudio.test.gametest.NavMaze;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * <b>Furnishes a superflat bench world</b> (doc 50 §5.16): the square round the centre cut into plots
 * {@link #PLOT} a side, each given one thing from a seed — a maze ({@link NavMaze}, flat or on rising ground, corridors
 * one or two wide), a village (houses with doors, windows, a partition, some a second floor up a ladder, fenced gardens
 * with a gate), a lake (one to five deep, its banks stepping down, maybe an island), terraced hills and mesas with
 * cliffs, a wood (trees, some hung with vines) or ruined walls — the shapes the bench's natural worlds have few of: doors,
 * rooms, mazes, rungs and water, on ground that is otherwise flat.
 *
 * <p>Placed without telling the neighbours: water stays where it is put, a door is set half by half, a fence is given its
 * connections, leaves are persistent.
 */
final class NavBenchFurnish {

    static final int PLOT = 64;
    private static final int MARGIN = 3;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private final ServerLevel level;
    /** The top block of the ground. */
    private final int base;

    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    /** How many plots got each thing: maze, village, lake, hills, wood, ruins. */
    final int[] counts = new int[6];

    NavBenchFurnish(ServerLevel level, int base) {
        this.level = level;
        this.base = base;
    }

    /** Furnishes the plot whose lowest corner is ({@code x0}, {@code z0}). */
    void plot(int x0, int z0, SplittableRandom random) {
        int kind = random.nextInt(100);
        if (kind < 20) {
            maze(x0, z0, random);
            counts[0]++;
        } else if (kind < 45) {
            village(x0, z0, random);
            counts[1]++;
        } else if (kind < 60) {
            lake(x0, z0, random);
            counts[2]++;
        } else if (kind < 75) {
            hills(x0, z0, random);
            counts[3]++;
        } else if (kind < 90) {
            wood(x0, z0, random);
            counts[4]++;
        } else {
            ruins(x0, z0, random);
            counts[5]++;
        }
    }

    private void set(int x, int y, int z, BlockState state) {
        level.setBlock(at.set(x, y, z), state, FLAGS);
    }

    // ---- a maze ----

    private void maze(int x0, int z0, SplittableRandom random) {
        int width = 1 + random.nextInt(2);
        int most = (PLOT - 2 * MARGIN - 1) / (width + 1);
        int rooms = most - random.nextInt(4);
        NavMaze maze = NavMaze.generate(
                rooms, width, random.nextLong(), 0.2 + random.nextDouble() * 0.2, random.nextBoolean());
        int ox = x0 + (PLOT - maze.size) / 2;
        int oz = z0 + (PLOT - maze.size) / 2;
        maze.build((x, y, z, state) -> set(ox + x, base + y, oz + z, state));
        // ways in: a gap in the middle of each side, at the floor's base
        int mid = maze.size / 2;
        for (int y = 1; y <= NavMaze.WALL_HEIGHT; y++) {
            for (int[] gap : new int[][] {{mid, 0}, {mid, maze.size - 1}, {0, mid}, {maze.size - 1, mid}}) {
                if (maze.isOpen(Math.clamp(gap[0], 1, maze.size - 2), Math.clamp(gap[1], 1, maze.size - 2))) {
                    set(ox + gap[0], base + y, oz + gap[1], Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    // ---- a village ----

    private void village(int x0, int z0, SplittableRandom random) {
        List<int[]> placed = new ArrayList<>();
        int houses = 3 + random.nextInt(4);
        for (int attempt = 0; attempt < 40 && placed.size() < houses; attempt++) {
            int w = 7 + random.nextInt(5);
            int d = 7 + random.nextInt(5);
            int x = x0 + MARGIN + random.nextInt(PLOT - 2 * MARGIN - w);
            int z = z0 + MARGIN + random.nextInt(PLOT - 2 * MARGIN - d);
            boolean clear = true;
            for (int[] other : placed) {
                if (x < other[0] + other[2] + 4
                        && other[0] < x + w + 4
                        && z < other[1] + other[3] + 4
                        && other[1] < z + d + 4) {
                    clear = false;
                    break;
                }
            }
            if (clear) {
                placed.add(new int[] {x, z, w, d});
                house(x, z, w, d, random);
            }
        }
    }

    private void house(int x, int z, int w, int d, SplittableRandom random) {
        BlockState wall = random.nextBoolean()
                ? Blocks.COBBLESTONE.defaultBlockState()
                : Blocks.SPRUCE_PLANKS.defaultBlockState();
        BlockState floor = Blocks.OAK_PLANKS.defaultBlockState();
        boolean upstairs = random.nextInt(100) < 35;
        int roof = upstairs ? 9 : 5;
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < d; j++) {
                boolean edge = i == 0 || j == 0 || i == w - 1 || j == d - 1;
                set(x + i, base, z + j, floor);
                for (int y = 1; y < roof; y++) {
                    set(x + i, base + y, z + j, edge ? wall : Blocks.AIR.defaultBlockState());
                }
                if (upstairs && !edge) {
                    set(x + i, base + 4, z + j, floor);
                }
                set(
                        x + i,
                        base + roof,
                        z + j,
                        Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM));
            }
        }
        // windows, a block up, every few blocks along each wall
        for (int y : upstairs ? new int[] {2, 6} : new int[] {2}) {
            for (int i = 2; i < w - 2; i += 3) {
                set(x + i, base + y, z, Blocks.GLASS.defaultBlockState());
                set(x + i, base + y, z + d - 1, Blocks.GLASS.defaultBlockState());
            }
            for (int j = 2; j < d - 2; j += 3) {
                set(x, base + y, z + j, Blocks.GLASS.defaultBlockState());
                set(x + w - 1, base + y, z + j, Blocks.GLASS.defaultBlockState());
            }
        }
        // a partition across the middle, its way through a doorway or a door
        if (w >= 9 && random.nextBoolean()) {
            int px = x + w / 2;
            int gap = z + 1 + random.nextInt(d - 2);
            for (int j = 1; j < d - 1; j++) {
                for (int y = 1; y <= 3; y++) {
                    set(px, base + y, z + j, j + z == gap ? Blocks.AIR.defaultBlockState() : wall);
                }
            }
            if (random.nextBoolean()) {
                door(px, gap, Direction.EAST);
            }
        }
        // the front door, in the middle of a side, facing out
        Direction side = Direction.from2DDataValue(random.nextInt(4));
        int dx = side == Direction.EAST ? x + w - 1 : side == Direction.WEST ? x : x + w / 2;
        int dz = side == Direction.SOUTH ? z + d - 1 : side == Direction.NORTH ? z : z + d / 2;
        door(dx, dz, side);
        set(dx + side.getStepX(), base, dz + side.getStepZ(), Blocks.DIRT_PATH.defaultBlockState());
        set(dx + 2 * side.getStepX(), base, dz + 2 * side.getStepZ(), Blocks.DIRT_PATH.defaultBlockState());
        // the way upstairs: a ladder against the inside of the back wall, up through a hole in the floor
        if (upstairs) {
            Direction back = side.getOpposite();
            int lx = back == Direction.EAST ? x + w - 2 : back == Direction.WEST ? x + 1 : x + 1 + (w - 2) / 3;
            int lz = back == Direction.SOUTH ? z + d - 2 : back == Direction.NORTH ? z + 1 : z + 1 + (d - 2) / 3;
            for (int y = 1; y <= 4; y++) {
                set(lx, base + y, lz, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, side));
            }
        }
        if (random.nextBoolean()) {
            garden(x, z, w, d, side, random);
        }
    }

    private void door(int x, int z, Direction facing) {
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, facing);
        set(x, base + 1, z, door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        set(x, base + 2, z, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    /** A fenced garden beside the house, away from its door, a gate on its far side. */
    private void garden(int x, int z, int w, int d, Direction door, SplittableRandom random) {
        Direction toward = door.getClockWise();
        int gw = 5 + random.nextInt(4);
        int gd = 5 + random.nextInt(4);
        int gx = toward == Direction.EAST ? x + w + 1 : toward == Direction.WEST ? x - gw - 1 : x;
        int gz = toward == Direction.SOUTH ? z + d + 1 : toward == Direction.NORTH ? z - gd - 1 : z;
        BlockState fence = Blocks.OAK_FENCE.defaultBlockState();
        for (int i = 0; i < gw; i++) {
            for (int j = 0; j < gd; j++) {
                boolean edgeX = i == 0 || i == gw - 1;
                boolean edgeZ = j == 0 || j == gd - 1;
                if (!edgeX && !edgeZ) {
                    set(gx + i, base, gz + j, Blocks.FARMLAND.defaultBlockState());
                    continue;
                }
                // along the edge: joined to the posts either side of it on the edge
                set(
                        gx + i,
                        base + 1,
                        gz + j,
                        fence.setValue(CrossCollisionBlock.NORTH, edgeX && j > 0)
                                .setValue(CrossCollisionBlock.SOUTH, edgeX && j < gd - 1)
                                .setValue(CrossCollisionBlock.WEST, edgeZ && i > 0)
                                .setValue(CrossCollisionBlock.EAST, edgeZ && i < gw - 1));
            }
        }
        set(
                gx + gw / 2,
                base + 1,
                gz + gd - 1,
                Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.FACING, Direction.SOUTH));
    }

    // ---- a lake ----

    private void lake(int x0, int z0, SplittableRandom random) {
        double cx = x0 + PLOT / 2.0;
        double cz = z0 + PLOT / 2.0;
        double a = 10 + random.nextInt(PLOT / 2 - MARGIN - 10);
        double b = 10 + random.nextInt(PLOT / 2 - MARGIN - 10);
        int deepest = 1 + random.nextInt(5);
        double island = random.nextInt(3) == 0 ? 0.25 : 0;
        for (int x = x0; x < x0 + PLOT; x++) {
            for (int z = z0; z < z0 + PLOT; z++) {
                double u = (x + 0.5 - cx) / a;
                double v = (z + 0.5 - cz) / b;
                double r = Math.sqrt(u * u + v * v);
                if (r >= 1 || r < island) {
                    continue;
                }
                // a step down every so far in from the shore, an island's shore the same
                double in = island > 0 ? Math.min(1 - r, r - island) / ((1 - island) / 2) : 1 - r;
                int depth = Math.max(1, Math.min(deepest, (int) Math.ceil(in * deepest)));
                for (int y = 0; y < depth; y++) {
                    set(x, base - y, z, Blocks.WATER.defaultBlockState());
                }
            }
        }
    }

    // ---- hills ----

    private void hills(int x0, int z0, SplittableRandom random) {
        int mounds = 1 + random.nextInt(3);
        int[][] height = new int[PLOT][PLOT];
        for (int m = 0; m < mounds; m++) {
            double cx = MARGIN + 10 + random.nextInt(PLOT - 2 * MARGIN - 20);
            double cz = MARGIN + 10 + random.nextInt(PLOT - 2 * MARGIN - 20);
            double radius = 8 + random.nextInt(16);
            int top = 3 + random.nextInt(6);
            boolean mesa = random.nextInt(10) < 3;
            for (int i = 0; i < PLOT; i++) {
                for (int j = 0; j < PLOT; j++) {
                    double r = Math.hypot(i + 0.5 - cx, j + 0.5 - cz) / radius;
                    if (r >= 1) {
                        continue;
                    }
                    // terraces a block a step; a mesa sheer from its foot to its top
                    int h = mesa ? (r < 0.7 ? top : 0) : (int) Math.round(top * (1 - r));
                    height[i][j] = Math.max(height[i][j], h);
                }
            }
        }
        for (int i = 0; i < PLOT; i++) {
            for (int j = 0; j < PLOT; j++) {
                for (int y = 1; y <= height[i][j]; y++) {
                    set(x0 + i, base + y - 1, z0 + j, Blocks.DIRT.defaultBlockState());
                }
                if (height[i][j] > 0) {
                    set(x0 + i, base + height[i][j], z0 + j, Blocks.GRASS_BLOCK.defaultBlockState());
                }
            }
        }
    }

    // ---- a wood ----

    private void wood(int x0, int z0, SplittableRandom random) {
        int trees = 15 + random.nextInt(25);
        List<int[]> placed = new ArrayList<>();
        BlockState log = Blocks.OAK_LOG.defaultBlockState();
        BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        for (int attempt = 0; attempt < trees * 4 && placed.size() < trees; attempt++) {
            int x = x0 + MARGIN + 2 + random.nextInt(PLOT - 2 * MARGIN - 4);
            int z = z0 + MARGIN + 2 + random.nextInt(PLOT - 2 * MARGIN - 4);
            boolean clear = true;
            for (int[] other : placed) {
                if (Math.abs(other[0] - x) < 4 && Math.abs(other[1] - z) < 4) {
                    clear = false;
                    break;
                }
            }
            if (!clear) {
                continue;
            }
            placed.add(new int[] {x, z});
            int trunk = 4 + random.nextInt(3);
            for (int y = 1; y <= trunk; y++) {
                set(x, base + y, z, log);
            }
            boolean vines = random.nextInt(10) < 3;
            for (int y = trunk - 1; y <= trunk + 1; y++) {
                int reach = y == trunk + 1 ? 1 : 2;
                for (int i = -reach; i <= reach; i++) {
                    for (int j = -reach; j <= reach; j++) {
                        if ((i != 0 || j != 0 || y > trunk)
                                && Math.abs(i) + Math.abs(j) < 2 * reach + 1
                                && !(Math.abs(i) == reach && Math.abs(j) == reach && random.nextBoolean())) {
                            set(x + i, base + y, z + j, leaves);
                        }
                    }
                }
            }
            if (vines) {
                // hanging off the leaves' outer faces, two to four down
                for (Direction face : Direction.Plane.HORIZONTAL) {
                    int vx = x + face.getStepX() * 3;
                    int vz = z + face.getStepZ() * 3;
                    BooleanProperty holds = VineBlock.getPropertyForFace(face.getOpposite());
                    for (int y = trunk; y > trunk - 2 - random.nextInt(3) && y > 0; y--) {
                        set(vx, base + y, vz, Blocks.VINE.defaultBlockState().setValue(holds, true));
                    }
                }
            }
        }
        for (int i = 0; i < 10; i++) {
            set(
                    x0 + MARGIN + random.nextInt(PLOT - 2 * MARGIN),
                    base + 1,
                    z0 + MARGIN + random.nextInt(PLOT - 2 * MARGIN),
                    leaves);
        }
    }

    // ---- ruins ----

    private void ruins(int x0, int z0, SplittableRandom random) {
        int walls = 6 + random.nextInt(7);
        for (int k = 0; k < walls; k++) {
            boolean alongX = random.nextBoolean();
            int length = 6 + random.nextInt(24);
            int x = x0 + MARGIN + random.nextInt(PLOT - 2 * MARGIN - (alongX ? length : 0));
            int z = z0 + MARGIN + random.nextInt(PLOT - 2 * MARGIN - (alongX ? 0 : length));
            int height = 2 + random.nextInt(3);
            int gap = random.nextInt(length);
            BlockState stone = random.nextBoolean()
                    ? Blocks.MOSSY_COBBLESTONE.defaultBlockState()
                    : Blocks.STONE_BRICKS.defaultBlockState();
            for (int i = 0; i < length; i++) {
                if (Math.abs(i - gap) <= 1) {
                    continue;
                }
                // worn down here and there: a block lower
                int h = random.nextInt(6) == 0 ? height - 1 : height;
                for (int y = 1; y <= h; y++) {
                    set(alongX ? x + i : x, base + y, alongX ? z : z + i, stone);
                }
            }
        }
        for (int k = 0; k < 8; k++) {
            int x = x0 + MARGIN + random.nextInt(PLOT - 2 * MARGIN);
            int z = z0 + MARGIN + random.nextInt(PLOT - 2 * MARGIN);
            for (int y = 1; y <= 2 + random.nextInt(4); y++) {
                set(x, base + y, z, Blocks.COBBLESTONE.defaultBlockState());
            }
        }
    }
}
