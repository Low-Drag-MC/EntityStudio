package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.movement.MovementModes;
import com.lowdragmc.entitystudio.core.movement.instant.ApplyVelocityEffect;
import com.lowdragmc.entitystudio.core.movement.instant.JumpImpulseEffect;
import com.lowdragmc.entitystudio.core.movement.instant.TeleportEffect;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptRunner;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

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

    private InstantEffectGameTest() {}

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
        assertTrue(
                helper,
                "the mover took the effect",
                mover.queueInstantEffect(ApplyVelocityEffect.of(0f, 12f, 0f)
                        .forcing(com.lowdragmc.entitystudio.core.movement.MovementModes.FALLING)));

        tick(entity, 1);
        float afterOne = mover.state().velocity.y;
        assertTrue(helper, "it went up, got " + afterOne, afterOne > 6f);

        // ⚠️ Gravity is pulling it down every tick, so "applied again" does not look like a bigger
        // number — it looks like the number NOT falling. Two ticks of falling is unmistakable.
        tick(entity, 2);
        float afterThree = mover.state().velocity.y;
        assertTrue(
                helper,
                "and it was not re-applied — it should be slowing under gravity, got " + afterThree + " after "
                        + afterOne,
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
        tick(entity, 4); // settle onto the floor

        mover.queueInstantEffect(ApplyVelocityEffect.of(0f, 10f, 0f)
                .forcing(com.lowdragmc.entitystudio.core.movement.MovementModes.FALLING));
        tick(entity, 1);

        assertEq(
                helper,
                "the body is in the mode the effect named",
                com.lowdragmc.entitystudio.core.movement.MovementModes.FALLING,
                mover.state().modeId);
        assertTrue(
                helper,
                "and it kept the speed it was given rather than being ground down, got " + mover.state().velocity.y,
                mover.state().velocity.y > 6f);
        helper.succeed();
    }

    /** A jump replaces the fall rather than being added to it — the same claim, on a real body. */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aJumpImpulseReplacesAFallInProgress(GameTestHelper helper) {
        var entity = body(helper);
        MovementComponent mover = entity.movement();

        // ⚠️ It has to be genuinely airborne to prove anything: a jump applied to a body at rest
        // says nothing about REPLACING a fall. So throw it up first and wait for the way down.
        // ⚠️⚠️ Thrown up with JumpImpulse ITSELF, from the ground. This used to use ApplyVelocity
        // because JumpImpulse did not change the movement mode and so did nothing to a standing
        // body — and that was written up as "Unreal is the same". It is not: UE's
        // FJumpImpulseEffect writes AirMovementModeName before the velocity. The empty reading was
        // the bug, not a fact about the engine.
        tick(entity, 4);
        mover.queueInstantEffect(JumpImpulseEffect.of(8f));
        float falling = 0f;
        for (int i = 0; i < 60 && falling > -1f; i++) {
            tick(entity, 1);
            falling = mover.state().velocity.y;
        }
        assertTrue(helper, "it should be falling by now, got " + falling, falling < -1f);

        mover.queueInstantEffect(JumpImpulseEffect.of(9f));
        tick(entity, 1);
        assertTrue(
                helper,
                "the jump replaced the fall rather than being added to it, got " + mover.state().velocity.y,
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
        mover.queueInstantEffect(
                TeleportEffect.to(wasX + 6, entity.getY(), entity.getZ()).facing(90f));
        tick(entity, 1);

        assertTrue(
                helper,
                "the body moved six blocks with no sweep, got " + (entity.getX() - wasX),
                Math.abs(entity.getX() - wasX - 6) < 0.5);
        assertTrue(
                helper,
                "and the STATE's facing was set, got " + mover.state().yaw,
                Math.abs(mover.state().yaw - 90f) < 1f);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>An effect that changes the mode runs the mode's own enter and exit hooks.</b>
     *
     * <p>An instant effect changes the mode by <b>writing {@code state.modeId}</b>, and the
     * solver's {@code switchMode} — the only thing that fires {@code onExit}/{@code onEnter} — is
     * reached from the transition rules and from a mode's own request, neither of which is
     * involved here. So the hooks were skipped: the mode being left never tidied up and the mode
     * being entered never initialised. Unreal has the same seam and closes it in
     * {@code UpdateWorkingStateFromSyncState}.
     *
     * <p>⚠️⚠️ On a mover with <b>two modes of its own and no transition rules</b>, not on the stock
     * character. The first version used the character's modes and read {@code es:falling} where it
     * expected {@code es:flying} — which was the transition rules doing their job, exactly as
     * {@code ChangeModeEffect} documents ("a request, not a lock"). A test of the hooks must not
     * also be a test of the rules, or it cannot tell a missing hook from a rule disagreeing.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void changingModeRunsTheModesOwnHooks(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 4, 1));
        HookRecordingMover mover = new HookRecordingMover();
        mover.setTarget(new com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget(entity));

        mover.tickMovement();
        assertEq(helper, "it starts in the first mode", HookRecordingMover.FIRST, mover.modeId());
        ENTERED.setLength(0);
        EXITED.setLength(0);

        assertTrue(helper, "queued", mover.queueNextMode(HookRecordingMover.SECOND));
        mover.tickMovement();

        assertEq(helper, "the body is in the mode it was sent to", HookRecordingMover.SECOND, mover.modeId());
        assertEq(helper, "the mode it left was told so", HookRecordingMover.FIRST, EXITED.toString());
        assertEq(helper, "and the mode it entered was told so", HookRecordingMover.SECOND, ENTERED.toString());

        // ⭐ And a re-entry, which the before/after comparison cannot see on its own
        ENTERED.setLength(0);
        EXITED.setLength(0);
        assertTrue(helper, "re-entry queued", mover.queueNextMode(HookRecordingMover.SECOND, true));
        mover.tickMovement();
        assertEq(helper, "re-entering leaves the mode", HookRecordingMover.SECOND, EXITED.toString());
        assertEq(helper, "and enters it again", HookRecordingMover.SECOND, ENTERED.toString());
        helper.succeed();
    }

    /**
     * ⭐ <b>A request's suggested mode puts the body there, hooks and all, for the tick it rides</b>
     * — Unreal's {@code SuggestedMovementMode}, queued before the tick is simulated. And the two
     * ways it must not go wrong: a suggestion is not latched (the next tick without one leaves the
     * body wherever it is), and a mode the body does not have is ignored rather than written — which
     * froze the body, since the solver skips every tick of a mode it cannot find.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aSuggestedModeIsEnteredForItsTickAndAnUnknownOneIgnored(GameTestHelper helper) {
        ESGameTestHelpers.buildFloor(helper);
        var entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(1, 4, 1));
        HookRecordingMover mover = new HookRecordingMover();
        mover.setTarget(new com.lowdragmc.entitystudio.runtime.movement.EntityMovementTarget(entity));
        mover.tickMovement();
        ENTERED.setLength(0);

        mover.setSuggestedMovementMode(HookRecordingMover.SECOND);
        mover.tickMovement();
        assertEq(helper, "the body is in the suggested mode", HookRecordingMover.SECOND, mover.modeId());
        assertEq(helper, "and entered it properly", HookRecordingMover.SECOND, ENTERED.toString());

        assertTrue(helper, "queued", mover.queueNextMode(HookRecordingMover.FIRST));
        mover.tickMovement();
        mover.tickMovement(); // no suggestion on this one
        assertEq(
                helper,
                "a suggestion lasts its tick, it is not a standing order",
                HookRecordingMover.FIRST,
                mover.modeId());

        mover.setSuggestedMovementMode("test:no_such_mode");
        mover.tickMovement();
        assertEq(
                helper,
                "a mode the body does not have is ignored, not entered",
                HookRecordingMover.FIRST,
                mover.modeId());
        mover.queueNextMode("test:no_such_mode");
        mover.tickMovement();
        assertEq(helper, "and the same through the instant-effect channel", HookRecordingMover.FIRST, mover.modeId());
        helper.succeed();
    }

    /**
     * ⭐ <b>{@code Queue Next Mode(flying)} flies a body until something sends it on</b> — with no
     * leave to fly, which a studio entity never has. Unreal's {@code QueueNextMode} into its flying,
     * which is what a montage that rises is played in (the wither queen's moves that fly, {@code AresMoves});
     * sent to falling afterwards, it drops and lands like any fall.
     *
     * <p>Through the node, on the body's own tree with the target unwired, because that is how the
     * example uses it: the owner is who it acts on.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void queueNextModeFliesABodyUntilItIsSentOn(GameTestHelper helper) {
        var entity = body(helper);
        MovementComponent mover = entity.movement();
        tick(entity, 4);
        assertEq(helper, "standing on the floor first", MovementModes.WALKING, mover.modeId());

        runOnOwner(mover, queueNextModeScript(MovementModes.FLYING));
        double height = entity.getY();
        tick(entity, 10);
        assertEq(helper, "flying ten ticks later, with no leave to fly", MovementModes.FLYING, mover.modeId());
        assertEq(helper, "and holding its height rather than falling", height, entity.getY(), 1e-3);

        // up off the floor, or falling finds the ground under it on the tick it starts and the
        // rules have it walking before anything can see it fall
        mover.queueInstantEffect(ApplyVelocityEffect.of(0f, 10f, 0f));
        tick(entity, 4);
        assertTrue(
                helper,
                "it went up and stays up, got " + (entity.getY() - height),
                entity.getY() - height > 0.3 && MovementModes.FLYING.equals(mover.modeId()));

        runOnOwner(mover, queueNextModeScript(MovementModes.FALLING));
        tick(entity, 1);
        assertEq(helper, "sent on, it falls", MovementModes.FALLING, mover.modeId());
        for (int i = 0; i < 40 && !MovementModes.WALKING.equals(mover.modeId()); i++) {
            tick(entity, 1);
        }
        assertEq(helper, "and lands", MovementModes.WALKING, mover.modeId());
        helper.succeed();
    }

    /** {@code Begin Play -> Queue Next Mode(mode)}, the target left unwired. */
    private static CompoundTag queueNextModeScript(String mode) {
        CustomGraphModelImpl model = new EsScriptGraph().graphModel;
        NodeModel begin = GraphAuthoring.addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel queue =
                GraphAuthoring.addFunction(model, MovementComponent.class, "queueNextMode", new Vector2f(300, 0));
        GraphAuthoring.setInputConstant(queue, "desiredModeName", mode);
        GraphAuthoring.wire(model, begin, "next", queue, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A run of the script on the mover's own tree, the way a Begin Play would arrive. */
    private static void runOnOwner(MovementComponent mover, CompoundTag script) {
        EsScriptRunner runner = EsScriptRunner.of(script);
        runner.execute(
                ScriptContext.of(mover.owner(), null, 0.05f, null),
                runner.graph().entriesOf(EsScriptNodes.BeginPlay.class));
    }

    private static final StringBuilder ENTERED = new StringBuilder();
    private static final StringBuilder EXITED = new StringBuilder();

    /** Two modes, no transition rules — so what happens is the effect and the hooks, nothing else. */
    private static final class HookRecordingMover extends MovementComponent {
        static final String FIRST = "test:first";
        static final String SECOND = "test:second";

        @Override
        public String type() {
            return "test_hook_recording_movement";
        }

        @Override
        protected com.lowdragmc.entitystudio.core.movement.ModeTable buildModes(
                com.lowdragmc.entitystudio.core.movement.ModeTable table) {
            return table.put(recording(FIRST)).put(recording(SECOND)).starting(FIRST);
        }
    }

    private static com.lowdragmc.entitystudio.core.movement.MovementMode recording(String id) {
        return new com.lowdragmc.entitystudio.core.movement.MovementMode() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public com.lowdragmc.entitystudio.core.tags.GameplayTagContainer gameplayTags() {
                // no gravity, no floor: nothing to make a rule want another mode
                return com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.of(
                        com.lowdragmc.entitystudio.core.movement.MoverTags.IS_FLYING);
            }

            @Override
            public void generateMove(
                    com.lowdragmc.entitystudio.core.movement.MoveState state,
                    com.lowdragmc.entitystudio.core.movement.MoveInput input,
                    com.lowdragmc.entitystudio.core.movement.MoveEnv env,
                    com.lowdragmc.entitystudio.core.movement.SharedSettings settings,
                    com.lowdragmc.entitystudio.core.movement.ProposedMove out) {}

            @Override
            public void simulate(
                    com.lowdragmc.entitystudio.core.movement.MoveState state,
                    com.lowdragmc.entitystudio.core.movement.MoveInput input,
                    com.lowdragmc.entitystudio.core.movement.MoveEnv env,
                    com.lowdragmc.entitystudio.core.movement.SharedSettings settings,
                    com.lowdragmc.entitystudio.core.movement.ProposedMove proposed,
                    com.lowdragmc.entitystudio.core.movement.MoveExecutor executor,
                    com.lowdragmc.entitystudio.core.movement.MoveExecutor.SweepResult sweep) {}

            @Override
            public void onEnter(
                    com.lowdragmc.entitystudio.core.movement.MoveState state,
                    String from,
                    com.lowdragmc.entitystudio.core.movement.MoveEnv env) {
                ENTERED.setLength(0);
                ENTERED.append(id);
            }

            @Override
            public void onExit(
                    com.lowdragmc.entitystudio.core.movement.MoveState state,
                    String to,
                    com.lowdragmc.entitystudio.core.movement.MoveEnv env) {
                EXITED.setLength(0);
                EXITED.append(id);
            }
        };
    }

    /**
     * ⭐⭐ <b>A teleport into a wall lifts the body clear instead of burying it.</b>
     *
     * <p>A body placed inside a block suffocates, and vanilla's own push-out then moves it
     * somewhere the mover did not decide — a displacement nothing predicted. Unreal's
     * {@code TeleportTo} resolves the destination for the same reason.
     *
     * <p>⚠️ Only a world can answer this: the unit test can say the effect honours a refusal, but
     * whether a real destination is refused is a question about blocks.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    @PrefixGameTestTemplate(false)
    public static void aTeleportIntoSolidGroundLiftsClearOfIt(GameTestHelper helper) {
        var entity = body(helper);
        MovementComponent mover = entity.movement();
        tick(entity, 4);

        // aim at the floor itself — the y the floor blocks occupy
        double floorY = helper.absolutePos(new BlockPos(1, 2, 1)).getY();
        mover.queueInstantEffect(TeleportEffect.to(entity.getX(), floorY, entity.getZ()));
        tick(entity, 1);

        assertTrue(
                helper,
                "it was lifted out of the floor, ended at " + entity.getY() + " against a floor at " + floorY,
                entity.getY() > floorY);
        assertTrue(
                helper, "and it is not inside anything", entity.level().noCollision(entity, entity.getBoundingBox()));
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
        assertTrue(helper, "a proxy queues nothing", !mover.queueInstantEffect(JumpImpulseEffect.of(8f)));
        helper.succeed();
    }
}
