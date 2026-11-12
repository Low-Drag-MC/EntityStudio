package com.lowdragmc.entitystudio.core.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * <b>The channel registry's arithmetic</b> — the half of the collision layer that is pure Java.
 *
 * <p>A unit test and not a GameTest, which is the opposite of the rest of this feature: everything
 * that touches a volume needs a level, a native world and a tick order, and is asserted in
 * {@code ColliderGameTest} and its neighbours. This does not. What it holds is the rule that decides
 * whether <b>two machines agree</b>, and that rule is arithmetic on strings.
 *
 * <h2>⚠️ The registry is process-wide and nothing resets it</h2>
 *
 * <p>So every assertion below is <b>relative</b> — "this bit is lower than that one", "this bit
 * changed" — and never "the hurt channel is bit 2". An absolute assertion would pass or fail on
 * which other test method ran first, which is a flake and, worse, one that looks like a real
 * disagreement about bits. The ids are namespaced so they cannot collide with the shipped four.
 */
class CollisionChannelsTest {

    /**
     * ⭐⭐⭐ <b>Bits are handed out in sorted id order, not registration order.</b>
     *
     * <p>The property the whole design rests on: two machines with the same set of mods installed
     * agree on which bit means what, whatever order those mods happened to load in. Get it wrong and
     * nothing fails locally — a client and a server simply stop finding each other's volumes, and the
     * only symptom is attacks that miss on a server and land in single player.
     *
     * <p>⚠️ Registered <b>backwards</b> on purpose. Registering in sorted order would give the right
     * answer even with the sort deleted, which is exactly the shape of a test that proves nothing.
     */
    @Test
    void bitsFollowSortedIdOrderWhateverOrderTheyWereRegisteredIn() {
        long zed = CollisionChannels.register("estest:zzz_late");
        long alpha = CollisionChannels.register("estest:aaa_early");

        assertTrue(
                alpha < zed,
                "the alphabetically earlier id must hold the lower bit, but aaa=" + alpha + " and zzz=" + zed);
        assertEquals(1, Long.bitCount(alpha), "each channel owns exactly one bit");
        assertEquals(1, Long.bitCount(zed), "each channel owns exactly one bit");

        List<String> ids = CollisionChannels.ids();
        assertEquals(ids.stream().sorted().toList(), ids, "ids() is the sorted order");
        for (int i = 0; i < ids.size(); i++) {
            assertEquals(1L << i, CollisionChannels.bit(ids.get(i)), "bit " + i + " belongs to " + ids.get(i));
        }
    }

    /**
     * ⭐⭐ <b>A new channel renumbers the ones already registered.</b>
     *
     * <p>The consequence of sorting, and the reason {@code ColliderComponent} compares the bits it
     * built its volume with against the current ones on every tick rather than caching them once. A
     * mod loading later — or a datapack channel arriving on join — moves everybody's bit, and a
     * volume still filtering on the old one is a hurt box nothing can find.
     */
    @Test
    void registeringAnEarlierIdMovesTheBitsOfTheOnesAlreadyThere() {
        String later = "estest:renumber_m_middle";
        long before = CollisionChannels.register(later);

        CollisionChannels.register("estest:renumber_a_first");

        assertNotEquals(
                before, CollisionChannels.bit(later), "inserting an id that sorts earlier must push this one up a bit");
        assertTrue(CollisionChannels.bit(later) > before, "and up, not down");
    }

    /** Claiming the same name twice is the same claim — it is called from static initialisers. */
    @Test
    void registeringTheSameIdTwiceChangesNothing() {
        String id = "estest:idempotent";
        long first = CollisionChannels.register(id);
        int count = CollisionChannels.ids().size();

        assertEquals(first, CollisionChannels.register(id), "the same bit comes back");
        assertEquals(count, CollisionChannels.ids().size(), "and no second entry is made");
        assertEquals(first, CollisionChannels.bit(id), "which is what bit() answers too");
    }

    /**
     * <b>An unregistered name is zero, and zero is inert.</b>
     *
     * <p>Not an exception: an asset that outlives the mod whose channel it names should go quiet.
     * Zero matches nothing on either side of the filter, so the volume is simply never found rather
     * than taking a body's combat down with it.
     */
    @Test
    void anUnregisteredNameIsZero() {
        assertEquals(0L, CollisionChannels.bit("estest:never_registered"));
        assertEquals(0L, CollisionChannels.bit(""));
    }

