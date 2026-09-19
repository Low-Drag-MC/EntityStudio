package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.modifier.MovementModifier;
import com.lowdragmc.entitystudio.core.movement.modifier.ScaledSpeedModifier;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>The modifier channel on a real mover</b> — that {@code solve} actually runs the tick under
 * the derived settings.
 *
 * <p>⚠️⚠️ {@code MovementModifierTest} drives the group directly and proves every rule about
 * queuing, expiry, handles, tags and the wire. None of it touches {@code MovementComponent.solve},
 * so all of it would still pass if the solver never asked for the derived settings at all — which
 * is exactly the shape of "green but testing nothing" this suite keeps finding. These are the
 * tests that fail if the wiring is missing.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MovementModifierGameTest {

    private MovementModifierGameTest() {
    }

    private static StudioEntity body(GameTestHelper helper) {
        return body(helper, 1);
    }

    /**
     * ⚠️⚠️ {@code x} exists because two bodies spawned on the same block <b>push each other
     * apart</b>, and the first version of the A/B below did exactly that: the two runs measured
     * how hard two colliding entities shove, and reported the slowed one travelling six times
     * further than the free one.
     *
     * <p>⚠️⚠️ Three, not further. GameTest sizes its barrier box to the structure and {@code empty}
     * is one block, so a body spawned at four is <b>outside this test's area</b> and wanders into
     * the neighbouring test — which is how this turned an unrelated sweep test red, reporting
     * three hits where it expected two. {@code MovementGameTest.differentSettingsMoveDifferently}
     * puts its pair at one and three for the same reason.
     */
    private static StudioEntity body(GameTestHelper helper, int x) {
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(x, 3, 1));
        MoverPrefabs.give(entity);
        return entity;
    }

    private static void tick(Entity entity, int times) {
        for (int i = 0; i < times; i++) {
            ESGameTestHelpers.tick(entity);
        }
    }

    /**
     * ⭐⭐⭐ <b>A slow really slows the body.</b>
     *
     * <p>Measured as distance covered rather than as a setting being read back, because reading
     * the setting back would only re-check the arithmetic the unit tests already cover. What is
     * in question here is whether the solver uses it.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void aSlowIsFeltByTheSolver(GameTestHelper helper) {
        StudioEntity free = body(helper, 1);
        StudioEntity slowed = body(helper, 3);
        assertTrue(helper, "the slow was queued",
                slowed.movement().queueModifier(
                        ScaledSpeedModifier.of(0.25f, -1f).tagged("test"))
                        != MovementModifier.NO_HANDLE);

        // ⚠️ Driven by INTENT, not by writing the velocity. Writing it and then ticking measures
        // the body braking, because a walking mode with nothing asked of it brings the body to a
        // halt — the first version did that and read 0.13 blocks for a body that was supposed to
        // be running. `addInputVector` is the seam every other movement test uses.
        //
        // ⚠️⚠️ And for TEN ticks, which is {@code MovementGameTest.TICKS_BEFORE_THE_WALL}: the
        // `empty` template is one block, GameTest sizes its barrier box to the structure, and a
        // body at walking pace reaches that wall in about a second. Run for sixty and the free
        // body reads 0.0 — stopped dead against the barrier — while the slowed one, being four
        // times slower, is still going. The comparison inverts and the reason is nothing to do
        // with movers. Acceleration is complete in three ticks, so ten is past steady state and
        // well short of the wall.
        for (int i = 0; i < 10; i++) {
            free.movement().addInputVector(0f, 0f, 1f);
            slowed.movement().addInputVector(0f, 0f, 1f);
            ESGameTestHelpers.tick(free);
            ESGameTestHelpers.tick(slowed);
        }

        float freeSpeed = free.movement().horizontalSpeed();
        float slowedSpeed = slowed.movement().horizontalSpeed();
        EntityStudio.LOGGER.info("[es] free {} against slowed {}", freeSpeed, slowedSpeed);
        // a quarter, with room for the wall being nearer than the arithmetic thinks
        assertTrue(helper, "the slowed body should be around a quarter the speed: free "
                        + freeSpeed + " against slowed " + slowedSpeed,
                slowedSpeed < freeSpeed * 0.35f && slowedSpeed > 0f);
        helper.succeed();
    }

    /**
     * ⚠️ And it stops being felt the moment it expires, with nothing put back anywhere — the
     * derived-settings claim, end to end.
     */
    @GameTest(template = "empty", timeoutTicks = 400)
    @PrefixGameTestTemplate(false)
    public static void anExpiredSlowLeavesNothingBehind(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        MovementComponent mover = entity.movement();
        float authored = mover.settings().maxWalkSpeed;
        tick(entity, 4);

        mover.queueModifier(ScaledSpeedModifier.of(0.25f, 0.25f).tagged("test"));
        tick(entity, 2);
        assertEq(helper, "it is running", 1, mover.state().modifiers.activeCount());
        assertEq(helper, "and the author's own settings are untouched while it runs",
                authored, mover.settings().maxWalkSpeed, 1e-4f);

        tick(entity, 10);   // well past a quarter of a second
        assertEq(helper, "it expired", 0, mover.state().modifiers.activeCount());
        assertEq(helper, "and the settings were never written, so there was nothing to restore",
                authored, mover.settings().maxWalkSpeed, 1e-4f);
        helper.succeed();
    }

    /** A handle from the mover cancels the modifier it named. */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aHandleFromTheMoverCancelsIt(GameTestHelper helper) {
        StudioEntity entity = body(helper);
        MovementComponent mover = entity.movement();
        int handle = mover.queueModifier(ScaledSpeedModifier.of(0.5f, -1f).tagged("test"));
        tick(entity, 2);
        assertEq(helper, "running", 1, mover.state().modifiers.activeCount());

        assertTrue(helper, "cancelled", mover.cancelModifier(handle));
        tick(entity, 2);
        assertEq(helper, "gone", 0, mover.state().modifiers.activeCount());
        assertTrue(helper, "and a second cancel is not an error", !mover.cancelModifier(handle));
        helper.succeed();
    }
}
