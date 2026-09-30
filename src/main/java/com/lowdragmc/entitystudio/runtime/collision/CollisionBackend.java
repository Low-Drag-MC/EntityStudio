package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>Where the collision maths happens</b>, behind an interface this project owns.
 *
 * <p>The implementation is Box3D (doc 28 §6) and nothing above this line knows that. Two reasons,
 * and neither is taste:
 *
 * <ul>
 *   <li><b>{@code core} may not name a native type.</b> {@code core/movement} and {@code core/state}
 *       are replayed packages and the architecture guard keeps them clean; a shape that carried a
 *       {@code B3Capsule} could not be authored there.</li>
 *   <li><b>The natives may not load.</b> There is no linux-arm64 build upstream, and a JNI failure
 *       is a dead process rather than an exception. A body whose colliders cannot be tested must
 *       degrade — no hits, one warning — rather than take the game with it.</li>
 * </ul>
 *
 * <p>⚠️ <b>Everything here is main-thread.</b> Transforms may be computed in parallel (the pose
 * evaluation already is), but the world is native, mutable and not concurrent: the write happens
 * once the frame has joined. See {@code CollisionWorld}.
 */
public interface CollisionBackend {

    /**
     * <b>Every call into a backend holds this.</b>
     *
     * <p>⚠️ <b>Measured, not assumed, and it is a correction.</b> The design said each world could be
     * used from the thread that owns it, on the reading that a physics library keeps its state per
     * world. Box3D does not: a single-player game — one process, a client level on the render thread
     * and a server level on the server thread, one world each — took the JVM down with an access
     * violation inside {@code b2CreateWorld}, and then again inside {@code SetTransform} on two
     * different worlds at once. Whatever is shared (the world table at least, and evidently more) is
     * not guarded on the native side.
     *
     * <p>The cost is nothing this layer will notice: a query world is a few hundred kinematic bodies
     * written once a tick and asked a question when somebody swings, not a solver running flat out.
     * {@code CollisionWorld}'s per-thread rule stays as well — it catches the <i>logic</i> error of
     * writing a volume from a worker, which a lock would silently make "work" while still being a
     * body placed from the wrong pose.
     */
    Object NATIVE = new Object();

    /** Whether this backend can actually answer anything — false for the degraded one. */
    boolean isAvailable();

    /** What this backend is, for {@code /es collision stats} — and for a degraded one, why. */
    default String describe() {
        return getClass().getSimpleName();
    }

    /**
     * A world of query volumes, one per level per side.
     *
     * <p>Never stepped: the broad-phase tree is updated when a body's transform is written, so a
     * cast is answerable without simulating anything. That is what makes the query world free when
     * nobody is fighting, and what keeps contact solving — the one part of a physics engine with
     * persistent state — out of a path that has to agree between two machines.
     */
    interface World extends AutoCloseable {

        /**
         * Adds a volume and hands back the handle that moves it.
         *
         * @param categoryBits what this volume <i>is</i>  — one {@code CollisionChannels} bit
         * @param maskBits     what it is willing to be tested against
         * @param owner        opaque, handed back on every hit — the collider component
         */
        Body add(EsShape shape, long categoryBits, long maskBits, Object owner);

        /**
         * Casts a ray, nearest hit first, against everything both filters admit.
         *
         * <p>⚠️ <b>Two masks, and a query that passes only one of them is half a filter.</b> A hit
         * needs both directions to agree, exactly as Unreal's does:
         *
         * <pre>
         *   queryChannel &amp; volume.maskBits   — the volume responds to this kind of query
         *   volume.categoryBits &amp; targetMask — the query wanted this kind of volume
         * </pre>
         *
         * <p>Without the first, a collider's response table has no effect on anything: every query
         * would admit every volume that merely wanted admitting, and "this hurt box ignores camera
         * traces" would be a setting that did nothing. That was true here until a test asked for it
         * from the other side.
         *
         * @param queryChannel what is doing the asking — a sword's {@code es:attack}. {@code ~0} for
         *                     a query that is nothing in particular and wants no response filtering.
         * @param targetMask   which channels of volume to consider — an attack looking for
         *                     {@code es:hurt}
         */
        @Nullable
        Hit castRay(Vector3f origin, Vector3f translation, long queryChannel, long targetMask);

        /**
         * Sweeps a shape along {@code translation} — what an attack window does between two poses,
         * so a fast swing cannot step over a body. Filtered as {@link #castRay}.
         */
        @Nullable
        Hit castShape(EsShape shape, Vector3f origin, Quaternionf rotation, Vector3f translation,
                      long queryChannel, long targetMask);

        /** Everything the shape overlaps where it stands. Filtered as {@link #castRay}. */
        java.util.List<Object> overlap(EsShape shape, Vector3f origin, Quaternionf rotation,
                                       long queryChannel, long targetMask);

        /**
         * Casts and reports <b>every</b> volume in the way, letting the caller decide per hit
         * whether the cast stops there.
         *
         * <p>⚠️ This is what {@code BLOCK} needs and what a nearest-hit cast cannot give. Whether a
         * volume blocks is a property of <i>that volume's response to this query</i>, and two
         * volumes on the same channel may answer differently — so no filter mask can separate them
         * and the decision has to be made per hit, with the owner in hand.
         *
         * <p>{@code shape} may be null for a bare ray. Hits arrive roughly nearest-first and the
         * cast is clipped as the sink accepts them, so a sink that stops on the first blocker sees
         * only what was in front of it.
         *
         * <p>⚠️ The sink runs <b>inside</b> the native call. It must not query this world again.
         */
        void castAll(@Nullable EsShape shape, Vector3f origin, Quaternionf rotation,
                     Vector3f translation, long queryChannel, long targetMask, CastSink sink);

        @Override
        void close();
    }

    /** Told about one volume a cast met. */
    @FunctionalInterface
    interface CastSink {

        /**
         * @param owner    whatever was handed to {@code add} — a collider component
         * @param fraction how far along the cast, {@code [0, 1]}
         * @return whether this hit <b>stops</b> the cast. False carries on past it, which is what
         *         an overlapping volume does.
         */
        boolean hit(Object owner, Vector3f point, Vector3f normal, float fraction);
    }

    /**
     * One volume in a world.
     *
     * <p>⚠️ <b>{@link #setEnabled} is the pose-validity rule, not an optimisation.</b> A collider
     * bound to a bone only has a place to be while a pose exists — and on a server that is only
     * while a montage plays ({@code ServerPoseEvaluation}). A body left in the world the rest of the
     * time sits at the bind pose, and an arrow hits a sword that is not there. So the rule is: no
     * valid transform this tick, no body in the world this tick.
     */
    interface Body extends AutoCloseable {

        void setTransform(Vector3f position, Quaternionf rotation);

        void setEnabled(boolean enabled);

        boolean isEnabled();

        @Override
        void close();
    }

    /** What a query found: whose volume, where, and how far along the cast. */
    record Hit(Object owner, Vector3f point, Vector3f normal, float fraction) {
    }

    /** Opens a world, or returns null when this backend has none to give. */
    @Nullable
    World createWorld();
}
