package com.lowdragmc.entitystudio.client.notify;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyKind;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.notify.NotifyRef;
import com.lowdragmc.entitystudio.core.notify.NotifySource;
import org.junit.jupiter.api.Test;

/**
 * The client-only types off the client: an integrated server's dispatcher shares the JVM and the
 * registry, so the types themselves have to know which side is delivering.
 *
 * <p>The proof is that nothing here has a game: {@code Minecraft.getInstance()} is null (or worse)
 * under JUnit, and a notify that reached for the sound engine or the fx cache on the server side
 * would throw. The gate is the only thing between the call and that.
 */
class ClientNotifySideTest {

    private static NotifyContext deliveryOn(boolean clientSide, boolean preview, NotifyEvent event) {
        NotifyEnvironment env = new NotifyEnvironment();
        env.setClientSide(clientSide);
        env.setEditorPreview(preview);
        NotifyRef ref = new NotifyRef(event, "clip", "clip", 1f, event.time(), false, 0);
        return new NotifyContext(
                new NotifyFire(ref, NotifyPhase.POINT, 0f, 0f, false, 1), new Object(), null, null, env);
    }

    @Test
    void theServerSideOfASharedJvmPlaysNothing() {
        PlaySoundNotify sound = new PlaySoundNotify("minecraft:entity.player.attack.sweep");
        PlayPhotonFxNotify effect = new PlayPhotonFxNotify("photon:test");
        TimedPhotonFxNotify timed = new TimedPhotonFxNotify("photon:test");
        assertDoesNotThrow(() -> sound.notify(deliveryOn(false, false, NotifyEvent.instant(1, 0.5f, 0, sound))));
        assertDoesNotThrow(() -> effect.notify(deliveryOn(false, false, NotifyEvent.instant(2, 0.5f, 0, effect))));
        assertDoesNotThrow(() -> {
            var handle = timed.begin(deliveryOn(false, false, NotifyEvent.state(3, 0.5f, 0.2f, 0, timed)));
            timed.end(deliveryOn(false, false, NotifyEvent.state(3, 0.5f, 0.2f, 0, timed)), handle);
        });
    }

    /**
     * The question itself, apart from any type: a client, or a preview, and nothing else. Pinned
     * on its own because the effect types cannot show the gate from here — Photon swallows the
     * missing game and answers "no such fx" either way.
     */
    @Test
    void theSideThatDrawsIsAClientOrAPreview() {
        NotifyEnvironment env = new NotifyEnvironment();
        assertTrue(!ClientNotifies.deliversHere(env), "a server, and not a preview");
        env.setClientSide(true);
        assertTrue(ClientNotifies.deliversHere(env), "a client");
        env.setClientSide(false);
        env.setEditorPreview(true);
        assertTrue(ClientNotifies.deliversHere(env), "a preview, whose tree rides no entity");
        env.setClientSide(true);
        assertTrue(ClientNotifies.deliversHere(env), "a client running a preview, which is both at once");
        // ⚠️ and it closes again: the answer is read from the flags every time, not latched the
        // first time one of them was true
        env.setClientSide(false);
        env.setEditorPreview(false);
        assertTrue(!ClientNotifies.deliversHere(env), "neither once more");
    }

    @Test
    void theTypesAreWhatTheyClaimAndPlaceableOnBothAssets() {
        assertEquals(NotifyKind.INSTANT, PlaySoundNotify.TYPE.kind());
        assertEquals(NotifyKind.INSTANT, PlayPhotonFxNotify.TYPE.kind());
        assertEquals(NotifyKind.STATE, TimedPhotonFxNotify.TYPE.kind());
        for (var type : new com.lowdragmc.entitystudio.core.notify.NotifyType<?>[] {
            PlaySoundNotify.TYPE, PlayPhotonFxNotify.TYPE, TimedPhotonFxNotify.TYPE
        }) {
            assertTrue(type.canBePlaced(NotifySource.CLIP), type + " on a clip");
            assertTrue(type.canBePlaced(NotifySource.MONTAGE), type + " on a montage");
        }
    }

    /** Unreal's {@code GetNotifyName}: the asset's own name, which is what the bar says. */
    @Test
    void theLabelIsTheAssetsName() {
        assertEquals("entity.player.attack.sweep", new PlaySoundNotify("minecraft:entity.player.attack.sweep").label());
        assertEquals("test", new PlayPhotonFxNotify("photon:test").label());
        assertEquals("swing", new TimedPhotonFxNotify("photon:vfx/swing").label());
        assertEquals("", new PlayPhotonFxNotify().label(), "nothing picked yet: the type's name stands in");
    }
}
