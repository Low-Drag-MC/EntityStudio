package com.lowdragmc.entitystudio.core.movement;

import org.joml.Vector3f;

/**
 * The one thing the solver may ask the world to do: move something and say what it hit.
 *
 * <p>An interface, and a single method, because it is the entire hole in the solver's purity. The
 * production implementation is a call to {@code Entity.move(MoverType.SELF, delta)} — so vanilla's
 * collision, step-up, cobweb slowdown, honey, block-entry side effects, footstep sounds and fall
 * damage all keep working, unmodified, and none of it is reimplemented here.
 *
 * <p><b>Rewriting the velocity integrator is the job; rewriting the collider is not.</b> Unreal has
 * to own its sweep because it owns its physics; we would only be reproducing something that already
 * works and then owning the bugs.
 */
@FunctionalInterface
public interface MoveExecutor {

    /**
     * Attempts to move by {@code delta} and reports what actually happened.
     *
     * @param delta   the displacement to attempt, world space, this tick
     * @param out     filled with the achieved displacement and the contact flags
     */
    void sweep(Vector3f delta, SweepResult out);

    /**
     * <b>The same, for a body whose up is {@code up}</b> (doc 43): the contact flags are then about
     * that up — {@code verticalCollision} along it, {@code onGround} for a move down it that was
     * stopped, {@code horizontalCollision} across it.
     *
     * <p>An executor that knows nothing of turned bodies answers against the world's up, which is
     * what this does unless overridden; the one that moves real entities overrides it, since
     * {@code Entity.move} can only stand a body the world's way up.
     *
     * @param delta world space, as for {@link #sweep(Vector3f, SweepResult)}
     */
    default void sweep(Vector3f delta, org.joml.Vector3fc up, SweepResult out) {
        sweep(delta, out);
    }

    /**
     * <b>The carry of a body standing on {@code base}</b> — Unreal's {@code ApplyMovementBaseChange} sweep: through the
     * base itself ({@code MOVECOMP_IgnoreBases}: the base moved first, and met, the body catching up with it would start
     * inside it, be put out of it, and be carried again), stopped by anything else, and nothing but a move — no step, no
     * block touched, no edge backed off from. The default sweeps as any move does, for an executor whose sweep never
     * meets a base.
     */
    default void sweepCarry(
            Vector3f delta,
            org.joml.Vector3fc up,
            @org.jetbrains.annotations.Nullable MovementBase base,
            SweepResult out) {
        sweep(delta, up, out);
    }

    /**
     * <b>How far below the body its floor is</b>, looking no further than {@code maxDistance} —
     * Unreal's {@code UFloorQueryUtils::FindFloor}: a question, which moves nothing.
     *
     * @return the distance down to what the body would stand on, or
     *         {@link Float#POSITIVE_INFINITY} when there is nothing within reach — which is also the
     *         answer of an executor that cannot look, so a body it moves leaves its floor as it
     *         always did
     */
    default float floorBelow(float maxDistance) {
        return Float.POSITIVE_INFINITY;
    }

    /** The same, down a body's own up — see {@link #sweep(Vector3f, org.joml.Vector3fc, SweepResult)}. */
    default float floorBelow(float maxDistance, org.joml.Vector3fc up) {
        return floorBelow(maxDistance);
    }

    /**
     * <b>Whether the body would be free</b> moved by {@code offset} — no block in its way and no fluid in it — moving
     * nothing: vanilla's {@code Entity.isFree}, which its swimmers ask before they climb out of the water.
     *
     * @param offset world space, as for {@link #sweep(Vector3f, SweepResult)}
     * @return false for an executor that cannot look, so a body it moves stays where it always did
     */
    default boolean isFree(Vector3f offset) {
        return false;
    }

    /**
     * <b>Puts the body down onto the floor {@link #floorBelow} found</b>, {@code distance} down —
     * Unreal's {@code TryMoveToAdjustHeightAboveFloor}: a correction of where the move left it and not
     * a move of its own, so the motion the move reported for the tick stands.
     */
    default void putDown(float distance, SweepResult out) {
        sweep(new Vector3f(0f, -distance, 0f), out);
    }

    /** The same, down a body's own up. */
    default void putDown(float distance, org.joml.Vector3fc up, SweepResult out) {
        putDown(distance, out);
    }

    /** What a {@link #sweep} did — the world's answer, not the request. */
    final class SweepResult {
        /** What actually moved. Differs from the request when something was in the way. */
        public final Vector3f moved = new Vector3f();
        /** Something stopped horizontal motion. */
        public boolean horizontalCollision;
        /** Something stopped vertical motion — the floor, or a ceiling. */
        public boolean verticalCollision;
        /** Standing on something after the move. */
        public boolean onGround;

        public void reset() {
            moved.zero();
            horizontalCollision = false;
            verticalCollision = false;
            onGround = false;
        }
    }
}
