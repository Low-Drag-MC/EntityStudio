package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.instant.ApplyVelocityEffect;
import com.lowdragmc.entitystudio.core.movement.instant.JumpImpulseEffect;
import com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

/**
 * <b>The instant effect channel, on a real mover in a real world.</b>
 *
 * <p>{@code InstantMoveEffectTest} covers what each effect does to a {@code MoveState} and that it
 * survives the wire; both are arithmetic and neither needs a world. What only a world can answer is
 * whether an effect queued on a mover is <b>picked up by the tick that follows</b> and applied
 * where it has to be — before the mode, so a forced mode is the one that runs — and whether it is
 * then really gone.
 */
@GameTestHolder(EntityStudio.MODID)
public final class InstantEffectGameTest {

    private InstantEffectGameTest() {
    }

    /** A studio entity standing on a floor, with a mover of its own. */
    private static com.lowdragmc.entitystudio.runtime.entity.StudioEntity body(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 3, 1));
        MoverPrefabs.give(entity);
        return entity;
    }

    private static void tick(net.minecraft.world.entity.Entity entity, int times) {
        for (int i = 0; i < times; i++) {
            ESGameTestHelpers.tick(entity);
        }
    }

    /**
     * ⭐ <b>A queued effect is applied by the next tick and then gone.</b>
     *
     * <p>"Then gone" is half the contract and the half that would fail quietly: an effect left in
     * the queue is an impulse re-applied every tick, which is not a stutter or an error — it is a
     * body that accelerates for ever.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void anImpulseIsAppliedOnceAndThenGone(GameTestHelper helper) {
        var entity = body(helper);
        MovementComponent mover = entity.movement();
        assertTrue(helper, "the mover took the effect",
                mover.queueInstantEffect(ApplyVelocityEffect.of(0f, 12f, 0f)
                        .forcing(com.lowdragmc.entitystudio.core.movement.MovementModes.FALLING)));

        tick(entity, 1);
        float afterOne = mover.state().velocity.y;
        assertTrue(helper, "it went up, got " + afterOne, afterOne > 6f);

        // ⚠️ Gravity is pulling it down every tick, so "applied again" does not look like a bigger
        // number — it looks like the number NOT falling. Two ticks of falling is unmistakable.
        tick(entity, 2);
        float afterThree = mover.state().velocity.y;
        assertTrue(helper, "and it was not re-applied — it should be slowing under gravity, got "
                        + afterThree + " after " + afterOne,
                afterThree < afterOne);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>The forced mode is the one the tick runs in.</b>
     *
     * <p>This is why {@code applyInstantEffects} is called before {@code MoveSolver.step} rather
     * than after it. Applied afterwards, the impulse would be added to a body that had already
     * spent the tick in its walking mode — where ground friction eats it — and the launch would
     * come out at a fraction of what was asked for, with nothing to show why.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aForcedModeIsTheOneThatRuns(GameTestHelper helper) {
        var entity = body(helper);
        MovementComponent mover = entity.movement();
        tick(entity, 4);   // settle onto the floor

        mover.queueInstantEffect(ApplyVelocityEffect.of(0f, 10f, 0f)
                .forcing(com.lowdragmc.entitystudio.core.movement.MovementModes.FALLING));
        tick(entity, 1);

        assertEq(helper, "the body is in the mode the effect named",
                com.lowdragmc.entitystudio.core.movement.MovementModes.FALLING,
                mover.state().modeId);
        assertTrue(helper, "and it kept the speed it was given rather than being ground down, got "
                        + mover.state().velocity.y,
                mover.state().velocity.y > 6f);
        helper.succeed();
    }

    /** A jump replaces the fall rather than being added to it — the same claim, on a real body. */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aJumpImpulseReplacesAFallInProgress(GameTestHelper helper) {
        var entity = body(helper);
        MovementComponent mover = entity.movement();

        // ⚠️ It has to be genuinely airborne, not merely told it is: forcing the falling mode on a
        // body standing on the floor is undone by the transition rules on the same tick — that is
        // them working — and what this then measured was a jump applied to a body at rest, which
        // proves nothing about replacing a fall. So throw it up first and wait for the way down.
        // ⚠️⚠️ And it is thrown up with ApplyVelocity rather than JumpImpulse, which is a fact
        // about JumpImpulse worth knowing: it sets the vertical speed and does NOT change the mode,
        // so on a body standing on the floor the walking mode absorbs it on the same tick. Unreal's
        // FJumpImpulseEffect is the same and its callers change the mode themselves.
        tick(entity, 4);
        mover.queueInstantEffect(ApplyVelocityEffect.of(0f, 8f, 0f)
                .forcing(com.lowdragmc.entitystudio.core.movement.MovementModes.FALLING));
        float falling = 0f;
        for (int i = 0; i < 60 && falling > -1f; i++) {
            tick(entity, 1);
            falling = mover.state().velocity.y;
        }
        assertTrue(helper, "it should be falling by now, got " + falling, falling < -1f);

        mover.queueInstantEffect(JumpImpulseEffect.of(9f));
        tick(entity, 1);
        assertTrue(helper, "the jump replaced the fall rather than being added to it, got "
                        + mover.state().velocity.y,
                mover.state().velocity.y > 6f);
        helper.succeed();
    }

    /**
     * A teleport moves the body, and the facing it asks for reaches {@code MoveState} rather than
     * only the entity — or the first tick that turned the body toward its movement would undo it.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aTeleportMovesTheBodyAndCanTurnIt(GameTestHelper helper) {
        var entity = body(helper);
        MovementComponent mover = entity.movement();
        tick(entity, 2);

        double wasX = entity.getX();
        mover.queueInstantEffect(TeleportEffect.to(wasX + 6, entity.getY(), entity.getZ())
                .facing(90f));
        tick(entity, 1);

        assertTrue(helper, "the body moved six blocks with no sweep, got "
                        + (entity.getX() - wasX),
                Math.abs(entity.getX() - wasX - 6) < 0.5);
        assertTrue(helper, "and the STATE's facing was set, got " + mover.state().yaw,
                Math.abs(mover.state().yaw - 90f) < 1f);
        helper.succeed();
    }

    /**
     * ⚠️ A proxy refuses. It does not simulate its own movement, so an effect applied there would
     * be overwritten by the next packet — and under forward prediction it would be applied twice,
     * once locally and once in the state that arrives.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aProxyRefusesToQueueOne(GameTestHelper helper) {
        var entity = body(helper);
        MovementComponent mover = entity.movement();
        mover.assumeRole(com.lowdragmc.entitystudio.runtime.movement.MovementRole.SIMULATED);
        assertTrue(helper, "a proxy queues nothing",
                !mover.queueInstantEffect(JumpImpulseEffect.of(8f)));
        helper.succeed();
    }
}
