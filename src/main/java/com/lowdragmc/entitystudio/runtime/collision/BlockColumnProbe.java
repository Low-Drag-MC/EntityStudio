package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.animgraph.control.GroundProbe;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * <b>The ground under a foot, read off the blocks</b> — Foot Placement's {@link GroundProbe} in a
 * level: Unreal's sphere sweep becomes a scan down the column of blocks under the foot for the
 * highest collision top between the probe's start and its end, and the movement component's floor
 * becomes the entity's own feet. Doc 36 §3.4 and §7 Q1.
 *
 * <h2>⚠️ Runs on the evaluation worker, and why that is allowed</h2>
 *
 * <p>Foot Placement evaluates where the rest of the graph does — off the game thread — and this
 * reads the level from there, which is the one thing doc 36 §7 Q1 asked to be sure of. The path is
 * {@code Level.getBlockState} → {@code ClientChunkCache.getChunk} → {@code LevelChunk.getBlockState}
 * → {@code PalettedContainer.get}, and every step of it is a plain read of state the game thread
 * replaces wholesale rather than mutates in place: the chunk storage is an
 * {@code AtomicReferenceArray}, the container's {@code data} is {@code volatile} and swapped as a
 * unit on every resize, and {@code get} takes no lock ({@code PalettedContainer.acquire} guards the
 * writes only). A read that races a write sees either the old block or the new one, never a torn
 * one — and a foot planted on the wrong block for a frame is the whole of the harm.
 *
 * <p>⚠️ That argument covers the <b>bit storage</b>, not the <b>palette</b> in front of it: growing
 * the palette is ordinary writes, ordered before the storage write but published to nobody, so a
 * racing reader can be handed an id the palette does not yet admit to having. {@link #blockAt} says
 * what is done about it. The two readings of the entity — {@code floorLocation} and
 * {@code velocity} — are safe for the same reason as the chunk array: {@code Vec3} is final all the
 * way down and the game thread replaces it whole.
 *
 * <p>⚠️ The <b>server</b> chunk source is not like that: off its thread it parks the caller on the
 * main thread and allocates a future to do it. So this probe is installed for a client level only
 * ({@code AnimationBlueprintComponent}); a server-side graph keeps {@link GroundProbe#NONE}.
 *
 * <h2>⚠️ Zero allocation, and where Minecraft would have allocated</h2>
 *
 * <p>{@code VoxelShape.max(axis, x, z)} — the one query that answers "how high is this shape at this
 * spot", which is what tells the lower step of a stair from the upper — captures a lambda for its
 * binary search and, on every cube-grid shape (a slab), builds a {@code CubePointRange} to read its
 * coordinates through. Neither survives per foot per frame. So the tops of a partial block's shape
 * are baked once per {@link BlockState} into a 16×16 table ({@link #TOPS}) and read from it
 * thereafter; a full cube answers without touching its shape at all
 * ({@code isCollisionShapeFullBlock}, a cached flag), air answers before that. The table is a
 * {@code ConcurrentHashMap} because workers race to fill it; a miss allocates once, a hit never.
 * A block whose shape depends on where it is ({@code hasDynamicShape}) is asked live.
 *
 * <p>The sweep radius is honoured as five columns — the centre and one to each side — and the
 * highest hit wins, which is what a sphere sweep does over a small gap.
 */
public final class BlockColumnProbe implements GroundProbe {

    /** How high a shape reaches at each of 16×16 spots in its block, {@code -∞} where it has nothing. */
    private static final ConcurrentHashMap<BlockState, float[]> TOPS = new ConcurrentHashMap<>();

    private static final float NOTHING = Float.NEGATIVE_INFINITY;

    /** The body the probe stands for; null for a prefab put in the level by itself, which only has {@link #feet}. */
    @Nullable
    private final Entity entity;

    private final Supplier<Vec3> feet;
    private final Level level;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    /** See {@link #setGrounded}: written by the game thread once a frame, read by the worker. */
    private volatile boolean grounded;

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
     * Whether the body stands on something, as of this frame — the answer {@link #isOnGround} gives
     * the worker until the next one.
     *
     * <p>⚠️ Unreal asks the movement component ({@code IsMovingOnGround()}: the mode is Walking),
     * never the physics flag, and so must this. Vanilla's {@code onGround} on a client's copy of a
     * body the mover moves is a tick older than the mover's own state and, measured, false on nine
     * frames in ten of a walk — it is broadcast by the chunk map before the entity ticks, and the
     * mover's channel carries the real one ({@code CharacterMoveBlock.grounded}, drawn with the rest
     * of that frame — {@code MovementComponent.presentReplicated}). Read that flag and the node hands the feet back to the animation
     * for most of every stride; the staircase scenario counts the frames. The host snapshots the
     * mover's answer here on the game thread ({@code AnimationBlueprintComponent}), because the
     * mover's state is a block the game thread swaps and not a thing to peek at from a worker.
     */
    public void setGrounded(boolean grounded) {
        this.grounded = grounded;
    }

    /**
     * ⚠️ The graph's world space is {@code float} — the rig's matrix is a {@code Matrix4f}, as it is
     * for every world-space read a skeletal control makes — so where in a block a foot stands is
     * known to a sixteenth only within about a hundred thousand blocks of the origin, and to a
     * half beyond ten million. Play happens in the former; the GameTest world lays its structures
     * out in the latter, which is why the scan itself is in doubles and the tests call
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
        double best = NOTHING;
        double bestX = x;
        double bestZ = z;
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
            if (found > best) {
                best = found;
                bestX = sx;
                bestZ = sz;
            }
        }
        if (best == NOTHING) {
            return false;
        }
        hitOut.set((float) bestX, (float) best, (float) bestZ);
        normalOut.set(0f, 1f, 0f);
        return true;
    }

    /**
     * The highest collision top in the column at {@code (x, z)} between {@code top} and
     * {@code bottom}, or {@link #NOTHING}. A surface above {@code top} — the probe starting inside a
     * block — counts as a hit at {@code top}, which is where a sweep that starts penetrating reports.
     */
    /**
     * One block, read from the worker, with the one race the class note cannot argue away turned
     * into air.
     *
     * <p>⚠️ The "old block or the new one, never a torn one" argument holds for the bit storage,
     * whose {@code long[]} the game thread swaps as a unit. It does <b>not</b> hold for the palette
     * in front of it: {@code PalettedContainer.set} grows the palette with ordinary writes
     * ({@code LinearPalette} writes {@code values[size]} and then {@code size++}) before it writes
     * the storage, and nothing publishes those writes to this thread. Placing a block of a kind that
     * section has never held, on the tick a foot is probing it, can hand the reader an id the
     * palette does not admit to having yet — {@code MissingPaletteEntryException}, wrapped into a
     * {@code ReportedException}. Cheaper than a lock, and no worse than a foot on the wrong block
     * for a frame: read it as air. Without this the throw escapes to the parallel evaluator's
     * catch-all, which drops that entity's whole pose for the frame and says so once, ever.
     */
    private BlockState blockAt(BlockPos.MutableBlockPos at) {
        try {
            return level.getBlockState(at);
        } catch (Exception e) {
            return Blocks.AIR.defaultBlockState();
        }
    }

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
     * The shape's top at {@code (fx, fz)} within its block, 0..1, or {@link #NOTHING}; from the table, or live for a dynamic shape.
     *
     * <p>⚠️ {@code VoxelShape.max(Axis.Y, a, b)} reads {@code a} as <b>z</b> and {@code b} as x: its
     * "primary" axis is {@code AxisCycle.FORWARD.cycle(Y)}, which is Z. Passed as (x, z) it answers
     * about the transposed spot, which on a stair is the other step.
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
