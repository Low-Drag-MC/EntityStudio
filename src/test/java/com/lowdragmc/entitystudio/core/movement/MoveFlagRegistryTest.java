package com.lowdragmc.entitystudio.core.movement;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The spare sixteen bits, and the one property that makes them safe to put on a wire.
 *
 * <p>⚠️ <b>The bit is decided by sorting the ids, not by who registered first.</b> Registration
 * order is a property of class loading and two installations with the same mods can differ in it;
 * the ids they hold cannot. A bit assigned by arrival order would therefore mean one thing on the
 * client and another on the server, and what arrives is a crouch decoded as an aim — the exact
 * failure {@code MoveStateBlocks} already had once, one layer down.
 *
 * <p>⚠️ Every test here registers into a <b>global, append-only</b> registry, so nothing asserts a
 * literal bit value: another test registering another name shifts them all, and an assertion on
 * {@code 1 << 16} would be an assertion about which tests ran first.
 */
class MoveFlagRegistryTest {

    @Test
    void registeringTwiceClaimsOneBit() {
        int first = MoveFlags.register("estest:once");
        int again = MoveFlags.register("estest:once");
        assertEquals(first, again);
        assertEquals(first, MoveFlags.bit("estest:once"));
    }

    /** ⚠️ The portability property, stated as an assertion rather than as a comment. */
    @Test
    void bitsFollowTheSortedIdsRatherThanTheOrderTheyArrivedIn() {
        // deliberately registered in the wrong order relative to their names
        MoveFlags.register("estest:zeta");
        MoveFlags.register("estest:alpha");

        List<String> ids = MoveFlags.customIds();
        assertTrue(ids.indexOf("estest:alpha") < ids.indexOf("estest:zeta"),
                "the id list is sorted, whatever order they came in");
        assertTrue(MoveFlags.bit("estest:alpha") < MoveFlags.bit("estest:zeta"),
                "and the bits follow it — a machine that loaded them the other way round agrees");
    }

    /** Two names never share a bit; the whole point of a registry rather than a convention. */
    @Test
    void everyNameGetsItsOwnBit() {
        MoveFlags.register("estest:distinct_a");
        MoveFlags.register("estest:distinct_b");
        assertNotEquals(MoveFlags.bit("estest:distinct_a"), MoveFlags.bit("estest:distinct_b"));
    }

    /**
     * An unregistered name is zero, and zero is inert.
     *
     * <p>Both halves matter. A script naming a flag whose mod is not installed should stop doing
     * anything rather than throw — and a caller that does not check gets the harmless answer,
     * because {@code has(flags, 0)} is false and {@code with(flags, 0, true)} changes nothing.
     */
    @Test
    void anUnregisteredNameIsInert() {
        int bit = MoveFlags.bit("estest:nobody_registered_this");
        assertEquals(MoveFlags.NONE, bit);
        assertEquals(0b1010, MoveFlags.with(0b1010, bit, true));
        assertTrue(!MoveFlags.has(0b1111, bit));
    }

    /** Every claimed bit is in the reserved half, never on top of a built-in one. */
    @Test
    void claimedBitsNeverCollideWithTheBuiltIns() {
        MoveFlags.register("estest:reserved_check");
        int builtIns = MoveFlags.JUMP | MoveFlags.SNEAK | MoveFlags.SPRINT | MoveFlags.DESCEND
                | MoveFlags.LOOK | MoveFlags.TOGGLE_FLY;
        for (String id : MoveFlags.customIds()) {
            int bit = MoveFlags.bit(id);
            assertTrue(bit >= MoveFlags.CUSTOM_0, id + " landed below the reserved boundary");
            assertEquals(0, bit & builtIns, id + " collides with a built-in flag");
        }
    }

    /** The example's own flag is registered by bootstrap, not by whoever happens to run first. */
    @Test
    void bootstrapClaimsTheShippedNames() {
        MoveFlags.bootstrap();
        int bit = MoveFlags.bit(MoveFlags.PRONE_ID);
        int claimed = MoveFlags.customIds().size();
        assertTrue(bit >= MoveFlags.CUSTOM_0);

        MoveFlags.bootstrap();
        // ⚠️ compared against the value captured BEFORE the second call. Comparing the registry
        // against itself afterwards is an assertion that cannot fail, which is what the first
        // version of this line was
        assertEquals(bit, MoveFlags.bit(MoveFlags.PRONE_ID), "running it twice does not move it");
        assertEquals(claimed, MoveFlags.customIds().size(), "nor claim a second bit");
    }

    // ⚠️ NOT TESTED, on purpose, and the reason is worth writing down rather than leaving as a gap
    // somebody discovers: the "all sixteen are claimed" branch can only be reached by claiming all
    // sixteen, and the registry is global and append-only — so the test that reaches it leaves every
    // other test in this class unable to register anything. The first version of this file did
    // exactly that and turned four green tests red, in an order that depended on which ran first.
    //
    // The fixes both cost more than they buy. A reset would strand CharacterMoveBlock's
    // `static final int PRONE`, which is the whole point of the bits being static. Making the
    // registry an instance so a test can exhaust its own is machinery for one assertion.
    // So: the throw is three lines, it is loud, and it is unverified.
}
