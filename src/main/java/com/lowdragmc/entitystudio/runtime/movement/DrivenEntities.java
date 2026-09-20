package com.lowdragmc.entitystudio.runtime.movement;

import net.minecraft.world.entity.Entity;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;

/**
 * <b>"Is an EntityStudio mover in charge of this body?"</b> — the one question vanilla suppression
 * asks, spelled once.
 *
 * <p>Two mixins and one tick guard need the same answer, and the failure mode when they disagree is
 * the worst one available: two things moving one body, which does not throw, does not log, and
 * presents as an entity travelling at roughly twice the speed it is animating at. So the predicate
 * lives here rather than being written out three times.
 *
 * <p>Both halves matter:
 *
 * <ul>
 *   <li><b>A controlling mount.</b> A mount without {@code ESMountFlags.CONTROL} says in as many
 *       words that nothing about the host changes, so a pair of wings on a player observes and
 *       vanilla keeps moving them.</li>
 *   <li><b>Not a passenger.</b> A body in a boat is moved by the boat, through
 *       {@code Entity.rideTick} and {@code travelRidden}, and neither of those is something a
 *       velocity integrator can meaningfully replace. Vanilla draws the same line — {@code aiStep}
 *       hands off to {@code travelRidden} the moment there is a controlling passenger — and getting
 *       it wrong means a player who gets into a boat and is then dragged out of it by their own
 *       mover.</li>
 * </ul>
 */
public final class DrivenEntities {

    private DrivenEntities() {
    }

    public static boolean isDriven(Entity entity) {
        return drivingMover(entity) != null;
    }

    /**
     * The mover in charge of this body, or null.
     *
     * <p>The same predicate as {@link #isDriven}, answering with the thing rather than with a
     * boolean, for the callers that then have to go and find it — asking twice is two lookups and,
     * worse, two chances for the two answers to be about different objects.
     */
    @org.jetbrains.annotations.Nullable
    public static MovementComponent drivingMover(Entity entity) {
        return entity.isPassenger() ? null : ESEntityRuntime.drivingMover(entity);
    }

    /**
     * The controller steering this body, or null — the same two halves as {@link #drivingMover}.
     *
     * <p>⚠️ Passengers are excluded here too, and for a sharper reason than the mover's: a player in
     * a boat is being moved by the boat, so a move lock on them would gate a push nothing is making,
     * and something waiting to release it would be holding a lock that never did anything.
     */
    @org.jetbrains.annotations.Nullable
    public static com.lowdragmc.entitystudio.runtime.control.ControllerComponent drivingController(
            Entity entity) {
        return entity.isPassenger() ? null : ESEntityRuntime.drivingController(entity);
    }
}