    /** The seven this mod ships are all there, and each has a bit of its own. */
    @Test
    void bootstrapClaimsTheShippedSeven() {
        CollisionChannels.bootstrap();
        List<String> shipped = List.of(
                CollisionChannels.WORLD_ID,
                CollisionChannels.BODY_ID,
                CollisionChannels.HURT_ID,
                CollisionChannels.ATTACK_ID,
                CollisionChannels.TRIGGER_ID,
                CollisionChannels.VISIBILITY_ID,
                CollisionChannels.VANILLA_AIM_ID);

        long combined = 0L;
        for (String id : shipped) {
            long bit = CollisionChannels.bit(id);
            assertEquals(1, Long.bitCount(bit), id + " must own exactly one bit");
            assertEquals(0L, combined & bit, id + " must not share a bit with another channel");
            combined |= bit;
            assertTrue(CollisionChannels.ids().contains(id), id + " is in ids()");
        }
    }

    /** {@code ids()} is a snapshot the caller cannot edit — every mask walk iterates it. */
    @Test
    void idsCannotBeEditedFromOutside() {
        CollisionChannels.bootstrap();
        List<String> ids = CollisionChannels.ids();
        assertThrows(UnsupportedOperationException.class, () -> ids.add("estest:sneaky"));
        assertEquals(ids, CollisionChannels.ids(), "and the registry is unchanged");
    }

    /**
     * <b>Object channels are what a volume is; trace channels only what a query asks as</b> — and the
     * kind is the one the first registration gave.
     */
    @Test
    void theShippedChannelsHaveTheirKinds() {
        CollisionChannels.bootstrap();
        assertEquals(CollisionChannels.Kind.OBJECT, CollisionChannels.kind(CollisionChannels.HURT_ID));
        assertEquals(CollisionChannels.Kind.OBJECT, CollisionChannels.kind(CollisionChannels.BODY_ID));
        assertEquals(CollisionChannels.Kind.TRACE, CollisionChannels.kind(CollisionChannels.VANILLA_AIM_ID));
        assertEquals(CollisionChannels.Kind.TRACE, CollisionChannels.kind(CollisionChannels.VISIBILITY_ID));
        assertTrue(CollisionChannels.ids(CollisionChannels.Kind.OBJECT).contains(CollisionChannels.WORLD_ID));
        assertFalse(
                CollisionChannels.ids(CollisionChannels.Kind.OBJECT).contains(CollisionChannels.VANILLA_AIM_ID),
                "a trace channel is never offered as a volume's type");

        CollisionChannels.register("estest:kind_first", CollisionChannels.Kind.TRACE, ChannelResponse.BLOCK);
        CollisionChannels.register("estest:kind_first", CollisionChannels.Kind.OBJECT, ChannelResponse.IGNORE);
        assertEquals(
                CollisionChannels.Kind.TRACE,
                CollisionChannels.kind("estest:kind_first"),
                "a second registration of the same id changes nothing");
        assertEquals(ChannelResponse.BLOCK, CollisionChannels.defaultResponse("estest:kind_first"));
    }

    /**
     * ⭐ <b>A redirected name is the channel it points at</b> — the same bit, the same default — so an
     * asset that still says {@code es:vanilla_hit} is found by vanilla's aiming.
     */
    @Test
    void theOldVanillaNameIsRedirected() {
        CollisionChannels.bootstrap();
        assertEquals(
                CollisionChannels.VANILLA_AIM_ID, CollisionChannels.canonical(CollisionChannels.LEGACY_VANILLA_HIT_ID));
        assertEquals(
                CollisionChannels.bit(CollisionChannels.VANILLA_AIM_ID),
                CollisionChannels.bit(CollisionChannels.LEGACY_VANILLA_HIT_ID));
        assertFalse(
                CollisionChannels.ids().contains(CollisionChannels.LEGACY_VANILLA_HIT_ID),
                "a redirect claims no bit of its own");
    }

    /** A new registration moves the version, which is what a cached mask checks. */
    @Test
    void registeringMovesTheVersion() {
        int before = CollisionChannels.version();
        CollisionChannels.register("estest:version_bump");
        assertTrue(CollisionChannels.version() > before);
    }

    // ⚠️ There is deliberately no test of the 64-channel ceiling. Writing one means registering
    // sixty-four names, and this registry is a process-wide singleton with no way to unregister:
    // every later test in the same JVM — in this class or any other — would then be refused a
    // channel. JUnit does not order methods alphabetically by default either, so it could not even
    // be kept to the end reliably. The ceiling is a throw with a message and no behaviour worth
    // asserting; a landmine under the rest of the suite is not worth it.
}
