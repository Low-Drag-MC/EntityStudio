package com.lowdragmc.entitystudio.core.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * {@link NotifyEvent}: Unreal's defaults, and the rule that instant-or-window is the
 * <b>type's</b> word rather than the duration's.
 */
class NotifyEventTest {

    @Test
    void anInstantHasUnrealsDefaults() {
        NotifyEvent event = NotifyEvent.instant(3, 0.5f, 2, new TestNotifies.Named("a"));
        assertEquals(3, event.id());
        assertEquals(0.5f, event.time());
        assertEquals(0f, event.duration());
        assertEquals(2, event.track());
        assertFalse(event.isState());
        assertEquals("a", event.label());
        assertEquals(1e-4f, event.triggerWeightThreshold(), "Unreal's ZERO_ANIMWEIGHT_THRESH");
        assertEquals(1f, event.triggerChance());
        assertTrue(event.triggerOnDedicatedServer());
        assertFalse(event.triggerOnFollower());
        assertEquals(NotifyTickType.QUEUED, event.tickType());
        assertTrue(event.fireInEditor());
        assertFalse(event.isBranchingPoint());
    }

    /** Unreal's NotifyColor: the type's until the author picks one, and 0 hands it back. */
    @Test
    void theColourIsTheTypesUntilTheAuthorPicksOne() {
        // the literal, not event.type().color(): asking the type what the fallback is and then
        // asserting the fallback is the type's would pass whatever either of them said
        NotifyEvent event = TestNotifies.point(0.5f, "a");
        assertEquals(0, event.color());
        assertEquals(0xFFFFC8C8, event.effectiveColor(), "Unreal's instant default, FColor(255,200,200)");
        NotifyEvent painted = event.withColor(0xFF112233);
        assertEquals(0xFF112233, painted.effectiveColor());
        assertEquals(0xFFFFC8C8, painted.withColor(0).effectiveColor(), "and 0 hands it back");
    }

    @Test
    void theDefaultWeightThresholdIsTheGraphsRelevancyEpsilon() {
        assertEquals(
                com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode.RELEVANCY_EPS,
                NotifyEvent.DEFAULT_WEIGHT_THRESHOLD);
    }

    /** The type decides. A state type with no duration gets Persona's minimum; an instant type sheds any. */
    @Test
    void instantOrWindowIsTheTypesWordAndTheDurationFollows() {
        NotifyEvent window = NotifyEvent.state(1, 0.2f, 0.3f, 0, new TestNotifies.NamedState("w"));
        assertTrue(window.isState());
        assertEquals(0.5f, window.endTime(), 1e-6f);

        NotifyEvent squashed = window.withDuration(0f);
        assertTrue(squashed.isState(), "still a window: the type says so");
        assertEquals(NotifyEvent.MIN_STATE_DURATION, squashed.duration(), 1e-6f);

        NotifyEvent instant = NotifyEvent.of(2, 0.2f, 0.3f, 0, new TestNotifies.Named("p"));
        assertFalse(instant.isState());
        assertEquals(0f, instant.duration(), "an instant type has no width whatever was asked");
        assertEquals(0.2f, instant.endTime(), 1e-6f);
    }

    @Test
    void swappingTheInstanceRenormalisesTheDuration() {
        NotifyEvent instant = TestNotifies.point(0.5f, "p");
        NotifyEvent asWindow = instant.withInstance(new TestNotifies.NamedState("w"));
        assertTrue(asWindow.isState());
        assertEquals(NotifyEvent.MIN_STATE_DURATION, asWindow.duration(), 1e-6f);
        assertEquals(instant.id(), asWindow.id(), "the id is the event's, not the notify's");
    }

    @Test
    void theLabelFallsBackToTheTypeId() {
        NotifyEvent unnamed = TestNotifies.point(0.5f, new TestNotifies.Recording());
        assertEquals("es_test:recording", unnamed.label());
        NotifyEvent named = TestNotifies.point(0.5f, new TestNotifies.Recording("slash"));
        assertEquals("slash", named.label());
    }

    @Test
    void invalidValuesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> NotifyEvent.of(1, 0.5f, 0f, 0, null));
        assertThrows(
                IllegalArgumentException.class, () -> NotifyEvent.instant(-1, 0.5f, 0, new TestNotifies.Named("a")));
        assertThrows(
                IllegalArgumentException.class, () -> NotifyEvent.instant(1, -0.5f, 0, new TestNotifies.Named("a")));
        assertThrows(
                IllegalArgumentException.class, () -> NotifyEvent.instant(1, 0.5f, -1, new TestNotifies.Named("a")));
        assertThrows(IllegalArgumentException.class, () -> TestNotifies.point(0.5f, "a")
                .withTriggerChance(1.5f));
    }

    @Test
    void aBranchingPointIsTheAuthorsWordOrTheTypesNature() {
        NotifyEvent plain = TestNotifies.point(0.5f, "a");
        assertFalse(plain.isBranchingPoint());
        assertTrue(plain.withTickType(NotifyTickType.BRANCHING_POINT).isBranchingPoint());
        assertTrue(
                TestNotifies.point(0.5f, new TestNotifies.MontageOnly()).isBranchingPoint(),
                "a Montage Notify is one whether or not the author said so");
    }

    /** An unknown type keeps whatever duration it came with: its kind is read off that duration. */
    @Test
    void anUnknownTypeKeepsItsDurationAndNeverFires() {
        UnknownNotify unknown = new UnknownNotify("addon:thing", NotifyKind.STATE);
        NotifyEvent event = NotifyEvent.of(1, 0.2f, 0.4f, 0, unknown);
        assertTrue(event.isState());
        assertEquals(0.4f, event.duration(), 1e-6f);
        assertTrue(event.type().isUnknown());
        assertEquals("addon:thing", event.label());
        assertFalse(event.type().canBePlaced(NotifySource.CLIP), "not offered anywhere");
    }
}
