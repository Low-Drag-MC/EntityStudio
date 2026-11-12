package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>Where the collision maths happens</b>, behind an interface this project owns.
 *
 * <p>The implementation is MineBox3D (doc 56 §19) and nothing above this line knows that. Two reasons,
 * and neither is taste:
 *
 * <ul>
 *   <li><b>{@code core} may not name a native type.</b> {@code core/movement} and {@code core/state}
 *       are replayed packages and the architecture guard keeps them clean; a shape that carried a
 *       MineBox3D geometry could not be authored there.</li>
 *   <li><b>The natives may not load.</b> A JNI failure is a dead process rather than an exception. A
 *       body whose colliders cannot be tested must degrade — no hits, one warning — rather than take the
 *       game with it.</li>
 * </ul>
 *
 * <p>⚠️ <b>Everything here is on the level's thread.</b> Transforms may be computed in parallel (the
 * pose evaluation already is), but the world is native, mutable and not concurrent: the write happens
 * once the frame has joined. See {@code CollisionWorld}.
 */
public interface CollisionBackend {

    /** Whether this backend can actually answer anything — false for the degraded one. */
    boolean isAvailable();

    /** What this backend is, for {@code /es collision stats} — and for a degraded one, why. */
    default String describe() {
        return getClass().getSimpleName();
    }

    /**
     * The query volumes of one level on one side.
     *
     * <p>Positions are level positions in doubles: the world measures each shape from its own body, so
     * a volume a million blocks out is as exact as one at spawn.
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
         * Adds a solid shape; null where this world holds none.
         *
         * @param categoryBits what it is, as the physics has it ({@link PhysicsCategories})
         * @param maskBits     what it bumps into
         * @param ignored      the entity it never meets — the one carrying it
         */
        @Nullable
        default Solid addSolid(EsShape shape, long categoryBits, long maskBits, @Nullable Entity ignored) {
            return null;
        }

        /**
         * Everything the shape overlaps where it stands.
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
        List<Object> overlap(
                EsShape shape, double x, double y, double z, Quaternionf rotation, long queryChannel, long targetMask);

        /**
         * Casts from {@code origin} along {@code translation} and reports <b>every</b> volume in the
         * way, nearest first, letting the caller decide per hit whether the cast stops there. Filtered
         * as {@link #overlap}.
         *
         * <p>⚠️ This is what {@code BLOCK} needs and what a nearest-hit cast cannot give. Whether a
         * volume blocks is a property of <i>that volume's response to this query</i>, and two
         * volumes on the same channel may answer differently — so no filter mask can separate them
         * and the decision has to be made per hit, with the owner in hand.
         *
         * <p>{@code shape} may be null for a bare ray. A volume the cast starts inside is met at
         * fraction 0. The sink must not query this world again.
         */
        void castAll(
                @Nullable EsShape shape,
                double ox,
                double oy,
                double oz,
                Quaternionf rotation,
                float tx,
                float ty,
                float tz,
                long queryChannel,
                long targetMask,
                CastSink sink);

        @Override
        void close();
    }

    /** Told about one volume a cast met. */
    @FunctionalInterface
    interface CastSink {

        /**
         * @param owner    whatever was handed to {@code add} — a collider component
         * @param point    where, in the level; live, copy to keep
         * @param normal   the surface's, out of what was met; live, copy to keep
         * @param fraction how far along the cast, {@code [0, 1]}
         * @return whether this hit <b>stops</b> the cast. False carries on past it, which is what
         *         an overlapping volume does.
         */
        boolean hit(Object owner, Vector3d point, Vector3f normal, float fraction);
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

        /** Where the volume is, in the level. */
        void setTransform(double x, double y, double z, Quaternionf rotation);

        void setEnabled(boolean enabled);

        boolean isEnabled();

        @Override
        void close();
    }

    /**
     * <b>A collider's solid shape</b> — physics on and no rigid body over it (doc 56 §21.7 #3): a kinematic body
     * following its object. What it blocks bumps into it and is pushed, an entity it blocks walks into it as a wall, and
     * nothing moves it. No query finds it: the collider's queries are its volume's.
     */
    interface Solid extends AutoCloseable {

        /** There at once: its first place, or one too far to sweep to. */
        void teleport(double x, double y, double z, Quaternionf rotation);

        /** There by the end of the coming step of {@code seconds}, pushing what it meets on the way. */
        void moveTo(double x, double y, double z, Quaternionf rotation, float seconds);

        void setEnabled(boolean enabled);

        /** Whether an entity walking into it may step up onto it ({@link CanBeCharacterBase}). */
        default void setCanCharacterStepUpOn(CanBeCharacterBase stepUpOn) {}

        /** Where the physics has it now, in the level. */
        Vector3d position(Vector3d dest);

        @Override
        void close();
    }

    /** Opens the query world of {@code level}, on its thread, or returns null when this backend has none to give. */
    @Nullable
    World createWorld(Level level);

    /**
     * Whether {@code level} has rigid bodies of its own physics for a query to meet, asked on its thread — so that a
     * level where no collider was ever placed still has its crates found. False off the level's thread.
     */
    default boolean hasRigidBodies(Level level) {
        return false;
    }
}
