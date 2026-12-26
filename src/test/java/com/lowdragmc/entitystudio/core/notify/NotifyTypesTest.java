package com.lowdragmc.entitystudio.core.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The registry: what Persona's class picker would list, and how a type says where it may go. */
class NotifyTypesTest {

    @Test
    void registeringTwiceReturnsTheFirst() {
        NotifyType<TestNotifies.Recording> again = NotifyTypes.register(
                NotifyType.builder(TestNotifies.Recording.TYPE.id(), NotifyKind.INSTANT, TestNotifies.Recording::new)
                        .build());
        assertSame(TestNotifies.Recording.TYPE, again);
        assertSame(TestNotifies.Recording.TYPE, NotifyTypes.byId("es_test:recording"));
    }

    @Test
    void anIdCannotChangeKind() {
        assertThrows(
                IllegalStateException.class,
                () -> NotifyTypes.register(NotifyType.builder(
                                TestNotifies.Recording.TYPE.id(), NotifyKind.STATE, TestNotifies.RecordingState::new)
                        .build()));
    }

    @Test
    void anIdIsNamespaced() {
        assertThrows(
                IllegalArgumentException.class,
                () -> NotifyType.builder("bare", NotifyKind.INSTANT, TestNotifies.Recording::new));
    }

    /** {@code CanBePlaced}: a montage-only type is offered on a montage and nowhere else, per kind. */
    @Test
    void placeableFiltersBySourceAndKind() {
        // a type registers when its class loads, so all three are loaded before anything is listed
        NotifyType<?> instant = TestNotifies.Recording.TYPE;
        NotifyType<?> state = TestNotifies.RecordingState.TYPE;
        NotifyType<?> montageOnly = TestNotifies.MontageOnly.TYPE;
        List<NotifyType<?>> onClip = NotifyTypes.placeable(NotifySource.CLIP, NotifyKind.INSTANT);
        List<NotifyType<?>> onMontage = NotifyTypes.placeable(NotifySource.MONTAGE, NotifyKind.INSTANT);
        List<NotifyType<?>> states = NotifyTypes.placeable(NotifySource.CLIP, NotifyKind.STATE);
        assertTrue(onClip.contains(instant));
        assertFalse(onClip.contains(montageOnly), "a Montage Notify never shows on a clip");
        assertTrue(onMontage.contains(montageOnly));
        assertFalse(onClip.contains(state), "a window is not an instant");
        assertTrue(states.contains(state));
    }

    @Test
    void defaultsAreUnrealsColoursAndEverywhere() {
        assertEquals(NotifyType.DEFAULT_INSTANT_COLOR, TestNotifies.Recording.TYPE.color());
        assertEquals(NotifyType.DEFAULT_STATE_COLOR, TestNotifies.RecordingState.TYPE.color());
        assertTrue(TestNotifies.Recording.TYPE.canBePlaced(NotifySource.CLIP));
        assertTrue(TestNotifies.Recording.TYPE.canBePlaced(NotifySource.MONTAGE));
        assertFalse(TestNotifies.Recording.TYPE.isNativeBranchingPoint());
        assertEquals("es.notify.type.es_test.recording", TestNotifies.Recording.TYPE.langKey());
    }

    @Test
    void anUnregisteredIdIsUnknownAndNeverListed() {
        assertNull(NotifyTypes.byId("addon:nothing"));
        UnknownNotify unknown = new UnknownNotify("addon:nothing", NotifyKind.INSTANT);
        assertTrue(unknown.type().isUnknown());
        assertFalse(NotifyTypes.all().contains(unknown.type()));
        assertFalse(unknown.type().canBePlaced(NotifySource.CLIP));
    }

    /** A copy is an independent instance with the same settings — what a paste and an undo snapshot hold. */
    @Test
    void copyIsAFreshInstanceWithTheSameSettings() {
        TestNotifies.Named named = new TestNotifies.Named("hit");
        Notify copy = named.copy();
        assertTrue(copy instanceof TestNotifies.Named);
        assertEquals("hit", copy.label());
        named.relabel("miss");
        assertEquals("hit", copy.label(), "the copy did not follow");
    }
}
