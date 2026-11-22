package com.lowdragmc.entitystudio.runtime.sequence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lowdragmc.entitystudio.testsupport.HeadlessAccessors;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** What a sequence player is set to is saved with it, and a scene's copy of it reads back the same (doc 69 §31). */
class SequencePlayerComponentTest {

    @BeforeAll
    static void accessors() {
        HeadlessAccessors.registerAll();
    }

    @Test
    void whoPlaysEachRoleAndWhereItIsLaidOutSurviveTheRoundTrip() {
        UUID hero = UUID.randomUUID();
        UUID spot = UUID.randomUUID();
        SequencePlayerComponent authored = new SequencePlayerComponent();
        authored.setSequenceRef("estest:cutscene");
        authored.setRoleObject("hero", hero);
        authored.setRoleObject("boss", UUID.randomUUID());
        authored.setRoleObject("boss", null);
        authored.setOriginObject(spot);
        authored.setAutoPlay(false);
        authored.setLoops(3);
        authored.setViewers(SequencePlayerComponent.Viewers.LEVEL);
        authored.setRadius(12f);

        SequencePlayerComponent loaded = new SequencePlayerComponent();
        loaded.deserialize(authored.serialize());
        assertEquals("estest:cutscene", loaded.sequenceRef());
        assertEquals(hero, loaded.roleObject("hero"));
        assertNull(loaded.roleObject("boss"), "a role given nobody again has nobody");
        assertEquals(1, loaded.roles().size());
        assertEquals(spot, loaded.originObject());
        assertEquals(false, loaded.autoPlay());
        assertEquals(3, loaded.loops());
        assertEquals(SequencePlayerComponent.Viewers.LEVEL, loaded.viewers());
        assertEquals(12f, loaded.radius(), 1e-6f);
    }

    /** Laid out at the scene's origin unless told otherwise (doc 69 §32); its own body only when told so. */
    @Test
    void itIsLaidOutAtTheScenesOriginUnlessItIsToldItsOwnBodyOrAnObject() {
        SequencePlayerComponent fresh = new SequencePlayerComponent();
        assertNull(fresh.originObject());
        assertEquals(false, fresh.originSelf());
        SequencePlayerComponent self = new SequencePlayerComponent();
        self.setOriginSelf();
        SequencePlayerComponent loaded = new SequencePlayerComponent();
        loaded.deserialize(self.serialize());
        assertEquals(true, loaded.originSelf());
        assertNull(loaded.originObject());
        loaded.setOriginObject(null);
        assertEquals(false, loaded.originSelf(), "back at the scene's origin");
        assertEquals(0, new SequencePlayerComponent().roles().size());
    }
}
