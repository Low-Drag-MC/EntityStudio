package com.lowdragmc.entitystudio.core.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.function.Consumer;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * The two things done to a number that arrived from a client before it is allowed to move anything.
 *
 * <p>This block is the boundary between "somebody pressed a key on another machine" and "an entity
 * moved". Provable without a server on purpose — it deliberately imports no Minecraft — because a
 * direction that is a quarter turn out looks like a bug in the movement solver, which is the wrong
 * place to spend a day.
 *
 * <p>These assertions were {@code MoveIntentTest} until the request became a collection of blocks;
 * the arithmetic is unchanged, it just lives with the fields it is about.
 */
class CharacterIntentBlockTest {

    /** @param orientZ the orientation intent's z, with x and y zero — enough to poison or stretch it */
    private static CharacterIntentBlock block(
            float forward, float strafe, float yaw, float pitch, float orientZ, int flags) {
        CharacterIntentBlock block = new CharacterIntentBlock();
        block.forward = forward;
        block.strafe = strafe;
        block.yaw = yaw;
        block.pitch = pitch;
        block.orientationIntent.set(0f, 0f, orientZ);
        block.flags = flags;
        return block;
    }

    private static Vector3f push(float forward, float strafe, float yaw) {
        return block(forward, strafe, yaw, 0f, 0f, MoveFlags.NONE).worldPush(new Vector3f());
    }

    /** Yaw 0 faces +Z in Minecraft, and grows clockwise. Everything else follows from that. */
    @Test
    void forwardFollowsTheYawItWasSentWith() {
        Vector3f north = push(1f, 0f, 0f);
        assertEquals(0f, north.x, 1e-5f);
        assertEquals(1f, north.z, 1e-5f, "yaw 0 walks +Z");

        Vector3f west = push(1f, 0f, 90f);
        assertEquals(-1f, west.x, 1e-5f, "yaw 90 walks -X");
        assertEquals(0f, west.z, 1e-5f);

        Vector3f back = push(-1f, 0f, 0f);
        assertEquals(-1f, back.z, 1e-5f, "and S walks the other way");
    }

    /**
     * Strafe goes where vanilla's A key goes, and the expectations are derived from vanilla.
     *
     * <p>Written as a table of what {@code Entity.getInputVector} produces for the same numbers,
     * <b>not</b> from reading our implementation back. The first version of this test did the
     * latter, and duly certified an implementation with both strafe terms negated: A strafed right
     * and D strafed left, which is invisible in every straight-line test — the character still
     * walks, still at the right speed, just into the wall on the wrong side.
     *
     * <p>The ground truth: {@code A} sets {@code leftImpulse = +1}, which vanilla puts in
     * {@code xxa}, and {@code getInputVector} is {@code (xxa·cos − zza·sin, y, zza·cos + xxa·sin)}.
     * Facing +Z (south), your left hand points east, which is +X.
     */
    @Test
    void strafeGoesWhereVanillaSendsIt() {
        Vector3f left = push(0f, 1f, 0f);
        assertEquals(1f, left.x, 1e-5f, "facing +Z, strafing left goes +X — east is on your left");
        assertEquals(0f, left.z, 1e-5f);

        Vector3f right = push(0f, -1f, 0f);
        assertEquals(-1f, right.x, 1e-5f);

        // and it stays a quarter turn once the yaw moves
        Vector3f leftFacingWest = push(0f, 1f, 90f);
        assertEquals(0f, leftFacingWest.x, 1e-5f);
        assertEquals(1f, leftFacingWest.z, 1e-5f, "facing -X, strafing left goes +Z");
    }

    /**
     * The whole mapping, checked against vanilla's own formula rather than against itself.
     *
     * <p>A second opinion computed from {@code Entity.getInputVector} inline. It is the same three
     * lines, which is exactly the point: the bug it exists to catch was a sign, and a sign survives
     * any test whose expectations were read off the code that has it.
     */
    @Test
    void everyDirectionMatchesVanillasInputVector() {
        for (float yaw : new float[] {0f, 45f, 90f, 137f, -90f, 180f}) {
            for (float forward : new float[] {-1f, 0f, 0.5f, 1f}) {
                for (float strafe : new float[] {-1f, 0f, 0.5f, 1f}) {
                    float radians = yaw * ((float) Math.PI / 180f);
                    float sin = (float) Math.sin(radians);
                    float cos = (float) Math.cos(radians);
                    // net.minecraft.world.entity.Entity#getInputVector, with xxa = strafe, zza = forward
                    float expectedX = strafe * cos - forward * sin;
                    float expectedZ = forward * cos + strafe * sin;

                    Vector3f actual = push(forward, strafe, yaw);
                    String at = "yaw " + yaw + " forward " + forward + " strafe " + strafe;
                    assertEquals(expectedX, actual.x, 1e-5f, at);
                    assertEquals(expectedZ, actual.z, 1e-5f, at);
                }
            }
        }
    }

