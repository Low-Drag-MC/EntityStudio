package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.wind.WindQuery;
import com.lowdragmc.entitystudio.core.wind.WindSample;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSources;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What a pose source's post-pose stages ({@link PoseSourceComponent.PostPoseStage}) are told on the render thread
 * about the frame — the half of a simulation that reads the world (doc 72 §4.3): where the tree is in the level, the
 * gravity, the wind, and whether the body jumped or was away. Worked out once per source per frame, however many stages
 * it has, and only when it has any; one copy for every kind of pose source.
 *
 * <p>The simulation space it describes is the level's axes with its origin where the tree stands this frame, in
 * doubles, so a float stays precise however far out the body is.
 */
public final class PostPoseFrame {

    /** Blocks a host moves in one tick past which it is taken to have been teleported. */
    public static final double TELEPORT_DISTANCE = 8.0;

    /** The frame's time; 0 while the tree is not playing */
    public float deltaSeconds;

    public float partialTicks;
    /** The tree's root space into the simulation's */
    public final Matrix4f treeToSim = new Matrix4f();
    /** Where the simulation's origin is in the level: the tree's place this frame */
    public double originX, originY, originZ;
    /** Blocks per second squared, level axes */
    public final Vector3f gravity = new Vector3f();
    /**
     * What the wind is asked of this frame (doc 72 §4.8): the level's wind sources, an editor preview's own wind in no
     * level, or still air. Each cloth asks it once a frame where its own renderer's object is ({@link #windAt}).
     */
    public WindQuery windQuery = WindQuery.NONE;

    private final WindSample windSample = new WindSample();
    private final Vector3f windPoint = new Vector3f();
    /** The body jumped since the last tick: its mover said so, or it moved further in a tick than anything walks */
    public boolean teleported;
    /** Frames went by without this source being updated (nobody was looking), so what hangs off it is stale */
    public boolean resumed;
    /**
     * The size bracket the body is in this frame, as its source's skeletal controls see it: 0 for the ones filling the
     * screen ({@link PoseSourceComponent#sizeBracket})
     */
    public int sizeBracket;

    private final Tracker tracker = new Tracker();
    private final Quaternionf turn = new Quaternionf();

    /**
     * The wind at a point of the tree — its root space — in blocks per second along the level's axes, into {@code out}:
     * the point carried into the level as the tree stands this frame and asked of {@link #windQuery}. Render thread;
     * allocates nothing.
     *
     * @implNote Unreal's {@code GetWindForCloth_GameThread} ({@code SkeletalMeshComponentPhysics.cpp:3240-3264}): the
     *     scene's wind at the component's origin, direction times speed. The cloth's renderer here asks at its own
     *     object, the component it is.
     */
    public Vector3f windAt(float x, float y, float z, Vector3f out) {
        treeToSim.transformPosition(x, y, z, windPoint);
        windQuery.windAt(originX + windPoint.x, originY + windPoint.y, originZ + windPoint.z, windSample);
        return windSample.velocity(out);
    }

    void capture(
            @Nullable PrefabInstance tree,
            float deltaSeconds,
            float gravityDown,
            boolean resumed,
            int sizeBracket,
            @Nullable MovementComponent mover,
            @Nullable WindQuery previewWind) {
        this.deltaSeconds = deltaSeconds;
        this.resumed = resumed;
        this.sizeBracket = sizeBracket;
        partialTicks = FrameTime.partialTicks();
        gravity.set(0, -gravityDown, 0);
        Entity host = tree == null ? null : tree.host();
        if (host != null) {
            originX = Mth.lerp(partialTicks, host.xo, host.getX());
            originY = Mth.lerp(partialTicks, host.yo, host.getY());
            originZ = Mth.lerp(partialTicks, host.zo, host.getZ());
        } else if (tree != null && tree.isPlaced()) {
            Vec3 placed = tree.placedPosition();
            originX = placed.x;
            originY = placed.y;
            originZ = placed.z;
        } else {
            originX = originY = originZ = 0;
        }
        if (tree == null) {
            treeToSim.identity();
        } else {
            tree.hostToWorld(treeToSim, partialTicks, originX, originY, originZ, turn);
        }
        // an editor's preview wind stands in for the level's, which a tree with no entity under it in an editor has
        // none
        // of
        windQuery = previewWind != null && host == null
                ? previewWind
                : WindSources.query(tree == null ? null : tree.level());
        teleported = tracker.sample(
                host == null ? Integer.MIN_VALUE : host.tickCount,
                host == null ? 0 : host.getX(),
                host == null ? 0 : host.getY(),
                host == null ? 0 : host.getZ(),
                mover == null ? Integer.MIN_VALUE : mover.teleports());
    }

    /**
     * The jump rules, by themselves: the same two a blueprint's Rigid Body nodes are reset by. An entity moves per tick,
     * so its place is sampled once a tick, at the tick; a jump of any length its mover reports counts too.
     */
    public static final class Tracker {

        private int sampledTick = Integer.MIN_VALUE;
        private boolean sampled;
        private double lastX, lastY, lastZ;
        private int teleports = Integer.MIN_VALUE;

        /**
         * @param tick      the host's tick count; {@link Integer#MIN_VALUE} for a tree with no host, which is moved when
         *                  it is moved and has no ticks to compare
         * @param teleports the host mover's teleport count, {@link Integer#MIN_VALUE} for none
         * @return whether the body jumped since the last call that sampled
         */
        public boolean sample(int tick, double x, double y, double z, int teleports) {
            boolean jumped = false;
            if (tick != Integer.MIN_VALUE && tick != sampledTick) {
                double dx = x - lastX, dy = y - lastY, dz = z - lastZ;
                jumped = sampled && dx * dx + dy * dy + dz * dz > TELEPORT_DISTANCE * TELEPORT_DISTANCE;
                lastX = x;
                lastY = y;
                lastZ = z;
                sampled = true;
                sampledTick = tick;
            }
            jumped |= teleports != this.teleports
                    && this.teleports != Integer.MIN_VALUE
                    && teleports != Integer.MIN_VALUE;
            this.teleports = teleports;
            return jumped;
        }
    }
}
