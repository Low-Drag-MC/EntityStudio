package com.lowdragmc.entitystudio.runtime.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.world.phys.HitResult;
import org.junit.jupiter.api.Test;

/**
 * Which vanilla interaction a click is about to perform, and which perspectives a context is live in.
 *
 * <p>Both are pure functions and both are the kind that is wrong silently. The click mapping is read at the one
 * moment a click can still be stopped ({@code ESClientInput.onInteractionKey}), from the hit result vanilla is about
 * to branch on — so a mapping that confused a block with an entity would suppress the wrong half of the left button,
 * and the author would report "attacking is off but blocks still break" with nothing in the log.
 *
 * <p>The filter is worse: it decides whether a whole context is live, so getting it wrong takes a prefab's keys away
 * in one perspective and hands the left button back to vanilla in the other.
 */
class VanillaInteractionTest {

    // ---- what a click means ----

    /**
     * Left click is three different interactions and the hit result is the only thing that says which. Vanilla fires
     * its click event before it looks at the hit result, which is what makes this separation possible at all — and
     * what makes it ours to get right.
     */
    @Test
    void aLeftClickIsBreakingAttackingOrSwingingAtNothing() {
        assertEquals(VanillaInteraction.BREAK_BLOCK, VanillaInteraction.forAttack(HitResult.Type.BLOCK));
        assertEquals(VanillaInteraction.ATTACK_ENTITY, VanillaInteraction.forAttack(HitResult.Type.ENTITY));
        assertEquals(VanillaInteraction.SWING_AT_NOTHING, VanillaInteraction.forAttack(HitResult.Type.MISS));
    }

    /** Right click likewise: a block, a mob, or the item in hand. */
    @Test
    void aRightClickIsAtABlockAtAMobOrAtNothing() {
        assertEquals(VanillaInteraction.USE_BLOCK, VanillaInteraction.forUse(HitResult.Type.BLOCK));
        assertEquals(VanillaInteraction.INTERACT_ENTITY, VanillaInteraction.forUse(HitResult.Type.ENTITY));
        assertEquals(VanillaInteraction.USE_ITEM, VanillaInteraction.forUse(HitResult.Type.MISS));
    }

    /**
     * No hit result at all is a miss, not a crash and not a block. {@code Minecraft.hitResult} really is null on the
     * first tick of a world — vanilla logs about it and carries on as a miss — and this runs on every click, so the
     * branch is reached in production far more often than it looks.
     */
    @Test
    void nothingUnderTheCursorIsAMiss() {
        assertEquals(VanillaInteraction.SWING_AT_NOTHING, VanillaInteraction.forAttack(null));
        assertEquals(VanillaInteraction.USE_ITEM, VanillaInteraction.forUse(null));
    }

    /**
     * Every interaction has its own translation key, and no two share one. {@code LangCoverageTest} proves each key
     * resolves; what it cannot see is two constants carrying the same key, which would draw two checkboxes with one
     * label and leave an author unable to tell which interaction they just turned off.
     */
    @Test
    void everyInteractionHasItsOwnLabel() {
        Set<String> labels = new HashSet<>();
        for (VanillaInteraction interaction : VanillaInteraction.values()) {
            assertTrue(
                    interaction.label().startsWith("es.input.suppress."),
                    interaction + " is labelled " + interaction.label());
            assertTrue(labels.add(interaction.label()), interaction + " shares its label with another interaction");
        }
    }

    // ---- which perspectives a context is live in ----

    @Test
    void anyIsLiveEverywhereIncludingWhereThereIsNoCamera() {
        for (ViewPerspective perspective : ViewPerspective.values()) {
            assertTrue(PerspectiveFilter.ANY.matches(perspective), "ANY has to match " + perspective);
        }
    }

    /**
     * "Third person" means either detached view. The mirror view (F5 twice) is a third-person camera by every
     * property an author cares about, and a filter that only matched the ordinary one would silently drop a
     * character's whole control scheme on the second press of F5.
     */
    @Test
    void thirdPersonMeansBothDetachedViews() {
        assertTrue(PerspectiveFilter.THIRD_PERSON.matches(ViewPerspective.THIRD_PERSON_BACK));
        assertTrue(PerspectiveFilter.THIRD_PERSON.matches(ViewPerspective.THIRD_PERSON_FRONT));
        assertFalse(PerspectiveFilter.THIRD_PERSON.matches(ViewPerspective.FIRST_PERSON));

        assertTrue(PerspectiveFilter.FIRST_PERSON.matches(ViewPerspective.FIRST_PERSON));
        assertFalse(PerspectiveFilter.FIRST_PERSON.matches(ViewPerspective.THIRD_PERSON_BACK));
        assertFalse(PerspectiveFilter.FIRST_PERSON.matches(ViewPerspective.THIRD_PERSON_FRONT));
    }

    /**
     * Where there is no camera — a server, a fixture, a document in the editor — only {@code ANY} is live. Treating
     * "no camera" as first person would make a first-person filter match on a dedicated server, which is the one place
     * the question has no answer.
     */
    @Test
    void noCameraMatchesNothingButAny() {
        assertFalse(PerspectiveFilter.FIRST_PERSON.matches(ViewPerspective.NONE));
        assertFalse(PerspectiveFilter.THIRD_PERSON.matches(ViewPerspective.NONE));
        assertTrue(PerspectiveFilter.ANY.matches(ViewPerspective.NONE));
        assertFalse(ViewPerspective.NONE.isFirstPerson());
        assertFalse(ViewPerspective.NONE.isThirdPerson());
    }
}