    /** Diagonals keep their magnitude; the solver, not this, decides what a magnitude of √2 means. */
    @Test
    void aDiagonalIsNotNormalisedHere() {
        Vector3f diagonal = push(1f, 1f, 0f);
        assertEquals(
                Math.sqrt(2),
                diagonal.length(),
                1e-5f,
                "clamping to 1 is the solver's job, and it does it after applying settings");
    }

    /** Never vertical: a mover's ground intent must not gain a Y from the player looking up. */
    @Test
    void lookingUpDoesNotPushAMoverUpward() {
        Vector3f steep = block(1f, 0f, 0f, -89f, 0f, MoveFlags.NONE).worldPush(new Vector3f());
        assertEquals(0f, steep.y, 0f, "pitch must not reach the push at all");
    }

    /**
     * Everything in the block came off the network, so everything in it is clamped.
     *
     * <p>The NaN case is the one that matters: it is not merely large, it is sticky. A NaN velocity
     * fails every comparison, so no downstream clamp ever fires and the mover is broken for the rest
     * of its life rather than for a tick.
     */
    @Test
    void hostileNumbersAreClampedOnArrival() {
        CharacterIntentBlock safe = block(1e9f, -1e9f, 100000f, 500f, -900f, MoveFlags.JUMP);
        safe.sanitise();

        assertEquals(1f, safe.forward, 1e-5f);
        assertEquals(-1f, safe.strafe, 1e-5f);
        // [-180, 180), which is Mth.wrapDegrees' range and therefore ours: 180 folds to -180 and
        // -180 stays. Asserting (-180, 180] instead passes for almost every input and fails for the
        // one that lands on the boundary, which is exactly the input a hostile client would pick
        assertTrue(safe.yaw >= -180f && safe.yaw < 180f, "yaw wraps, got " + safe.yaw);
        assertEquals(90f, safe.pitch, 1e-5f, "pitch cannot exceed straight down");
        assertEquals(
                -1f,
                safe.orientationIntent.z,
                0f,
                "and the orientation is a direction whatever its length: -900 along z is -z");
        assertEquals(1f, safe.orientationIntent.length(), 1e-6f);
        assertTrue(safe.has(MoveFlags.JUMP), "and the flags survive");

        // NaN and infinity are both discarded rather than clamped: neither is a number a stick can
        // produce, so there is nothing to preserve, and clamping infinity would quietly turn a
        // malformed packet into full deflection
        CharacterIntentBlock poisoned =
                block(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN, Float.NaN, 0);
        poisoned.sanitise();
        assertEquals(0f, poisoned.forward, 0f);
        assertEquals(0f, poisoned.strafe, 0f);
        assertEquals(0f, poisoned.yaw, 0f);
        assertEquals(0f, poisoned.pitch, 0f);
        assertEquals(
                0f,
                poisoned.orientationIntent.lengthSquared(),
                0f,
                "a NaN facing is no facing — asin of it would be a NaN body angle for ever");
        assertTrue(poisoned.isIdle(), "a packet of nonsense asks for nothing");
        assertTrue(
                Float.isFinite(poisoned.worldPush(new Vector3f()).length()),
                "and nothing NaN may reach a velocity — it never comes back out");
    }

    /**
     * Sanitising keeps every bit {@link MoveFlags} names — the highest ({@link MoveFlags#TOGGLE_FLY}) as much as
     * the lowest — and drops one it does not: no bit is claimed at run time any more, so an unknown one is a
     * malformed packet, and the flags reach a graph as a float that is exact only while they stay this small.
     */
    @Test
    void sanitisingKeepsTheButtonsAndDropsAnUnknownBit() {
        CharacterIntentBlock pressed =
                block(0f, 0f, 0f, 0f, 0f, MoveFlags.TOGGLE_FLY | MoveFlags.PRONE | MoveFlags.JUMP | (1 << 20));
        pressed.sanitise();
        assertEquals(MoveFlags.TOGGLE_FLY | MoveFlags.PRONE | MoveFlags.JUMP, pressed.flags);
    }

