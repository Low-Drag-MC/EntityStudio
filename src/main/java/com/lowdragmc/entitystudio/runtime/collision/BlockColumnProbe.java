package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe;
import com.lowdragmc.entitystudio.runtime.ship.Ship;
import com.lowdragmc.entitystudio.runtime.ship.Ships;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * The ground under a foot, read off the blocks — Foot Placement's {@link GroundProbe} in a level. Unreal's sphere
 * sweep becomes a scan down the column of blocks under the foot for the highest collision top between the probe's
 * start and end, and the movement component's floor becomes the entity's own feet (doc 36 §3.4, §7 Q1).
 *
 * <p>Runs on the evaluation worker, off the game thread, and reads the level from there. That is allowed because the
 * path ({@code Level.getBlockState} → {@code ClientChunkCache.getChunk} → {@code LevelChunk.getBlockState} →
 * {@code PalettedContainer.get}) only reads state the game thread replaces wholesale: the chunk storage is an
 * {@code AtomicReferenceArray}, the container's {@code data} is {@code volatile} and swapped as a unit on every resize,
 * and {@code get} takes no lock ({@code PalettedContainer.acquire} guards the writes only). A read racing a write sees
 * the old block or the new one, never a torn one, and a foot on the wrong block for a frame is the whole of the harm.
 * That covers the bit storage but not the palette in front of it — see {@link #blockAt}. The entity reads
 * ({@code floorLocation}, {@code velocity}) are safe the same way: {@code Vec3} is final all the way down and replaced
 * whole.
 *
 * <p>Client levels only ({@code AnimationBlueprintComponent} installs it; a server-side graph keeps
 * {@link GroundProbe#NONE}): off its thread the server chunk source parks the caller on the main thread and allocates a
 * future to do it.
 *
 * <p>Zero allocation. {@code VoxelShape.max(axis, x, z)} — the query that tells the lower step of a stair from the
 * upper — captures a lambda for its binary search and, on every cube-grid shape (a slab), builds a
 * {@code CubePointRange}; neither survives per foot per frame. So a partial block's tops are baked once per
 * {@link BlockState} into a 16×16 table ({@link #TOPS}); a full cube answers from a cached flag
 * ({@code isCollisionShapeFullBlock}) without touching its shape, air before that. The table is a
 * {@code ConcurrentHashMap} because workers race to fill it; a miss allocates once, a hit never. A block whose shape
 * depends on where it is ({@code hasDynamicShape}) is asked live.
 *
 * <p>The sweep radius is honoured as five columns — the centre and one to each side — and the highest hit wins, which
 * is what a sphere sweep does over a small gap.
 */
public final class BlockColumnProbe implements GroundProbe {

    /** How high a shape reaches at each of 16×16 spots in its block, {@code -∞} where it has nothing. */
    private static final ConcurrentHashMap<BlockState, float[]> TOPS = new ConcurrentHashMap<>();

    private static final float NOTHING = Float.NEGATIVE_INFINITY;

    /** How far round a body's feet a ship is one it may put them on, in blocks. */
    private static final double SHIPS_BY = 2.0;
    /** A ship leaning further than this has no deck to stand on, by how much of its up points up. */
    private static final double LEANS_OVER = 0.3;

    private static final Deck[] NO_DECKS = {};

    /**
     * A ship in one frame: {@code among} its blocks is the point that is at {@code at} in the world, {@code back} turns
     * the world's directions into its own.
     */
    private record Deck(Vec3 at, Vec3 among, Quaterniond back, Vector3f up) {}

    /** The body the probe stands for; null for a prefab put in the level by itself, which only has {@link #feet}. */
    @Nullable
    private final Entity entity;

    private final Supplier<Vec3> feet;
    private final Level level;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    /** See {@link #setGrounded}: written by the game thread once a frame, read by the worker. */
    private volatile boolean grounded;
    /** The ships by the body as this frame draws them, the same way: {@link #seeShips}. */
    private volatile Deck[] decks = NO_DECKS;
    /** Whether the worker has ever put a foot down: a body whose graph has none has no ships looked for. */
    private volatile boolean asked;

    private final Vector3d from = new Vector3d();
    private final Vector3d along = new Vector3d();

    public BlockColumnProbe(Entity entity) {
        this.entity = entity;
        this.feet = entity::position;
        this.level = entity.level();
        this.grounded = entity.onGround();
    }

    /**
     * The blocks of {@code level} for a body with no entity under it — a prefab put in the level by itself, which
     * stands at {@code feet}, on the ground, and does not move of its own accord.
     */
    public BlockColumnProbe(Level level, Supplier<Vec3> feet) {
        this.entity = null;
        this.feet = feet;
        this.level = level;
        this.grounded = true;
    }

    /**
     * Whether the body stands on something, as of this frame — the answer {@link #isOnGround} gives the worker until
     * the next one.
     *
     * <p>Unreal asks the movement component ({@code IsMovingOnGround()}: the mode is Walking), never the physics flag,
     * and so must this. Vanilla's {@code onGround} on a client's copy of a body the mover moves is a tick older than
     * the mover's own state and, measured, false on nine frames in ten of a walk: the chunk map broadcasts it before
     * the entity ticks, and the mover's channel carries the real one ({@code CharacterMoveBlock.grounded}, drawn with
     * the rest of that frame — {@code MovementComponent.presentReplicated}). Read that flag and the node hands the feet
     * back to the animation for most of every stride. The host snapshots the mover's answer here on the game thread
     * ({@code AnimationBlueprintComponent}), because the mover's state is a block the game thread swaps, not a thing
     * to peek at from a worker.
     */
    public void setGrounded(boolean grounded) {
        this.grounded = grounded;
    }

    /** Once a frame, on the game thread: where the ships by the body are drawn, for the worker to put feet on. */
    public void seeShips(float partialTick) {
        if (!asked || !Ships.any()) {
            return;
        }
        Vec3 at = feet.get();
        List<Ship> near = Ships.near(level, new AABB(at, at).inflate(SHIPS_BY));
        if (near.isEmpty()) {
            decks = NO_DECKS;
            return;
        }
        Deck[] seen = new Deck[near.size()];
        for (int i = 0; i < seen.length; i++) {
            Ship.Pose pose = near.get(i).drawnPose(partialTick);
            Quaterniond turn = pose.rotation(new Quaterniond());
            Vector3f up = new Vector3f(0f, 1f, 0f).rotate(new Quaternionf(turn));
            seen[i] = new Deck(at, Ships.toBlocks(pose, at), turn.conjugate(), up);
        }
        decks = seen;
    }

    /**
     * The graph's world space is {@code float} — the rig's matrix is a {@code Matrix4f}, as for every world-space read
     * a skeletal control makes — so where in a block a foot stands is known to a sixteenth only within about a hundred
     * thousand blocks of the origin, and to a half beyond ten million. Play happens in the former; the GameTest world
     * lays its structures out in the latter, which is why the scan itself is in doubles and the tests call
     * {@link #sweepColumn} with exact coordinates.
     */
    @Override
    public boolean sweep(
            Vector3fc start, Vector3fc direction, float length, float radius, Vector3f hitOut, Vector3f normalOut) {
        // the column: the probe's span projected onto the vertical
        double endY = start.y() + (double) direction.y() * length;
        return sweepColumn(
                start.x(), start.z(), Math.max(start.y(), endY), Math.min(start.y(), endY), radius, hitOut, normalOut);
    }

    /**
     * The scan: the highest collision top between {@code top} and {@code bottom} in the column at
     * {@code (x, z)}, and in one to each side by {@code radius} — the highest of the five wins,
     * which is what a sphere sweep does over a small gap.
     */
    public boolean sweepColumn(
            double x, double z, double top, double bottom, float radius, Vector3f hitOut, Vector3f normalOut) {
        asked = true;
        double best = NOTHING;
        double bestX = x;
        double bestZ = z;
        Deck on = null;
        Deck[] ships = decks;
        for (int sample = 0; sample < 5; sample++) {
            double sx = x;
            double sz = z;
            switch (sample) {
                case 1 -> sx += radius;
                case 2 -> sx -= radius;
                case 3 -> sz += radius;
                case 4 -> sz -= radius;
                default -> {}
            }
            if (sample > 0 && radius <= 0f) {
                break;
            }
            double found = highestTop(sx, sz, top, bottom);
            Deck foundOn = null;
            for (Deck deck : ships) {
                double aboard = highestAboard(deck, sx, sz, top, bottom);
                if (aboard > found) {
                    found = aboard;
                    foundOn = deck;
                }
            }
            if (found > best) {
                best = found;
                bestX = sx;
                bestZ = sz;
                on = foundOn;
            }
        }
        if (best == NOTHING) {
            return false;
        }
        hitOut.set((float) bestX, (float) best, (float) bestZ);
        if (on == null) {
            normalOut.set(0f, 1f, 0f);
        } else {
            normalOut.set(on.up);
        }
        return true;
    }

    /**
     * {@link #highestTop} of a ship's blocks. The world's column is a slanted line among them: read in the column of
     * theirs it is in at the height of the feet, then in the one it is in at the top found there.
     */
    private double highestAboard(Deck deck, double x, double z, double top, double bottom) {
        deck.back.transform(along.set(0, -1, 0));
        double falls = -along.y;
        if (falls < LEANS_OVER) {
            return NOTHING;
        }
        deck.back
                .transform(from.set(x - deck.at.x, top - deck.at.y, z - deck.at.z))
                .add(deck.among.x, deck.among.y, deck.among.z);
        double length = top - bottom;
        double lowest = from.y - falls * length;
        double down = Mth.clamp((from.y - deck.among.y) / falls, 0.0, length);
        for (int look = 0; look < 2; look++) {
            double found = highestTop(from.x + along.x * down, from.z + along.z * down, from.y, lowest);
            if (found == NOTHING) {
                return NOTHING;
            }
            down = (from.y - found) / falls;
        }
        return top - down;
    }

    /**
     * One block, read from the worker, with the one race the class note cannot argue away turned into air.
     *
     * <p>The "old block or the new one" argument holds for the bit storage, whose {@code long[]} the game thread swaps
     * as a unit, not for the palette in front of it: {@code PalettedContainer.set} grows the palette with ordinary
     * writes ({@code LinearPalette} writes {@code values[size]}, then {@code size++}) before it writes the storage,
     * and nothing publishes them to this thread. Placing a block of a kind that section never held, on the tick a foot
     * probes it, can hand the reader an id the palette does not admit to having yet
     * ({@code MissingPaletteEntryException} wrapped in a {@code ReportedException}). Read as air: cheaper than a lock,
     * and no worse than a foot on the wrong block for a frame. Uncaught, the throw reaches the parallel evaluator's
     * catch-all, which drops that entity's whole pose for the frame and says so once, ever.
     */
    private BlockState blockAt(BlockPos.MutableBlockPos at) {
        try {
            return level.getBlockState(at);
        } catch (Exception e) {
            return Blocks.AIR.defaultBlockState();
        }
    }

    /**
     * The highest collision top in the column at {@code (x, z)} between {@code top} and {@code bottom}, or
     * {@link #NOTHING}. A surface above {@code top} — the probe starting inside a block — counts as a hit at
     * {@code top}, which is where a sweep that starts penetrating reports.
     */
    private double highestTop(double x, double z, double top, double bottom) {
        int bx = Mth.floor(x);
        int bz = Mth.floor(z);
        float fx = (float) (x - bx);
        float fz = (float) (z - bz);
        int fromY = Mth.floor(top);
        int toY = Mth.floor(bottom);
        for (int y = fromY; y >= toY; y--) {
            pos.set(bx, y, bz);
            BlockState state = blockAt(pos);
            if (state.isAir()) {
                continue;
            }
            double surface;
            if (state.isCollisionShapeFullBlock(level, pos)) {
                surface = y + 1.0;
            } else {
                float within = topWithin(state, fx, fz);
                if (within == NOTHING) {
                    continue;
                }
                surface = y + within;
            }
            if (surface < bottom) {
                return NOTHING;
            }
            return Math.min(surface, top);
        }
        return NOTHING;
    }

    /**
     * The shape's top at {@code (fx, fz)} within its block, 0..1, or {@link #NOTHING}; from the table, or live for a
     * dynamic shape.
     *
     * <p>{@code VoxelShape.max(Axis.Y, a, b)} reads {@code a} as z and {@code b} as x: its "primary" axis is
     * {@code AxisCycle.FORWARD.cycle(Y)}, which is Z. Passed as (x, z) it answers about the transposed spot, which on
     * a stair is the other step.
     */
    private float topWithin(BlockState state, float fx, float fz) {
        if (state.getBlock().hasDynamicShape()) {
            VoxelShape shape = state.getCollisionShape(level, pos);
            return shape.isEmpty() ? NOTHING : (float) shape.max(Direction.Axis.Y, fz, fx);
        }
        float[] tops = TOPS.get(state);
        if (tops == null) {
            tops = TOPS.computeIfAbsent(state, this::bake);
        }
        int cx = Math.min(15, Math.max(0, (int) (fx * 16f)));
        int cz = Math.min(15, Math.max(0, (int) (fz * 16f)));
        return tops[(cz << 4) | cx];
    }

    /** One table per state: the shape's top sampled at the centre of each of its 16×16 cells. */
    private float[] bake(BlockState state) {
        float[] tops = new float[256];
        VoxelShape shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) {
            Arrays.fill(tops, NOTHING);
            return tops;
        }
        for (int cz = 0; cz < 16; cz++) {
            for (int cx = 0; cx < 16; cx++) {
                double top = shape.max(Direction.Axis.Y, (cz + 0.5) / 16.0, (cx + 0.5) / 16.0);
                tops[(cz << 4) | cx] = top == Double.NEGATIVE_INFINITY ? NOTHING : (float) top;
            }
        }
        return tops;
    }

    @Override
    public boolean isOnGround() {
        return grounded;
    }

    @Override
    public boolean hasBody() {
        return true;
    }

    @Override
    public boolean floorLocation(Vector3f dest) {
        // the entity's feet — what the capsule stands on, as Unreal's CurrentFloor.ImpactPoint is
        Vec3 at = feet.get();
        dest.set((float) at.x, (float) at.y, (float) at.z);
        return true;
    }

    @Override
    public Vector3f floorNormal(Vector3f dest) {
        return dest.set(0f, 1f, 0f);
    }

    @Override
    public Vector3f velocity(Vector3f dest) {
        Vec3 perTick = entity == null ? Vec3.ZERO : entity.getDeltaMovement();
        return dest.set((float) perTick.x * 20f, (float) perTick.y * 20f, (float) perTick.z * 20f);
    }

    /** How many block states have a baked table — for the tests. */
    public static int bakedStates() {
        return TOPS.size();
    }
}
