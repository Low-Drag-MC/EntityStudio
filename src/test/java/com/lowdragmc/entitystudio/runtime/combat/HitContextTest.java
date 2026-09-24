package com.lowdragmc.entitystudio.runtime.combat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Where the damage happening right now came from — the rules that need no world to check. */
class HitContextTest {

    @AfterEach
    void clear() {
        HitContext.clearForTests();
    }

    /**
     * ⚠️ One per thread. A client's own sweep delivers its hits on the client thread, which in single
     * player shares this class with the server: shared, the client closing its scope in the middle of
     * the server's {@code hurt()} made our computed damage read as new.
     */
    @Test
    void aContextOpenOnOneThreadIsNotSeenOnAnother() throws InterruptedException {
        try (var scope = HitContext.enter(HitContext.Origin.SCRIPT, null, null, null, false)) {
            assertEquals(HitContext.Origin.SCRIPT, HitContext.originNow());
            AtomicReference<HitContext.Origin> seen = new AtomicReference<>();
            Thread other = new Thread(() -> seen.set(HitContext.originNow()));
            other.start();
            other.join();
            assertEquals(HitContext.Origin.VANILLA, seen.get());
        }
        assertEquals(HitContext.Origin.VANILLA, HitContext.originNow());
    }

    /** Closing an inner context puts the outer one back rather than clearing both. */
    @Test
    void closingAnInnerContextRestoresTheOuterOne() {
        try (var outer = HitContext.enter(HitContext.Origin.ATTACK_WINDOW, null)) {
            try (var inner = HitContext.enter(HitContext.Origin.EFFECT, null, null, null, true)) {
                assertEquals(HitContext.Origin.EFFECT, HitContext.originNow());
            }
            assertEquals(HitContext.Origin.ATTACK_WINDOW, HitContext.originNow());
        }
    }
}
