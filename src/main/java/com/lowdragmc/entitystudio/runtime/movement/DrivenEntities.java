package com.lowdragmc.entitystudio.runtime.movement;

import com.lowdragmc.entitystudio.runtime.entity.ESEntityInstances;
import net.minecraft.world.entity.Entity;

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
 *   <li><b>A driving mount.</b> {@code ESMountPolicy.ADDITIVE} says in as many words that nothing
 *       about the host changes, so a pair of wings on a player observes and vanilla keeps moving
 *       them. Only {@code MODIFY} and {@code REPLACE_RENDER} take over.</li>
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
        return entity.isPassenger() ? null : ESEntityInstances.drivingMover(entity);
    }
}