    /**
     * The rest of what a request can now carry is clamped on arrival too: a velocity is finite and
     * of a size something could honour, and a suggested mode is short enough to be an id.
     */
    @Test
    void aHostileVelocityOrModeIsMadeHarmless() {
        CharacterIntentBlock hostile = new CharacterIntentBlock();
        hostile.moveInputType = MoveInputType.VELOCITY;
        hostile.velocity.set(Float.NaN, 1e30f, 0f);
        hostile.suggestedMovementMode = "x".repeat(CharacterIntentBlock.MAX_MODE_ID_LENGTH + 1);
        hostile.sanitise();
        assertTrue(Float.isFinite(hostile.velocity.length()));
        assertEquals(0f, hostile.velocity.x, 0f, "NaN is discarded, not clamped");
        assertEquals(
                CharacterIntentBlock.MAX_VELOCITY_INPUT,
                hostile.velocity.length(),
                1e-2f,
                "and a velocity past anything is brought down to the limit");
        assertEquals("", hostile.suggestedMovementMode, "not an id, so no suggestion at all");

        CharacterIntentBlock fine = new CharacterIntentBlock();
        fine.moveInputType = MoveInputType.VELOCITY;
        fine.velocity.set(3f, 0f, -4f);
        fine.suggestedMovementMode = MovementModes.FLYING;
        CharacterIntentBlock received = new CharacterIntentBlock();
        received.copyFrom(fine);
        received.sanitise();
        assertTrue(received.matches(fine), "and an honest one is left exactly as it came");
    }

    /**
     * {@code matches} sees every field that travels — a replay check blind to one is blind to a
     * whole kind of disagreement between the two ends.
     */
    @Test
    void twoRequestsThatDifferOnlyInTheNewFieldsDoNotMatch() {
        CharacterIntentBlock base = new CharacterIntentBlock();
        List<Consumer<CharacterIntentBlock>> changes = List.of(
                b -> b.moveInputType = MoveInputType.VELOCITY,
                b -> b.velocity.x = 1f,
                b -> b.velocity.y = 1f,
                b -> b.velocity.z = 1f,
                b -> b.suggestedMovementMode = MovementModes.FLYING,
                b -> b.usingMovementBase = true,
                b -> b.movementBaseKind = 2,
                b -> b.movementBaseKey = 7L,
                b -> b.movementBasePart = 3);
        for (int i = 0; i < changes.size(); i++) {
            CharacterIntentBlock other = new CharacterIntentBlock();
            changes.get(i).accept(other);
            assertFalse(base.matches(other), "change " + i + " went unnoticed");
            CharacterIntentBlock copied = new CharacterIntentBlock();
            copied.copyFrom(other);
            assertTrue(copied.matches(other), "and change " + i + " is carried by a copy");
            copied.reset();
            assertTrue(copied.matches(base), "and cleared by a reset, change " + i);
        }
    }

    /**
     * <b>"Nearly no facing" is no facing</b>, exactly — Unreal's {@code IsNearlyZero}. A request
     * that meant nothing has to compare equal to every other one that meant nothing, and a vector
     * of 1e-6 normalised would be a real direction chosen by rounding.
     */
    @Test
    void aNearlyZeroFacingIsExactlyNone() {
        CharacterIntentBlock faint = block(0f, 0f, 0f, 0f, 1e-6f, 0);
        faint.sanitise();
        assertEquals(0f, faint.orientationIntent.z, 0f);
        assertTrue(faint.matches(new CharacterIntentBlock()), "and it matches a request with none");
    }

    /**
     * ⚠️⚠️ <b>Sanitising a direction that is already unit length changes no bit.</b> The client
     * sanitises when it builds and the server again on receipt; a renormalise that moved the last
     * bit would put the two ends a ulp apart in facing, and the server corrects the difference.
     */
    @Test
    void aUnitFacingSurvivesSanitisingBitForBit() {
        for (float yaw = -180f; yaw < 180f; yaw += 3.7f) {
            CharacterIntentBlock sent = new CharacterIntentBlock();
            Orientation.forward(yaw, 23f, sent.orientationIntent);
            CharacterIntentBlock.sanitiseDirection(sent.orientationIntent);
            CharacterIntentBlock received = new CharacterIntentBlock();
            received.copyFrom(sent);
            received.sanitise();
            assertTrue(
                    received.matches(sent),
                    "yaw " + yaw + ": " + sent.orientationIntent + " came back as " + received.orientationIntent);
        }
    }

    @Test
    void nothingPressedIsIdle() {
        assertTrue(new CharacterIntentBlock().isIdle());
        assertFalse(block(0f, 0.1f, 0f, 0f, 0f, 0).isIdle());
    }

    /**
     * The block a request that never carried one is read as.
     *
     * <p>{@code of} is what every consumer calls, so a mover whose producers speak only in blocks of
     * their own must read as "asked for nothing" rather than throwing — Unreal's
     * {@code GetMoverExampleAbilityInputs} answers a default-constructed struct for the same reason.
     */
    @Test
    void aRequestWithoutOneReadsAsAskingForNothing() {
        CharacterIntentBlock absent = CharacterIntentBlock.of(new MoveIntent(7));
        assertTrue(absent.isIdle());
        assertEquals(MoveFlags.NONE, absent.flags);
        assertFalse(absent.has(MoveFlags.LOOK), "and nothing is steering it");
    }
}
