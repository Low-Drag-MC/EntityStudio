package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.wind.WindQuery;
import com.lowdragmc.entitystudio.core.wind.WindSample;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.wind.WindSources;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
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

    /**
     * Blocks a host is put from where it was, off its own tick, past which it is taken to have been teleported however
     * short the way ({@link Tracker#put}). Less is a host set right by a little, or set every frame along its way (a
     * sequence moving it), which the body's motion carries as any move.
     */
    public static final double PUT_DISTANCE = 0.5;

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
    /**
     * The body jumped lately: its mover said so, it moved further in a tick than anything walks, or it was put somewhere
     * rather than moved there — a teleport, on or off a mount, into or out of bed ({@link Tracker#put})
     */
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
        int tick = host == null ? Integer.MIN_VALUE : host.tickCount;
        teleported = tracker.sample(
                tick,
                host == null ? 0 : host.getX(),
                host == null ? 0 : host.getY(),
                host == null ? 0 : host.getZ(),
                mover == null ? Integer.MIN_VALUE : mover.teleports());
        teleported |= host != null
                && tracker.put(
                        tick,
                        host.getX(),
                        host.getY(),
                        host.getZ(),
                        host.xo,
                        host.yo,
                        host.zo,
                        host.getVehicle(),
                        host instanceof LivingEntity living && living.isSleeping());
    }

    /**
     * The jump rules, by themselves: the same two a blueprint's Rigid Body nodes are reset by. An entity moves per tick,
     * so its place is sampled once a tick, at the tick; a jump of any length its mover reports counts too. And a body
     * put somewhere ({@link #put}), watched frame by frame.
     */
    public static final class Tracker {

        private int sampledTick = Integer.MIN_VALUE;
        private boolean sampled;
        private double lastX, lastY, lastZ;
        private int teleports = Integer.MIN_VALUE;

        // ---- what the last frame saw of the body, for one put somewhere ----
        private boolean seen;
        private int seenTick;
        private double seenX, seenY, seenZ, seenXo, seenYo, seenZo;

        @Nullable
        private Object seenVehicle;

        private boolean seenSleeping;
        /** The last tick whose frames are still a put's: the tick after the one it was seen in */
        private int putThrough = Integer.MIN_VALUE;

        /**
         * Whether the body was put somewhere rather than moved there, lately: on or off a mount, into or out of bed, or
         * its place changed between two frames by something other than its own tick — vanilla's teleports and its
         * dismount set the place it is drawn eased from along with its place, a passenger's seat or a sleeper's bed
         * sets its place alone — by more than {@link PostPoseFrame#PUT_DISTANCE}. Within a tick nothing moves an
         * entity, and a tick starts by easing it from where the last one left it: anything else put it there. It is
         * drawn there within the tick, at once or eased over the rest of it, so it counts until the tick after has been
         * drawn. Called once a frame; frames a tick or more apart compare nothing.
         *
         * @param tick    the host's tick count; {@link Integer#MIN_VALUE} for a tree with no host
         * @param vehicle what it rides, compared by identity
         * @implNote Unreal leaves a teleport to the game ({@code ForceClothNextUpdateTeleport}), and its body's own jump
         *     rule to a distance a frame: one a little short of it still flings what hangs off the body, as a few blocks
         *     put off in one frame are felt as a hundred blocks a second.
         */
        public boolean put(
                int tick,
                double x,
                double y,
                double z,
                double xo,
                double yo,
                double zo,
                @Nullable Object vehicle,
                boolean sleeping) {
            if (tick == Integer.MIN_VALUE) {
                seen = false;
                return false;
            }
            boolean put = false;
            if (seen) {
                if (vehicle != seenVehicle || sleeping != seenSleeping) {
                    put = true;
                } else if (tick == seenTick) {
                    put = far(x - seenX, y - seenY, z - seenZ) || far(xo - seenXo, yo - seenYo, zo - seenZo);
                } else if (tick == seenTick + 1) {
                    put = far(xo - seenX, yo - seenY, zo - seenZ);
                }
            }
            if (put) {
                putThrough = tick + 1;
            }
            seen = true;
            seenTick = tick;
            seenX = x;
            seenY = y;
            seenZ = z;
            seenXo = xo;
            seenYo = yo;
            seenZo = zo;
            seenVehicle = vehicle;
            seenSleeping = sleeping;
            return putThrough != Integer.MIN_VALUE && tick <= putThrough && tick >= putThrough - 1;
        }

        private static boolean far(double dx, double dy, double dz) {
            return dx * dx + dy * dy + dz * dz > PUT_DISTANCE * PUT_DISTANCE;
        }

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
