package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySystemSettings;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.CharacterIntentBlock;
import com.lowdragmc.entitystudio.core.movement.MoveIntentBuilder;
import com.lowdragmc.entitystudio.core.movement.OrientationPolicy;
import com.lowdragmc.entitystudio.core.movement.turn.TurnMode;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.control.InputProducerComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESEntities;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.entity.StudioEntity;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.notify.ComboWindowNotify;
import com.lowdragmc.entitystudio.runtime.notify.InputLockWindowNotify;
import com.lowdragmc.entitystudio.runtime.notify.InterruptWindowNotify;
import com.lowdragmc.entitystudio.runtime.notify.TagWindowNotify;
import com.lowdragmc.entitystudio.runtime.notify.TurnWindowNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponents;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>Move windows, end to end</b> (doc 57): the spans of a move's montage that say what the body may do — walk, jump,
 * turn, be cut short — each crossed by a real play on a real body, or asked of a real ability system, with nothing
 * fired by hand.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MoveWindowsGameTest {

    private static final float EPS = 1e-3f;

    private MoveWindowsGameTest() {}

    // ---- a body that is asked to move, and plays montages ----

    /** Steers as the test says: a push, a held jump, a look — and the facing from a policy, or none. */
    public static final class Steer extends InputProducerComponent {
        public static final String TYPE = "estest_move_windows_steer";

        float forward;
        float strafe;
        boolean jump;
        float lookYaw = Float.NaN;
        /** Unreal's example producer's facing: the push, and the last one after it stops; else no facing at all. */
        boolean facesPush;
        /** Says nothing at all — an AI standing still with nothing to look at. */
        boolean silent;

        int overridden;
        final OrientationPolicy orientation = new OrientationPolicy();

        @Override
        public String type() {
            return TYPE;
        }

        @Override
        public void produceInput(int simTick, MoveIntentBuilder out) {
            if (silent) {
                return;
            }
            if (!Float.isNaN(lookYaw)) {
                out.look(lookYaw, 0f);
            }
            out.move(forward, strafe);
            if (jump) {
                out.set(CharacterIntentBlock.JUMP, true);
            }
            if (facesPush) {
                orientation.apply(out, true, true);
            } else {
                out.orientToNothing();
            }
        }

        @Override
        public void onOrientationOverridden() {
            overridden++;
            orientation.forget();
        }
    }

    private static boolean registered;

    private static void register() {
        if (!registered) {
            registered = true;
            ESComponents.register(Steer.TYPE, Steer::new);
        }
    }

    private static final String LOCK = "estest:mw_lock";
    private static final String WALK_OUT = "estest:mw_walk_out";
    private static final String TURN = "estest:mw_turn";

    private static Montage montage(String name, float length, NotifyEvent... windows) {
        return ESGameTestHelpers.montageOf(
                name, "swing", length, Montage.defaultSections(), ESGameTestHelpers.noBlend(), true, windows);
    }

    private static final Montage LOCK_MONTAGE = montage(
            "lock",
            2f,
            NotifyEvent.state(
                    1,
                    0.2f,
                    0.5f,
                    0,
                    new InputLockWindowNotify(
                            List.of(
                                    CharacterIntentBlock.MOVE,
                                    CharacterIntentBlock.VELOCITY,
                                    CharacterIntentBlock.JUMP),
                            false)));
    private static final Montage WALK_OUT_MONTAGE = montage(
            "walk_out",
            3f,
            NotifyEvent.state(1, 0.1f, 0.3f, 0, new InputLockWindowNotify(List.of(CharacterIntentBlock.MOVE), true)));
    private static final Montage TURN_MONTAGE = montage(
            "turn", 3f, NotifyEvent.state(1, 0.2f, 0.6f, 0, new TurnWindowNotify(TurnMode.CONTROL_ROTATION, 60f)));

    private static final String PLAYERS_ONLY = "estest:mw_players_only";
    /** Both windows, for a player's body only — and the body here is nobody's. */
    private static final Montage PLAYERS_ONLY_MONTAGE = montage(
            "players_only",
            2f,
            NotifyEvent.state(
                    1,
                    0.1f,
                    0.8f,
                    0,
                    new TurnWindowNotify(TurnMode.CONTROL_ROTATION, 60f)
                            .setSteeredBy(com.lowdragmc.entitystudio.runtime.notify.SteeredBy.PLAYER)),
            NotifyEvent.state(
                    2,
                    0.1f,
                    0.8f,
                    1,
                    new InputLockWindowNotify(List.of(CharacterIntentBlock.MOVE), false)
                            .setSteeredBy(com.lowdragmc.entitystudio.runtime.notify.SteeredBy.PLAYER)),
            NotifyEvent.state(
                    3,
                    0.1f,
                    0.8f,
                    2,
                    new InputLockWindowNotify(List.of(CharacterIntentBlock.JUMP), false)
                            .setSteeredBy(com.lowdragmc.entitystudio.runtime.notify.SteeredBy.NOT_PLAYER)));

    private static final String CONTEXT_SWING = "estest:mw_context";
    private static final String INPUT_CONTEXT = "estest:mw_window_context";
    private static final Montage CONTEXT_MONTAGE = montage(
            "context",
            2f,
            NotifyEvent.state(
                    1,
                    0.1f,
                    0.8f,
                    0,
                    new com.lowdragmc.entitystudio.runtime.notify.InputContextWindowNotify(INPUT_CONTEXT)));

    private static final String COMMITTED_SWING = "estest:mw_committed_swing";
    private static final GameplayTag SWING_COMMITTED = GameplayTag.of("estest.mw.committed");
    /** A swing committed to 1.0 — a Tag Window, what a move queued behind it waits out — and dodged out of after. */
    private static final Montage COMMITTED_SWING_MONTAGE = montage(
            "committed_swing",
            3f,
            NotifyEvent.state(1, 0f, 1f, 0, new TagWindowNotify(SWING_COMMITTED)),
            NotifyEvent.state(2, 1f, 2f, 1, new InterruptWindowNotify(List.of("estest.mw.dodge"))));

    private static ESAssets library() {
        return ESGameTestHelpers.clipLibrary(
                ref -> "swing".equals(ref)
                        ? constX("swing", "spine", 1f, 3f, false)
                        : constX("idle", "spine", 0f, 1f, true),
                ref -> null,
                ref -> switch (ref) {
                    case LOCK -> LOCK_MONTAGE;
                    case WALK_OUT -> WALK_OUT_MONTAGE;
                    case TURN -> TURN_MONTAGE;
                    case PLAYERS_ONLY -> PLAYERS_ONLY_MONTAGE;
                    case CONTEXT_SWING -> CONTEXT_MONTAGE;
                    case COMMITTED_SWING -> COMMITTED_SWING_MONTAGE;
                    default -> null;
                });
    }

    private record Body(
            StudioEntity entity,
            AnimationBlueprintComponent blueprint,
            MovementComponent mover,
            Steer steer,
            AbilitySystemComponent system) {
        MontagePlayer montages() {
            return blueprint.montages();
        }

        double x() {
            return entity.getX();
        }

        double z() {
            return entity.getZ();
        }
    }

    private static Body body(GameTestHelper helper) {
        register();
        ESGameTestHelpers.buildFloor(helper);
        StudioEntity entity = helper.spawn(ESEntities.STUDIO_ENTITY.get(), new BlockPos(2, 2, 2));
        AnimationBlueprintComponent blueprint = ESGameTestHelpers.giveBlueprint(
                entity, ESGameTestHelpers.montageSlotBlueprint("idle"), library(), root -> {
                    root.addComponent(new CharacterMovementComponent());
                    root.addComponent(new Steer());
                    root.addComponent(new AbilitySystemComponent());
                });
        blueprint.setUpdateRateOptimization(false);
        MovementComponent mover = ESEntityRuntime.mover(entity);
        Steer steer = blueprint.owner().getComponent(Steer.class);
        AbilitySystemComponent system = blueprint.owner().getComponent(AbilitySystemComponent.class);
        if (mover == null || steer == null || system == null) {
            throw new IllegalStateException("the body did not build");
        }
        // settle onto the floor
        for (int i = 0; i < 10; i++) {
            ESGameTestHelpers.frameThenTick(entity);
        }
        return new Body(entity, blueprint, mover, steer, system);
    }

    private static void until(GameTestHelper helper, Body body, String what, BooleanSupplier done, int limit) {
        for (int i = 0; i < limit && !done.getAsBoolean(); i++) {
            ESGameTestHelpers.frameThenTick(body.entity());
        }
        assertTrue(helper, what + " (within " + limit + " ticks)", done.getAsBoolean());
    }

    private static void ticks(Body body, int count) {
        for (int i = 0; i < count; i++) {
            ESGameTestHelpers.frameThenTick(body.entity());
        }
    }

    // ---- the input lock ----

    /**
     * ⭐ <b>"攻击的时候不可以一边打一边跳"</b>: for the length of the window the body neither walks nor jumps, whatever
     * its input asks; when it closes the walk comes straight back, and a jump held through it waits to be let go of.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anInputLockWindowHoldsTheWalkAndTheJumpForItsSpan(GameTestHelper helper) {
        Body body = body(helper);
        body.steer().forward = 1f;
        ticks(body, 3);
        Vec3 before = body.entity().position();
        ticks(body, 2);
        assertTrue(helper, "set up: it walks", body.entity().position().distanceTo(before) > 0.1);

        body.montages().play(LOCK_MONTAGE, LOCK, 1f, 0f, true);
        until(
                helper,
                body,
                "the window opened",
                () -> body.mover().inputLocks().isLocked(CharacterIntentBlock.MOVE),
                10);
        ticks(body, 2); // the push it had already built goes
        body.steer().jump = true;
        Vec3 held = body.entity().position();
        ticks(body, 4);
        Vec3 after = body.entity().position();
        assertEq(
                helper,
                "⭐ it does not walk inside the window",
                0.0,
                Math.hypot(after.x - held.x, after.z - held.z),
                0.02);
        assertEq(helper, "⭐ nor jump", held.y, after.y, 0.01);

        until(
                helper,
                body,
                "the window closed",
                () -> !body.mover().inputLocks().isLocked(CharacterIntentBlock.MOVE),
                12);
        double floor = body.entity().getY();
        Vec3 freed = body.entity().position();
        ticks(body, 3);
        assertTrue(
                helper,
                "⭐ the walk comes back the tick it closes",
                Math.hypot(body.x() - freed.x, body.z() - freed.z) > 0.1);
        assertEq(
                helper,
                "⭐ but the jump held through it does not fire",
                floor,
                body.entity().getY(),
                0.01);
        assertTrue(
                helper,
                "it waits to be let go of",
                body.mover().inputLocks().isWaitingForRelease(CharacterIntentBlock.JUMP));

        body.steer().jump = false;
        ticks(body, 2);
        assertTrue(helper, "let go of, forgotten", body.mover().inputLocks().isEmpty());
        body.steer().jump = true;
        until(helper, body, "pressed again, a jump", () -> body.entity().getY() > floor + 0.1, 6);
        helper.succeed();
    }

    /**
     * ⭐ <b>Walking out of the tail of a swing, with no script</b>: once the window has passed, the first request to
     * move ends the ability playing the montage — and before it has passed, a push does not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void moveEndsTheAbilityOnceItsLockWindowHasPassed(GameTestHelper helper) {
        Body body = body(helper);
        int handle = body.system()
                .grantAbility(GameplayAbilities.define("estest:mw_swing", AbilitySettings.NONE, () -> run -> {}), 1);
        assertTrue(helper, "set up: it starts", body.system().tryActivateAbility(handle));
        AbilityActivation run = body.system().activation(handle);
        body.system().playMontage(run, WALK_OUT, 1f, "", 0f);
        MontageInstance play = body.montages().activeInstance(WALK_OUT_MONTAGE);
        assertTrue(
                helper,
                "set up: its montage plays",
                play != null && body.system().isAnimatingAbility(run));

        until(
                helper,
                body,
                "the window opened",
                () -> body.mover().inputLocks().isLocked(CharacterIntentBlock.MOVE),
                6);
        body.steer().forward = 1f;
        ticks(body, 2);
        assertTrue(helper, "⭐ a push inside the window ends nothing", run.isActive() && play.isActive());

        until(helper, body, "⭐ and once it has passed, the push ends the move", () -> !run.isActive(), 10);
        assertTrue(helper, "and its play with it", !play.isActive());
        helper.succeed();
    }

    /** A montage nothing plays through an ability is stopped with its own blend out; one with the box unticked plays on. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void moveStopsAMontageNoAbilityPlaysAndOnlyWhereTheWindowSaysSo(GameTestHelper helper) {
        Body body = body(helper);
        body.montages().play(WALK_OUT_MONTAGE, WALK_OUT, 1f, 0f, true);
        MontageInstance play = body.montages().activeInstance(WALK_OUT_MONTAGE);
        until(helper, body, "the window passed", () -> play.position() > 0.5f, 14);
        assertTrue(helper, "set up: standing still, it plays on", play.isActive());
        body.steer().forward = 1f;
        until(helper, body, "⭐ the push stops it", () -> !play.isActive(), 3);

        body.steer().forward = 0f;
        body.montages().play(LOCK_MONTAGE, LOCK, 1f, 0f, true);
        MontageInstance locked = body.montages().activeInstance(LOCK_MONTAGE);
        until(helper, body, "its window passed", () -> locked.position() > 0.9f, 24);
        body.steer().forward = 1f;
        ticks(body, 3);
        assertTrue(helper, "a lock that does not end the move on a push leaves it playing", locked.isActive());
        helper.succeed();
    }

    // ---- the turn window ----

    /**
     * ⭐ <b>"放 laser 的时候鼠标转就直接控制角色转向"</b>: a body whose input asks for no facing at all — withered standing
     * still — turns after where it looks inside the window, at the window's rate, and stops where the window closes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTurnWindowTurnsTheBodyAfterTheLookAtItsRate(GameTestHelper helper) {
        Body body = body(helper);
        body.steer().lookYaw = 90f;
        body.mover().state().yaw = 0f;
        ticks(body, 2);
        assertEq(
                helper,
                "set up: looking away, it does not turn",
                0f,
                body.mover().yaw(),
                EPS);

        body.montages().play(TURN_MONTAGE, TURN, 1f, 0f, true);
        until(helper, body, "the window turned it", () -> Math.abs(body.mover().yaw()) > 1f, 10);
        float from = body.mover().yaw();
        ticks(body, 4);
        assertEq(
                helper,
                "⭐ toward the look, at the window's 60°/s — 3° a tick",
                from + 12f,
                body.mover().yaw(),
                0.5f);
        assertTrue(helper, "and the producer heard its facing was overruled", body.steer().overridden > 0);

        until(helper, body, "the window closed", () -> body.mover().turnOverride() == null, 14);
        ticks(body, 1);
        float closed = body.mover().yaw();
        ticks(body, 3);
        assertEq(
                helper,
                "⭐ its own rules again: no facing asked, no turn",
                closed,
                body.mover().yaw(),
                EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>The body does not turn back to where its player was heading before the window</b>: a producer that keeps
     * facing the last push (Unreal's maintain-last-orientation, our player's default) forgets it while a window
     * overrules it — or the tick the window closed, the body would swing back to it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTurnWindowLeavesNoOldFacingToTurnBackTo(GameTestHelper helper) {
        Body body = body(helper);
        body.mover().settings().characterMovement().turningRate = -1f;
        body.steer().facesPush = true;
        body.steer().strafe = 1f; // hard left of where it faces
        ticks(body, 3);
        body.steer().strafe = 0f;
        ticks(body, 2);
        float heading = body.mover().yaw();
        assertTrue(helper, "set up: it faced its push and holds it — " + heading, Math.abs(heading) > 45f);

        body.steer().lookYaw = heading + 120f;
        body.mover()
                .pushTurnOverride(
                        com.lowdragmc.entitystudio.core.movement.turn.TurnOverride.of(TurnMode.CONTROL_ROTATION, -1f));
        ticks(body, 3);
        float turned = body.mover().yaw();
        assertEq(
                helper,
                "the override turned it to the look",
                0f,
                com.lowdragmc.entitystudio.core.movement.MovementUtils.wrapDegrees(turned - heading - 120f),
                1f);

        body.mover().popTurnOverride(body.mover().turnOverride());
        ticks(body, 4);
        assertEq(
                helper,
                "⭐ and once it is gone the body stays there, not back to the old push",
                turned,
                body.mover().yaw(),
                1f);
        helper.succeed();
    }

    /**
     * ⭐ <b>A tick nobody steers still holds the window</b>: an AI that says nothing — no request applied — under a
     * Locked override does not turn for what else asks it to face, and once the override is gone it does at once (the
     * held request carries no stale override).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTickNobodySteersStillHoldsTheTurn(GameTestHelper helper) {
        Body body = body(helper);
        body.steer().silent = true;
        body.mover().settings().characterMovement().turningRate = -1f;
        body.mover().state().yaw = 0f;
        var locked = com.lowdragmc.entitystudio.core.movement.turn.TurnOverride.of(TurnMode.LOCKED, 0f);
        body.mover().pushTurnOverride(locked);
        org.joml.Vector3f east =
                com.lowdragmc.entitystudio.core.movement.Orientation.forward(90f, 0f, new org.joml.Vector3f());
        for (int i = 0; i < 3; i++) {
            body.mover().setOrientationIntent(east);
            ticks(body, 1);
        }
        assertEq(helper, "⭐ held where it faced", 0f, body.mover().yaw(), EPS);
        body.mover().popTurnOverride(locked);
        body.mover().setOrientationIntent(east);
        ticks(body, 1);
        assertEq(
                helper,
                "⭐ and turned once the override went",
                90f,
                com.lowdragmc.entitystudio.core.movement.MovementUtils.wrapDegrees(
                        body.mover().yaw()),
                0.5f);
        helper.succeed();
    }

    /**
     * ⭐ <b>"The keys steer the swing, but may not walk"</b>: a turn following the push inside a lock on the push turns
     * the body toward the push — the facing is read off the request before the lock takes the push out — and the body
     * stays where it is.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTurnFollowingThePushSteersInsideALockOnIt(GameTestHelper helper) {
        Body body = body(helper);
        body.mover().state().yaw = 0f;
        body.mover().inputLocks().lock(CharacterIntentBlock.MOVE, true);
        body.mover()
                .pushTurnOverride(
                        com.lowdragmc.entitystudio.core.movement.turn.TurnOverride.of(TurnMode.MOVEMENT, -1f));
        body.steer().strafe = 1f; // hard left of where it faces
        Vec3 from = body.entity().position();
        ticks(body, 3);
        assertEq(
                helper,
                "⭐ turned to face its push",
                90f,
                Math.abs(com.lowdragmc.entitystudio.core.movement.MovementUtils.wrapDegrees(
                        body.mover().yaw())),
                1f);
        assertEq(helper, "⭐ and did not walk", 0.0, Math.hypot(body.x() - from.x, body.z() - from.z), 0.02);
        helper.succeed();
    }

    /**
     * ⭐ <b>Steered By</b>: a window for a player's body passes a body nobody steers by, and one for a body no player
     * steers holds it — what lets the worn queen's laser follow the mouse and leave the boss's to its brain.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWindowHoldsOnlyTheBodiesItIsFor(GameTestHelper helper) {
        Body body = body(helper);
        body.montages().play(PLAYERS_ONLY_MONTAGE, PLAYERS_ONLY, 1f, 0f, true);
        until(
                helper,
                body,
                "the not-player window opened",
                () -> body.mover().inputLocks().isLocked(CharacterIntentBlock.JUMP),
                8);
        assertTrue(
                helper,
                "⭐ a player's turn window does not turn a body nobody steers",
                body.mover().turnOverride() == null);
        assertTrue(
                helper,
                "⭐ nor does a player's lock hold it",
                !body.mover().inputLocks().isLocked(CharacterIntentBlock.MOVE));
        helper.succeed();
    }

    /**
     * ⭐ <b>An Input Context Window is the local player's keys only</b>: crossed on a body the server steers, it asks
     * for nothing — as Unreal's local player subsystem is only on the machine with the keyboard. (The player's own client
     * adding it for the window's span is the snow sword scenario's.)
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anInputContextWindowOnABodyTheServerSteersAsksForNothing(GameTestHelper helper) {
        Body body = body(helper);
        body.montages().play(CONTEXT_MONTAGE, CONTEXT_SWING, 1f, 0f, true);
        MontageInstance play = body.montages().activeInstance(CONTEXT_MONTAGE);
        until(helper, body, "inside its window", () -> play.position() > 0.3f, 10);
        assertTrue(
                helper,
                "⭐ no context asked for",
                !com.lowdragmc.entitystudio.runtime.input.MappingContexts.isAdded(INPUT_CONTEXT));
        helper.succeed();
    }

    // ---- the interruptible window ----

    private static final String SWING = "estest:mw_swing_windows";
    private static final String PLAIN = "estest:mw_swing_plain";
    /** The recovery, 1.0–1.5 of a 2 s swing, may be dodged out of. */
    private static final Montage SWING_MONTAGE = montage(
            "swing_windows",
            2f,
            NotifyEvent.state(1, 1.0f, 0.5f, 0, new InterruptWindowNotify(List.of("estest.mw.dodge"))));

    private static final Montage PLAIN_MONTAGE = montage("swing_plain", 2f);

    private static final String FIRM = "estest:mw_swing_firm";
    /**
     * A 1 s swing committed to its end — a window over the whole of it that lets in nothing here — blending out over
     * its last 0.3 s, as a parry's swing does over its last 0.15.
     */
    private static final Montage FIRM_MONTAGE = ESGameTestHelpers.montageOf(
            "swing_firm",
            "swing",
            1f,
            Montage.defaultSections(),
            new com.lowdragmc.entitystudio.core.montage.MontageBlend(
                    0.3f, com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.LINEAR, ""),
            true,
            NotifyEvent.state(1, 0f, 1f, 0, new InterruptWindowNotify(List.of("estest.mw.nothing"))));

    private static final String PARRIED = "estest:mw_swing_parried";
    /** A 2 s swing a parry may cut anywhere — and nothing else. */
    private static final Montage PARRIED_MONTAGE = montage(
            "swing_parried",
            2f,
            NotifyEvent.state(1, 0f, 2f, 0, new InterruptWindowNotify(List.of("estest.mw.parry"))));

    private static final ESAssets ABILITY_LIBRARY = ESGameTestHelpers.clipLibrary(
            ref -> constX("swing", "spine", 1f, 3f, false), ref -> null, ref -> switch (ref) {
                case SWING -> SWING_MONTAGE;
                case PLAIN -> PLAIN_MONTAGE;
                case FIRM -> FIRM_MONTAGE;
                case PARRIED -> PARRIED_MONTAGE;
                default -> null;
            });

    private static <T extends AbilitySystemComponent> T bare(T system) {
        ESObject root = new ESObject();
        root.addComponent(system);
        root.addComponent(new AnimationBlueprintComponent());
        PrefabInstance.in(ABILITY_LIBRARY).editor(true).adopt(root);
        return system;
    }

    private static MontagePlayer montagesOf(AbilitySystemComponent system) {
        return system.owner().getComponent(AnimationBlueprintComponent.class).montages();
    }

    private static AbilityDef ability(String name, String tag, List<String> cancels, float buffer) {
        return GameplayAbilities.define(
                "estest:mw_" + name,
                new AbilitySettings(
                                GameplayTagContainer.ofNames(List.of(tag)),
                                null,
                                null,
                                cancels.isEmpty() ? null : GameplayTagContainer.ofNames(cancels),
                                null,
                                "",
                                "",
                                null,
                                null)
                        .withBufferSeconds(buffer),
                () -> run -> {});
    }

    // ⚠️ Defined as each test asks, not in static fields: the Java ability registry is the running game's, and a
    // definition made as the class loads is gone by the time the server runs the test
    private static AbilityDef attack() {
        return ability("attack", "estest.mw.attack", List.of(), 0f);
    }

    private static AbilityDef dodge() {
        return ability("dodge", "estest.mw.dodge", List.of("estest.mw.attack"), 0f);
    }

    private static AbilityDef hit() {
        return ability("hit", "estest.mw.hit", List.of("estest.mw.attack"), 0f);
    }

    private static AbilityDef buff() {
        return ability("buff", "estest.mw.buff", List.of(), 0f);
    }

    private static AbilityDef waitingDodge() {
        return ability("waiting_dodge", "estest.mw.dodge", List.of("estest.mw.attack"), 1f);
    }

    private static AbilityDef briefDodge() {
        return ability("brief_dodge", "estest.mw.dodge", List.of("estest.mw.attack"), 0.2f);
    }

    private static AbilityActivation swing(AbilitySystemComponent system, String montage) {
        int handle = system.grantAbility(attack(), 1);
        if (!system.tryActivateAbility(handle)) {
            throw new IllegalStateException("the attack did not start: " + system.whyNotActivate(handle));
        }
        AbilityActivation run = system.activation(handle);
        system.playMontage(run, montage, 1f, "", 0f);
        return run;
    }

    private static void advance(AbilitySystemComponent system, float seconds) {
        for (float done = 0f; done < seconds - 1e-4f; done += 0.05f) {
            montagesOf(system).advance(0.05f);
            system.updateTick(0.05f);
        }
    }

    /**
     * ⭐⭐ <b>GAS's two sides, joined</b>: the dodge says it cancels attacks; the attack's montage says when — outside its
     * window the dodge is refused, inside it the dodge starts and cuts the attack short. What no window lists (a hit
     * reaction) is refused all through; what cancels nothing (a buff) is never asked.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anInterruptibleWindowIsWhenWhatCancelsTheMoveMay(GameTestHelper helper) {
        GameplayTag failTag = GameplayTag.of("estest.mw.fail.window");
        GameplayTag was = AbilitySystemSettings.activateFailInterruptWindowTag;
        AbilitySystemSettings.activateFailInterruptWindowTag = failTag;
        try {
            AbilitySystemComponent system = bare(new AbilitySystemComponent());
            AbilityActivation attack = swing(system, SWING);
            int dodge = system.grantAbility(dodge(), 1);
            int hit = system.grantAbility(hit(), 1);
            int buff = system.grantAbility(buff(), 1);

            assertTrue(helper, "⭐ the swing's blow cannot be dodged out of", !system.tryActivateAbility(dodge));
            assertTrue(
                    helper,
                    "it is the window that says so",
                    system.internalTryActivateAbilityFailureTags().hasTagExact(failTag));
            assertTrue(
                    helper,
                    "and the debugger reads why: " + system.whyNotActivate(dodge),
                    String.valueOf(system.whyNotActivate(dodge)).contains("window"));
            assertTrue(helper, "a buff, which cancels nothing, is not asked", system.tryActivateAbility(buff));
            assertTrue(helper, "and the attack runs on", attack.isActive());

            advance(system, 1.1f);
            assertTrue(
                    helper,
                    "⭐ a hit reaction no window lists is refused even in the recovery",
                    !system.tryActivateAbility(hit));
            assertTrue(helper, "⭐ the dodge it lists starts", system.tryActivateAbility(dodge));
            assertTrue(helper, "and cuts the attack short", !attack.isActive());
        } finally {
            AbilitySystemSettings.activateFailInterruptWindowTag = was;
        }
        helper.succeed();
    }

    /** A montage with no window is cut short whenever something cancels it — as before; an uncancellable run is never. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void noWindowIsAsBeforeAndAnUncancellableRunAsksNothing(GameTestHelper helper) {
        AbilitySystemComponent plain = bare(new AbilitySystemComponent());
        AbilityActivation attack = swing(plain, PLAIN);
        assertTrue(
                helper,
                "⭐ no window on it: the hit reaction cuts it at once",
                plain.tryActivateAbility(plain.grantAbility(hit(), 1)));
        assertTrue(helper, "and it is cut", !attack.isActive());

        AbilitySystemComponent firm = bare(new AbilitySystemComponent());
        AbilityActivation committed = swing(firm, SWING);
        committed.setCanBeCanceled(false);
        assertTrue(
                helper,
                "a run that cannot be cancelled is not cancelled, so the window does not refuse",
                firm.tryActivateAbility(firm.grantAbility(dodge(), 1)));
        assertTrue(helper, "and it runs on", committed.isActive());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>"可以配置，比如是否缓冲，缓冲多久"</b>: a dodge that buffers, pressed during the blow, comes out the tick the
     * recovery opens; one whose buffer runs out first never does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBufferedPressComesOutWhenItsWindowOpens(GameTestHelper helper) {
        AbilitySystemComponent system = bare(new AbilitySystemComponent());
        AbilityActivation attack = swing(system, SWING);
        int dodge = system.grantAbility(waitingDodge(), 1);
        advance(system, 0.3f);
        assertTrue(helper, "pressed in the blow: not now", !system.tryActivateAbility(dodge));
        assertTrue(helper, "⭐ but waiting", system.hasBufferedStart() && system.bufferedStartHandle() == dodge);

        advance(system, 0.6f);
        assertTrue(helper, "still in the blow: still waiting", system.hasBufferedStart() && attack.isActive());
        advance(system, 0.15f);
        assertTrue(
                helper,
                "⭐ the recovery opened: it came out",
                system.activation(dodge) != null && system.activation(dodge).isActive());
        assertTrue(helper, "and cut the attack short", !attack.isActive());
        assertTrue(helper, "nothing waits any more", !system.hasBufferedStart());

        AbilitySystemComponent brief = bare(new AbilitySystemComponent());
        AbilityActivation second = swing(brief, SWING);
        int short_ = brief.grantAbility(briefDodge(), 1);
        advance(brief, 0.3f);
        brief.tryActivateAbility(short_);
        assertTrue(helper, "set up: waiting", brief.hasBufferedStart());
        advance(brief, 0.4f);
        assertTrue(helper, "⭐ its 0.2 s ran out", !brief.hasBufferedStart());
        advance(brief, 0.5f);
        assertTrue(
                helper,
                "and it never came out",
                brief.activation(short_) == null || !brief.activation(short_).isActive());
        assertTrue(helper, "the attack ran on", second.isActive());
        helper.succeed();
    }

    /**
     * ⭐ <b>A play blending out at its end, its run still the one animating, still says who may cut it, until it is
     * over</b>: a swing committed to its end refuses the waiting dodge while it blends out as all through it, and the dodge
     * comes out once the play is over. The run keeps the body through the blend here by playing the montage itself, as Play
     * Montage And Wait's Allow Interrupt After Blend Out keeps it — the queen's parry, committed to the end of its swing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlayBlendingOutAtItsEndStillSaysWhoMayCutIt(GameTestHelper helper) {
        AbilitySystemComponent system = bare(new AbilitySystemComponent());
        AbilityActivation attack = swing(system, FIRM);
        int dodge =
                system.grantAbility(ability("patient_dodge", "estest.mw.dodge", List.of("estest.mw.attack"), 3f), 1);
        assertTrue(
                helper, "pressed in the swing: waits", !system.tryActivateAbility(dodge) && system.hasBufferedStart());
        advance(system, 0.85f);
        MontageInstance play = attack.currentMontagePlay();
        assertTrue(
                helper,
                "set up: the swing blending out at its end",
                play != null && play.isStopped() && !play.isInterrupted());
        assertTrue(helper, "⭐ still waiting as it blends out", system.hasBufferedStart() && attack.isActive());
        advance(system, 0.3f);
        assertTrue(
                helper,
                "⭐ the play over: the dodge came out",
                system.activation(dodge) != null && system.activation(dodge).isActive());
        helper.succeed();
    }

    /**
     * ⭐ <b>What waits for a window is not tried while another run is starting</b> — its own first steps included. A
     * parry cuts the attack a move waits behind; between that and the parry's own play, the parry taking its place in the
     * queue changes a tag, and a press tried then found nothing playing, started, and cut the half-started parry. Tried
     * once the parry is playing, it waits for the parry.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPressWaitingForAWindowIsNotTriedWhileAnotherRunStarts(GameTestHelper helper) {
        AbilitySystemComponent system = bare(new AbilitySystemComponent());
        swing(system, PARRIED);
        int move = system.grantAbility(
                ability("waiting_move", "estest.mw.move", List.of("estest.mw.attack", "estest.mw.parry"), 3f), 1);
        int parry = system.grantAbility(
                GameplayAbilities.define(
                        "estest:mw_parry",
                        new AbilitySettings(
                                GameplayTagContainer.ofNames(List.of("estest.mw.parry")),
                                null,
                                null,
                                GameplayTagContainer.ofNames(List.of("estest.mw.attack")),
                                null,
                                "",
                                "",
                                null,
                                null),
                        () -> run -> {
                            // its place in the queue, then its play — what a parry's graph does
                            run.system().addLooseTag(GameplayTag.of("estest.mw.parry_waiting"));
                            run.system().playMontage(run, FIRM, 1f, "", 0f);
                        }),
                1);
        advance(system, 0.3f);
        assertTrue(
                helper,
                "the move pressed in the blow waits",
                !system.tryActivateAbility(move) && system.hasBufferedStart());
        assertTrue(helper, "the parry cuts the attack", system.tryActivateAbility(parry));
        assertTrue(
                helper,
                "⭐ and is not cut by the waiting move as it starts",
                system.activation(parry) != null && system.activation(parry).isActive());
        advance(system, 0.1f);
        assertTrue(
                helper,
                "⭐ the move waits for the parry's swing",
                system.hasBufferedStart()
                        && system.activation(parry).isActive()
                        && (system.activation(move) == null
                                || !system.activation(move).isActive()));
        helper.succeed();
    }

    /** The player's client, its predicted swing 0.3 s into the blow — and what it has told the server since. */
    private record ClientSwing(AbilityCopies.Telling client, AbilityActivation attack, int dodge, int asked) {

        /** The key of the last request it sent — to start one, or to wait for a window. */
        int lastSent() {
            for (int i = client.told.size() - 1; i >= 0; i--) {
                String said = client.told.get(i);
                if (said.startsWith("try ") || said.startsWith("wait ")) {
                    return Integer.parseInt(said.substring(said.indexOf(' ') + 1));
                }
            }
            return -1;
        }

        /** How many requests it sent since the swing. */
        long requests() {
            return client.told.stream()
                    .skip(asked)
                    .filter(said -> said.startsWith("try ") || said.startsWith("wait "))
                    .count();
        }

        AbilityActivation dodged() {
            return client.activation(dodge);
        }
    }

    private static ClientSwing clientInTheBlow(AbilityDef dodge) {
        AbilitySystemComponent server = bare(new AbilitySystemComponent());
        int attackHandle = server.grantAbility(attack(), 1);
        int dodgeHandle = server.grantAbility(dodge, 1);
        AbilityCopies.Telling client = bare(new AbilityCopies.Telling());
        AbilityCopies.tell(server, client);
        if (!client.tryActivateAbility(attackHandle)) {
            throw new IllegalStateException("the attack did not start: " + client.whyNotActivate(attackHandle));
        }
        AbilityActivation attack = client.activation(attackHandle);
        client.playMontage(attack, SWING, 1f, "", 0f);
        advance(client, 0.3f);
        return new ClientSwing(client, attack, dodgeHandle, client.told.size());
    }

    /**
     * ⭐⭐ <b>On the player's own client</b>: the press waits there, and its request goes to the server at once, under a
     * key of its own — the server holds it too. The tick the recovery opens on the client's play, it comes out predicted
     * under that key, and is not asked for again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitingPressOnThePlayersClientIsSentAtOnceAndPredictedWhenItsWindowOpens(
            GameTestHelper helper) {
        ClientSwing swing = clientInTheBlow(waitingDodge());
        AbilityCopies.Telling client = swing.client();
        assertTrue(helper, "pressed in the blow: not now", !client.tryActivateAbility(swing.dodge()));
        assertTrue(helper, "⭐ waiting on the client", client.hasBufferedStart());
        int sent = swing.lastSent();
        assertTrue(
                helper,
                "⭐ and the server told at once that it waits, under a key of its own — " + client.told,
                swing.requests() == 1 && sent > 0 && client.told.contains("wait " + sent));

        advance(client, 0.85f);
        AbilityActivation dodged = swing.dodged();
        assertTrue(helper, "⭐ the recovery opened here: it came out", dodged != null && dodged.isActive());
        assertEq(
                helper,
                "⭐ predicted under the key it was sent with",
                sent,
                dodged.activationKey().current());
        assertTrue(helper, "⭐ and not asked for again — " + client.told, swing.requests() == 1);
        assertTrue(
                helper,
                "and it cut the attack short, telling the server so — " + client.told,
                !swing.attack().isActive()
                        && client.told.contains(
                                "cancel " + swing.attack().activationKey().current()));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The client follows the server's word on a press it sent as it waited</b>: let in there first (its
     * allowance), it starts here at once, in the blow, under the key it was sent with — even when its own time here had
     * run out; refused there, it waits here no longer. Given up here, the server holding it is told.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theClientFollowsTheServersWordOnAPressItSent(GameTestHelper helper) {
        ClientSwing led = clientInTheBlow(waitingDodge());
        led.client().tryActivateAbility(led.dodge());
        int key = led.lastSent();
        led.client().clientActivateAbilitySucceed(led.dodge(), new PredictionKey(key, 0, false), null);
        AbilityActivation followed = led.dodged();
        assertTrue(
                helper,
                "⭐ let in there: it starts here at once, in the blow, under its key",
                followed != null
                        && followed.isActive()
                        && followed.activationKey().current() == key);
        assertTrue(helper, "and is confirmed", followed.mode() == AbilityActivation.ActivationMode.CONFIRMED);
        assertTrue(
                helper,
                "nothing waits, nothing asked again — " + led.client().told,
                !led.client().hasBufferedStart() && led.requests() == 1);
        assertTrue(helper, "and the attack is cut", !led.attack().isActive());

        ClientSwing refused = clientInTheBlow(waitingDodge());
        refused.client().tryActivateAbility(refused.dodge());
        refused.client().clientActivateAbilityFailed(refused.dodge(), refused.lastSent());
        assertTrue(
                helper,
                "⭐ refused there: it waits here no longer",
                !refused.client().hasBufferedStart());
        advance(refused.client(), 0.85f);
        assertTrue(
                helper,
                "and never comes out",
                refused.dodged() == null || !refused.dodged().isActive());
        assertTrue(helper, "the attack ran on", refused.attack().isActive());

        ClientSwing late = clientInTheBlow(briefDodge());
        late.client().tryActivateAbility(late.dodge());
        int lateKey = late.lastSent();
        advance(late.client(), 0.3f);
        assertTrue(helper, "set up: its 0.2 s ran out here", !late.client().hasBufferedStart());
        late.client().clientActivateAbilitySucceed(late.dodge(), new PredictionKey(lateKey, 0, false), null);
        assertTrue(
                helper,
                "⭐ let in there all the same: it follows",
                late.dodged() != null
                        && late.dodged().isActive()
                        && late.dodged().activationKey().current() == lateKey);

        ClientSwing dropped = clientInTheBlow(waitingDodge());
        dropped.client().tryActivateAbility(dropped.dodge());
        int droppedKey = dropped.lastSent();
        dropped.client().clearBufferedStart();
        assertTrue(
                helper,
                "⭐ given up here: the server holding it is told to let it go — " + dropped.client().told,
                dropped.client().told.contains("cancel " + droppedKey));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The server holds a client's press that waits</b>: told the client waits on it, it counts no lead — a press
     * 0.15 s short of the window is not let in early, as the client did not let it in either — and holds it, neither
     * answered nor acknowledged. It starts the tick the server's own recovery opens, as the client's did on its play,
     * under the client's key, answered and acknowledged then. One whose time runs out first is refused then; one its
     * client lets go, at once. One the client started already counts its lead, and starts at once.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServerHoldsAClientsWaitingPressUntilItsPlayLetsItIn(GameTestHelper helper) {
        AbilityCopies.Answering server = bare(new AbilityCopies.Answering());
        AbilityActivation attack = clientsSwingOn(server, 31);
        int dodge = server.grantAbility(waitingDodge(), 1);
        advance(server, 0.5f);
        server.serverWaitToActivateAbility(dodge, new PredictionKey(32, 0, false), null);
        assertTrue(
                helper,
                "⭐ half a second short: held, not answered — " + server.told,
                server.hasBufferedStart() && !server.told.contains("failed 32") && !server.told.contains("succeed 32"));
        assertTrue(helper, "⭐ nor acknowledged", !server.isAcknowledged(32));
        advance(server, 0.35f);
        assertTrue(
                helper,
                "⭐ 0.15 s short: still held — no lead counted for one the client waits on — " + server.told,
                server.hasBufferedStart() && !server.told.contains("succeed 32"));
        advance(server, 0.2f);
        AbilityActivation run = server.activation(dodge);
        assertTrue(
                helper,
                "⭐ the recovery opened here: started under the client's key — " + server.told,
                run != null
                        && run.isActive()
                        && run.activationKey().current() == 32
                        && server.told.contains("succeed 32"));
        assertTrue(helper, "and acknowledged", server.isAcknowledged(32));
        assertTrue(helper, "it cut the attack short", !attack.isActive());

        AbilityCopies.Answering started = bare(new AbilityCopies.Answering());
        clientsSwingOn(started, 36);
        int startedDodge = started.grantAbility(waitingDodge(), 1);
        advance(started, 0.85f);
        started.serverTryActivateAbility(startedDodge, true, new PredictionKey(37, 0, false), null);
        assertTrue(
                helper,
                "⭐ one the client started, 0.15 s short: its lead counted, started at once — " + started.told,
                started.told.contains("succeed 37") && !started.hasBufferedStart());

        AbilityCopies.Answering beyond = bare(new AbilityCopies.Answering());
        clientsSwingOn(beyond, 38);
        int beyondDodge = beyond.grantAbility(waitingDodge(), 1);
        advance(beyond, 0.5f);
        beyond.serverTryActivateAbility(beyondDodge, true, new PredictionKey(39, 0, false), null);
        assertTrue(
                helper,
                "⭐ one the client started half a second short, beyond its lead: refused as Unreal's, not held "
                        + "— the client runs it already — " + beyond.told,
                beyond.told.contains("failed 39") && !beyond.hasBufferedStart() && beyond.isAcknowledged(39));

        AbilityCopies.Answering brief = bare(new AbilityCopies.Answering());
        AbilityActivation briefAttack = clientsSwingOn(brief, 41);
        int briefDodge = brief.grantAbility(briefDodge(), 1);
        advance(brief, 0.3f);
        brief.serverWaitToActivateAbility(briefDodge, new PredictionKey(42, 0, false), null);
        assertTrue(helper, "set up: held", brief.hasBufferedStart());
        advance(brief, 0.35f);
        assertTrue(
                helper,
                "⭐ its 0.2 s ran out: refused then, and acknowledged — " + brief.told,
                !brief.hasBufferedStart() && brief.told.contains("failed 42") && brief.isAcknowledged(42));
        advance(brief, 0.5f);
        assertTrue(
                helper,
                "and it never started",
                brief.activation(briefDodge) == null
                        || !brief.activation(briefDodge).isActive());
        assertTrue(helper, "the attack ran on", briefAttack.isActive());

        AbilityCopies.Answering letGo = bare(new AbilityCopies.Answering());
        clientsSwingOn(letGo, 51);
        int letGoDodge = letGo.grantAbility(waitingDodge(), 1);
        advance(letGo, 0.3f);
        letGo.serverWaitToActivateAbility(letGoDodge, new PredictionKey(52, 0, false), null);
        letGo.serverCancelAbility(letGoDodge, new PredictionKey(52, 0, false));
        assertTrue(
                helper,
                "⭐ let go by its client: answered and acknowledged at once — " + letGo.told,
                !letGo.hasBufferedStart() && letGo.told.contains("failed 52") && letGo.isAcknowledged(52));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A held request waits for nothing else, and nothing else waits for it</b>: what the client asks meanwhile is
     * answered as it comes, as Unreal's server answers every request — a buff, which cancels nothing, starts at once — and
     * a newer request that waits too is held beside the first, not in place of it (the client says which presses it gave
     * up on). As the window opens both start, in the order asked.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHeldRequestWaitsForNothingElseAndNothingWaitsForIt(GameTestHelper helper) {
        AbilityCopies.Answering server = bare(new AbilityCopies.Answering());
        clientsSwingOn(server, 71);
        int dodge = server.grantAbility(waitingDodge(), 1);
        int buff = server.grantAbility(buff(), 1);
        int leap = server.grantAbility(waitingLeap(), 1);
        List<Integer> began = new java.util.ArrayList<>();
        server.onAbilityActivated(run -> began.add(run.spec().handle()));
        advance(server, 0.5f);
        server.serverWaitToActivateAbility(dodge, new PredictionKey(72, 0, false), null);
        server.serverTryActivateAbility(buff, true, new PredictionKey(73, 0, false), null);
        assertTrue(
                helper,
                "⭐ the buff asked meanwhile starts at once — " + server.told,
                server.told.contains("succeed 73") && began.equals(List.of(buff)));
        server.serverWaitToActivateAbility(leap, new PredictionKey(74, 0, false), null);
        assertTrue(
                helper,
                "⭐ a second press that waits is held beside the first, which is not pushed out — " + server.told,
                !server.told.contains("failed 72") && !server.told.contains("failed 74"));
        advance(server, 0.55f);
        assertTrue(
                helper,
                "⭐ the recovery opened: the dodge, then the leap — " + began + " " + server.told,
                began.equals(List.of(buff, dodge, leap))
                        && server.told.contains("succeed 72")
                        && server.told.contains("succeed 74"));
        assertTrue(helper, "nothing held now", !server.hasBufferedStart());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A client heard acting under a held request has started it</b> — its play let it in a little before the
     * server's — so the server starts it too, before reading what it heard: here the end of the client's run, which then
     * ends the server's. Without that the end would find nothing, and its window would acknowledge the key early.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aClientHeardActingUnderAHeldRequestHasStartedIt(GameTestHelper helper) {
        AbilityCopies.Answering server = bare(new AbilityCopies.Answering());
        AbilityActivation attack = clientsSwingOn(server, 81);
        int dodge = server.grantAbility(waitingDodge(), 1);
        List<Integer> began = new java.util.ArrayList<>();
        server.onAbilityActivated(run -> began.add(run.spec().handle()));
        advance(server, 0.8f);
        server.serverWaitToActivateAbility(dodge, new PredictionKey(82, 0, false), null);
        assertTrue(helper, "set up: held", server.hasBufferedStart() && !server.isAcknowledged(82));
        PredictionKey key = new PredictionKey(82, 0, false);
        server.serverEndAbility(dodge, key, key);
        assertTrue(
                helper,
                "⭐ started on hearing the client's end, before the window here — " + server.told,
                began.equals(List.of(dodge)) && server.told.contains("succeed 82") && !server.hasBufferedStart());
        assertTrue(helper, "⭐ cutting the attack, as the client's did", !attack.isActive());
        assertTrue(helper, "and acknowledged once answered", server.isAcknowledged(82));
        helper.succeed();
    }

    // ---- both sides, joined ----

    /** An attack whose own body plays the swing — on whichever side starts it. */
    private static AbilityDef playingAttack() {
        return GameplayAbilities.define(
                "estest:mw_playing_attack",
                new AbilitySettings(
                        GameplayTagContainer.ofNames(List.of("estest.mw.attack")),
                        null,
                        null,
                        null,
                        null,
                        "",
                        "",
                        null,
                        null),
                () -> run -> run.system().playMontage(run, SWING, 1f, "", 0f));
    }

    /** Something else that waits and cuts an attack — pressed right after the dodge. */
    private static AbilityDef waitingLeap() {
        return ability("waiting_leap", "estest.mw.leap", List.of("estest.mw.attack"), 1f);
    }

    /** A player's client and the server's copy, each in a tree of its own, the wire taking {@code delayTicks}. */
    private static AbilityCopies.Link linked(int delayTicks) {
        AbilityCopies.Link link = new AbilityCopies.Link(delayTicks);
        bare(link.client);
        bare(link.server);
        return link;
    }

    /** Both sides on by {@code seconds}, a tick at a time: what is due arrives, then each plays and updates. */
    private static void advance(AbilityCopies.Link link, float seconds) {
        for (float done = 0f; done < seconds - 1e-4f; done += 0.05f) {
            link.tick();
            montagesOf(link.client).advance(0.05f);
            link.client.updateTick(0.05f);
            montagesOf(link.server).advance(0.05f);
            link.server.updateTick(0.05f);
        }
    }

    private static boolean running(AbilitySystemComponent system, int handle) {
        AbilityActivation run = system.activation(handle);
        return run != null && run.isActive();
    }

    /**
     * ⭐⭐⭐ <b>Both sides, joined by a wire with a delay</b>: the player presses the dodge in the blow; the client waits
     * and tells the server at once, the server holds it — and each starts it as its own play reaches the recovery, the
     * server's behind, under one key. Nobody is refused, and the attack is cut on both.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void bothSidesStartAWaitingPressAtTheirOwnRecovery(GameTestHelper helper) {
        AbilityCopies.Link link = linked(3);
        int attack = link.server.grantAbility(playingAttack(), 1);
        int dodge = link.server.grantAbility(waitingDodge(), 1);
        AbilityCopies.tell(link.server, link.client);
        assertTrue(helper, "set up: the attack starts on the client", link.client.tryActivateAbility(attack));
        advance(link, 0.3f);
        assertTrue(helper, "set up: and on the server", running(link.server, attack));
        assertTrue(
                helper,
                "pressed in the blow: it waits",
                !link.client.tryActivateAbility(dodge) && link.client.hasBufferedStart());
        advance(link, 0.4f);
        assertTrue(
                helper,
                "⭐ held on the server, unanswered — " + link.toClient,
                link.server.hasBufferedStart() && link.toClient.stream().noneMatch(said -> said.startsWith("failed")));
        advance(link, 0.7f);
        AbilityActivation here = link.client.activation(dodge);
        AbilityActivation there = link.server.activation(dodge);
        assertTrue(
                helper,
                "⭐ the dodge runs on both sides",
                here != null && here.isActive() && there != null && there.isActive());
        assertEq(
                helper,
                "⭐ under one key",
                here.activationKey().current(),
                there.activationKey().current());
        assertTrue(helper, "confirmed here", here.mode() == AbilityActivation.ActivationMode.CONFIRMED);
        assertTrue(
                helper,
                "nobody refused — " + link.toClient,
                link.toClient.stream().noneMatch(said -> said.startsWith("failed")));
        assertTrue(helper, "the attack cut on both", !running(link.client, attack) && !running(link.server, attack));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A press right after a waiting one does not push it out on the server</b>: the client's dodge came out as its
     * recovery opened, and the player presses a leap at once — it starts here, the attack already cut. The wire got
     * faster meanwhile, so the server, further behind, still holds the dodge when the leap arrives: the leap is answered
     * as it comes, the dodge stays held until it starts, and both run there. The dodge is not refused (review, doc 57
     * §10.6). ⚠️ Not in the order pressed: the client's cut of the attack arrives first, which lets the leap in there at
     * once, and the dodge starts on the next tick — as Unreal's server answers each request as it comes.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPressRightAfterAWaitingOneDoesNotPushItOutOnTheServer(GameTestHelper helper) {
        AbilityCopies.Link link = linked(4);
        int attack = link.server.grantAbility(playingAttack(), 1);
        int dodge = link.server.grantAbility(waitingDodge(), 1);
        int leap = link.server.grantAbility(waitingLeap(), 1);
        AbilityCopies.tell(link.server, link.client);
        assertTrue(helper, "set up: the attack starts on the client", link.client.tryActivateAbility(attack));
        advance(link, 0.3f);
        assertTrue(helper, "set up: and on the server, behind", running(link.server, attack));
        link.delay(1);
        assertTrue(helper, "pressed in the blow: it waits", !link.client.tryActivateAbility(dodge));
        for (int i = 0; i < 30 && !running(link.client, dodge); i++) {
            advance(link, 0.05f);
        }
        assertTrue(helper, "set up: the dodge came out here", running(link.client, dodge));
        assertTrue(
                helper,
                "set up: the server still holds it",
                link.server.hasBufferedStart() && !running(link.server, dodge));
        List<Integer> began = new java.util.ArrayList<>();
        link.server.onAbilityActivated(run -> began.add(run.spec().handle()));
        int dodgeKey = link.client.activation(dodge).activationKey().current();
        assertTrue(helper, "pressed right after: the leap starts here at once", link.client.tryActivateAbility(leap));
        advance(link, 0.5f);
        assertTrue(helper, "⭐ the dodge was not refused — " + link.toClient, !link.toldClient("failed", dodgeKey));
        assertTrue(
                helper,
                "⭐ both started on the server, once each — " + began,
                began.size() == 2 && began.containsAll(List.of(dodge, leap)));
        assertTrue(helper, "and the dodge still runs here", running(link.client, dodge));
        helper.succeed();
    }

    /** The client's attack, asked of {@code server} under {@code key} and playing the swing there. */
    private static AbilityActivation clientsSwingOn(AbilityCopies.Answering server, int key) {
        int handle = server.grantAbility(attack(), 1);
        server.serverTryActivateAbility(handle, true, new PredictionKey(key, 0, false), null);
        AbilityActivation attack = server.activation(handle);
        if (attack == null || !attack.isActive()) {
            throw new IllegalStateException("the client's attack did not start: " + server.told);
        }
        server.playMontage(attack, SWING, 1f, "", 0f);
        return attack;
    }

    /** A dodge the server runs (Server Initiated), asked for by the player's client — Unreal's way: no prediction. */
    private static AbilityDef serverDodge(float buffer) {
        return GameplayAbilities.define(
                "estest:mw_server_dodge_" + (buffer > 0f ? "waits" : "not"),
                new AbilitySettings(
                                GameplayTagContainer.ofNames(List.of("estest.mw.dodge")),
                                null,
                                null,
                                GameplayTagContainer.ofNames(List.of("estest.mw.attack")),
                                null,
                                "",
                                "",
                                null,
                                null,
                                new com.lowdragmc.entitystudio.core.ability.AbilityNetSettings(
                                        com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy.SERVER_INITIATED,
                                        com.lowdragmc.entitystudio.core.ability.NetSecurityPolicy.CLIENT_OR_SERVER,
                                        true,
                                        false,
                                        false,
                                        com.lowdragmc.entitystudio.core.ability.InstancingPolicy
                                                .INSTANCED_PER_EXECUTION))
                        .withBufferSeconds(buffer),
                () -> run -> {});
    }

    /**
     * ⭐ <b>A press of one the server runs is sent at once, and waits there</b>: Unreal's client asks Can Activate before
     * it sends such a press, and the window says no — so it is sent all the same, with no key, as a press that waits, and
     * nothing waits here. One that does not wait is not sent: refused here, as Unreal's client refuses it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aServerRunPressIsSentAtOnceAndWaitsOnTheServer(GameTestHelper helper) {
        ClientSwing swing = clientInTheBlow(serverDodge(1f));
        AbilityCopies.Telling client = swing.client();
        assertTrue(helper, "pressed in the blow: sent", client.tryActivateAbility(swing.dodge()));
        assertTrue(
                helper,
                "⭐ at once, with no key, as one that waits — the server runs it — " + client.told,
                client.told.size() == swing.asked() + 1
                        && client.told.get(swing.asked()).equals("wait 0"));
        assertTrue(helper, "⭐ and nothing waits here", !client.hasBufferedStart());
        advance(client, 0.85f);
        assertEq(helper, "nor is it sent again as the window opens", swing.asked() + 1, client.told.size());

        ClientSwing plain = clientInTheBlow(serverDodge(0f));
        assertTrue(
                helper,
                "⭐ one that does not wait: refused here, nothing sent — " + plain.client().told,
                !plain.client().tryActivateAbility(plain.dodge()) && plain.requests() == 0);
        helper.succeed();
    }

    /**
     * ⭐ <b>The server holds a client's press of one it runs that waits</b> — it comes with no key — and starts it as its
     * own play lets it in; one the client asked to start (not waiting) has the allowance of its lead.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServerHoldsAClientsPressOfOneItRunsOrGivesItTheAllowance(GameTestHelper helper) {
        AbilityCopies.Answering server = bare(new AbilityCopies.Answering());
        AbilityActivation attack = clientsSwingOn(server, 21);
        int dodge = server.grantAbility(serverDodge(1f), 1);
        advance(server, 0.5f);
        server.serverWaitToActivateAbility(dodge, new PredictionKey(0, 0, false), null);
        assertTrue(
                helper,
                "⭐ half a second short: held, not refused — " + server.told,
                server.hasBufferedStart() && !server.told.contains("failed 0"));
        server.serverWaitToActivateAbility(dodge, new PredictionKey(0, 0, false), null);
        assertTrue(
                helper,
                "⭐ pressed again: the newest replaces it — no key lets the client take one back — " + server.told,
                server.told.stream().filter("failed 0"::equals).count() == 1 && server.hasBufferedStart());
        advance(server, 0.55f);
        AbilityActivation run = server.activation(dodge);
        assertTrue(
                helper,
                "⭐ the recovery opened here: it runs, once — " + server.told,
                run != null
                        && run.isActive()
                        && server.told.stream().filter("failed 0"::equals).count() == 1
                        && server.activations(dodge).size() == 1);
        assertTrue(helper, "and cut the attack short", !attack.isActive());

        AbilityCopies.Answering early = bare(new AbilityCopies.Answering());
        clientsSwingOn(early, 22);
        int earlyDodge = early.grantAbility(serverDodge(0f), 1);
        advance(early, 0.85f);
        early.serverTryActivateAbility(earlyDodge, true, new PredictionKey(0, 0, false), null);
        AbilityActivation now = early.activation(earlyDodge);
        assertTrue(
                helper,
                "⭐ asked to start, 0.15 s short, within the allowance: it runs at once — " + early.told,
                now != null && now.isActive());
        helper.succeed();
    }

    /**
     * ⭐ <b>A press waiting for the recovery goes before what waits on the swing's committed part</b>: the recovery opens
     * where the committed part ends, which is also when a move queued behind the swing is let go — and the dodge made to
     * take that move back has to be running by then, as it was before it had to wait. Tried again as the tags change,
     * before anyone hears them.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitingPressGoesBeforeWhatWaitsOnTheCommittedPart(GameTestHelper helper) {
        waitingPressGoesFirst(helper, false);
    }

    /** ⭐ The same of a client's request the server holds: what runs it on the server goes first there too. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHeldRequestGoesBeforeWhatWaitsOnTheCommittedPart(GameTestHelper helper) {
        waitingPressGoesFirst(helper, true);
    }

    private static void waitingPressGoesFirst(GameTestHelper helper, boolean asAClientsRequest) {
        Body body = body(helper);
        AbilitySystemComponent system = body.system();
        int attackHandle = system.grantAbility(attack(), 1);
        int dodge = system.grantAbility(waitingDodge(), 1);
        assertTrue(helper, "set up: the swing starts", system.tryActivateAbility(attackHandle));
        AbilityActivation attack = system.activation(attackHandle);
        system.playMontage(attack, COMMITTED_SWING, 1f, "", 0f);
        MontageInstance play = body.montages().activeInstance(COMMITTED_SWING_MONTAGE);
        boolean[] heard = new boolean[2]; // heard the committed part end; the dodge was running when it did
        system.addTagListener(
                SWING_COMMITTED,
                com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, now, was) -> {
                    if (now == 0) {
                        heard[0] = true;
                        AbilityActivation dodging = system.activation(dodge);
                        heard[1] = dodging != null && dodging.isActive();
                    }
                });
        until(helper, body, "near the end of the committed part", () -> play.position() > 0.85f, 30);
        if (asAClientsRequest) {
            system.serverWaitToActivateAbility(dodge, new PredictionKey(61, 0, false), null);
            assertTrue(
                    helper,
                    "asked now: it is held",
                    system.hasBufferedStart()
                            && (system.activation(dodge) == null
                                    || !system.activation(dodge).isActive()));
        } else {
            assertTrue(helper, "pressed now: it waits", !system.tryActivateAbility(dodge) && system.hasBufferedStart());
        }
        until(helper, body, "the committed part ended", () -> heard[0], 20);
        assertTrue(helper, "⭐ and the dodge was running before anyone heard it end", heard[1]);
        assertTrue(helper, "having cut the swing", !attack.isActive());
        helper.succeed();
    }

    /** A press that does not buffer is refused and forgotten — nothing waits. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPressThatDoesNotBufferIsForgotten(GameTestHelper helper) {
        AbilitySystemComponent system = bare(new AbilitySystemComponent());
        AbilityActivation attack = swing(system, SWING);
        int dodge = system.grantAbility(dodge(), 1);
        system.tryActivateAbility(dodge);
        assertTrue(helper, "nothing waits", !system.hasBufferedStart());
        advance(system, 1.1f);
        assertTrue(helper, "and nothing came out on its own", attack.isActive());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The server gives a client's press the slack of its lead</b>: the client started the swing first, so a dodge
     * it pressed as the recovery opened finds the server's playhead a little short of it — accepted within
     * {@link AbilitySystemSettings#interruptWindowSlackSeconds}, refused beyond.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServerAllowsAClientsLeadButNoMore(GameTestHelper helper) {
        AbilityCopies.Answering server = bare(new AbilityCopies.Answering());
        int attackHandle = server.grantAbility(attack(), 1);
        server.serverTryActivateAbility(attackHandle, true, new PredictionKey(11, 0, false), null);
        AbilityActivation attack = server.activation(attackHandle);
        assertTrue(helper, "set up: the client's attack runs here", attack != null && attack.isActive());
        server.playMontage(attack, SWING, 1f, "", 0f);
        int dodge = server.grantAbility(dodge(), 1);

        montagesOf(server).advance(0.5f);
        server.serverTryActivateAbility(dodge, true, new PredictionKey(12, 0, false), null);
        assertTrue(
                helper,
                "⭐ half a second short of the window: refused — " + server.told,
                server.told.contains("failed 12"));

        montagesOf(server).advance(0.35f);
        server.serverTryActivateAbility(dodge, true, new PredictionKey(13, 0, false), null);
        assertTrue(
                helper,
                "⭐ 0.15 s short, within the slack: started — " + server.told,
                server.told.contains("succeed 13"));
        helper.succeed();
    }

    // ---- where they are offered ----

    /**
     * ⭐ The editor's Add Notify offers all four on a montage, and on a clip all but the interruptible window — which is
     * read off a montage's own track only (a clip is played by several moves).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theWindowsAreOfferedWhereTheyWork(GameTestHelper helper) {
        var onMontage = com.lowdragmc.entitystudio.core.notify.NotifyTypes.placeable(
                com.lowdragmc.entitystudio.core.notify.NotifySource.MONTAGE,
                com.lowdragmc.entitystudio.core.notify.NotifyKind.STATE);
        var onClip = com.lowdragmc.entitystudio.core.notify.NotifyTypes.placeable(
                com.lowdragmc.entitystudio.core.notify.NotifySource.CLIP,
                com.lowdragmc.entitystudio.core.notify.NotifyKind.STATE);
        var contextWindow = com.lowdragmc.entitystudio.runtime.notify.InputContextWindowNotify.TYPE;
        assertTrue(
                helper,
                "a montage offers all five",
                onMontage.containsAll(List.of(
                        InputLockWindowNotify.TYPE,
                        TurnWindowNotify.TYPE,
                        InterruptWindowNotify.TYPE,
                        ComboWindowNotify.TYPE,
                        contextWindow)));
        assertTrue(
                helper,
                "a clip the lock, the turn, the combo and the input context",
                onClip.containsAll(List.of(
                        InputLockWindowNotify.TYPE, TurnWindowNotify.TYPE, ComboWindowNotify.TYPE, contextWindow)));
        assertTrue(helper, "⭐ but not the interruptible window", !onClip.contains(InterruptWindowNotify.TYPE));
        var cancelPoint = com.lowdragmc.entitystudio.runtime.notify.ComboCancelPointNotify.TYPE;
        assertTrue(
                helper,
                "⭐ a combo move's cancel point: a marker on a montage, and on no clip",
                com.lowdragmc.entitystudio.core.notify.NotifyTypes.placeable(
                                        com.lowdragmc.entitystudio.core.notify.NotifySource.MONTAGE,
                                        com.lowdragmc.entitystudio.core.notify.NotifyKind.INSTANT)
                                .contains(cancelPoint)
                        && !com.lowdragmc.entitystudio.core.notify.NotifyTypes.placeable(
                                        com.lowdragmc.entitystudio.core.notify.NotifySource.CLIP,
                                        com.lowdragmc.entitystudio.core.notify.NotifyKind.INSTANT)
                                .contains(cancelPoint));
        helper.succeed();
    }

    // ---- what is saved ----

    /** ⭐ The buffer is saved with the ability, and nothing is written for none. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theBufferIsSaved(GameTestHelper helper) {
        AbilitySettings settings = AbilitySettings.NONE.withBufferSeconds(0.35f);
        AbilitySettings back = AbilityCodec.readSettings(AbilityCodec.writeSettings(settings));
        assertEq(helper, "it came back", 0.35f, back.bufferSeconds(), 1e-6f);
        assertTrue(
                helper,
                "and survives the other withers",
                back.withNet(back.net()).buffers()
                        && back.withTriggers(List.of()).bufferSeconds() == 0.35f);
        assertTrue(
                helper,
                "none writes nothing",
                !AbilityCodec.writeSettings(AbilitySettings.NONE).contains("bufferSeconds"));
        assertEq(
                helper,
                "a negative waits for nothing",
                0f,
                AbilitySettings.NONE.withBufferSeconds(-1f).bufferSeconds(),
                0f);
        assertEq(
                helper,
                "and a long one is clamped",
                AbilitySettings.MAX_BUFFER_SECONDS,
                AbilitySettings.NONE.withBufferSeconds(100f).bufferSeconds(),
                0f);
        helper.succeed();
    }

    /**
     * ⭐ Every new window keeps what it was set to across a save — and the tag window, whose fields moved into the base it
     * now shares with the combo window, still does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theWindowsKeepTheirSettingsAcrossASave(GameTestHelper helper) {
        InputLockWindowNotify lock =
                new InputLockWindowNotify(List.of(CharacterIntentBlock.JUMP, CharacterIntentBlock.CROUCH), true);
        InputLockWindowNotify lockBack = new InputLockWindowNotify();
        lockBack.load(lock.save());
        assertEq(
                helper,
                "the lock's fields",
                List.of(CharacterIntentBlock.JUMP, CharacterIntentBlock.CROUCH),
                lockBack.fields());
        assertTrue(helper, "and its walk-out", lockBack.endsOnMove());
        InputLockWindowNotify players =
                new InputLockWindowNotify().setSteeredBy(com.lowdragmc.entitystudio.runtime.notify.SteeredBy.PLAYER);
        InputLockWindowNotify playersBack = new InputLockWindowNotify();
        playersBack.load(players.save());
        assertTrue(
                helper,
                "⭐ and whom it holds — the queen's are a player's only, and the boss must not get them",
                playersBack.steeredBy() == com.lowdragmc.entitystudio.runtime.notify.SteeredBy.PLAYER);
        assertEq(
                helper,
                "a fresh one locks the walk, the jump and the crouch",
                List.of(
                        CharacterIntentBlock.MOVE,
                        CharacterIntentBlock.VELOCITY,
                        CharacterIntentBlock.JUMP,
                        CharacterIntentBlock.CROUCH),
                new InputLockWindowNotify().fields());

        TurnWindowNotify turn = new TurnWindowNotify(TurnMode.WARP_TARGET, 45f)
                .setWarpTarget("Track")
                .setSteeredBy(com.lowdragmc.entitystudio.runtime.notify.SteeredBy.PLAYER);
        TurnWindowNotify turnBack = new TurnWindowNotify();
        turnBack.load(turn.save());
        assertTrue(
                helper,
                "the turn's mode, rate, target and bodies",
                turnBack.mode() == TurnMode.WARP_TARGET
                        && turnBack.rate() == 45f
                        && "Track".equals(turnBack.warpTarget())
                        && turnBack.steeredBy() == com.lowdragmc.entitystudio.runtime.notify.SteeredBy.PLAYER);

        InterruptWindowNotify window = new InterruptWindowNotify(List.of("estest.mw.dodge", "estest.mw.skill"));
        InterruptWindowNotify windowBack = new InterruptWindowNotify();
        windowBack.load(window.save());
        assertTrue(helper, "who may interrupt", windowBack.interruptibleBy().equals(window.interruptibleBy()));

        ComboWindowNotify combo = new ComboWindowNotify(GameplayTag.of("estest.mw.next"));
        combo.setCount(2);
        ComboWindowNotify comboBack = new ComboWindowNotify();
        comboBack.load(combo.save());
        assertTrue(helper, "the combo's tag and count", comboBack.tag() == combo.tag() && comboBack.count() == 2);

        var context = new com.lowdragmc.entitystudio.runtime.notify.InputContextWindowNotify(INPUT_CONTEXT)
                .setIgnoreHeldKeys(false);
        var contextBack = new com.lowdragmc.entitystudio.runtime.notify.InputContextWindowNotify();
        contextBack.load(context.save());
        assertTrue(
                helper,
                "the input context and whether held keys wait",
                contextBack.contextRef().equals(INPUT_CONTEXT) && !contextBack.ignoreHeldKeys());

        TagWindowNotify tag = new TagWindowNotify(GameplayTag.of("estest.mw.held"));
        CompoundTag saved = tag.save();
        TagWindowNotify tagBack = new TagWindowNotify();
        tagBack.load(saved);
        assertTrue(helper, "⭐ the tag window's tag, from the base", tagBack.tag() == tag.tag());
        helper.succeed();
    }
}
