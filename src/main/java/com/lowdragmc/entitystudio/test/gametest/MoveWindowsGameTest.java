package com.lowdragmc.entitystudio.test.gametest;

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
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.function.BooleanSupplier;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;

/**
 * <b>Move windows, end to end</b> (doc 57): the spans of a move's montage that say what the body may do — walk, jump,
 * turn, be cut short — each crossed by a real play on a real body, or asked of a real ability system, with nothing
 * fired by hand.
 */
@GameTestHolder(EntityStudio.MODID)
public final class MoveWindowsGameTest {

    private static final float EPS = 1e-3f;

    private MoveWindowsGameTest() {
    }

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
        return ESGameTestHelpers.montageOf(name, "swing", length, Montage.defaultSections(),
                ESGameTestHelpers.noBlend(), true, windows);
    }

    private static final Montage LOCK_MONTAGE = montage("lock", 2f, NotifyEvent.state(1, 0.2f, 0.5f, 0,
            new InputLockWindowNotify(List.of(CharacterIntentBlock.MOVE, CharacterIntentBlock.VELOCITY,
                    CharacterIntentBlock.JUMP), false)));
    private static final Montage WALK_OUT_MONTAGE = montage("walk_out", 3f, NotifyEvent.state(1, 0.1f, 0.3f, 0,
            new InputLockWindowNotify(List.of(CharacterIntentBlock.MOVE), true)));
    private static final Montage TURN_MONTAGE = montage("turn", 3f, NotifyEvent.state(1, 0.2f, 0.6f, 0,
            new TurnWindowNotify(TurnMode.CONTROL_ROTATION, 60f)));

    private static final String PLAYERS_ONLY = "estest:mw_players_only";
    /** Both windows, for a player's body only — and the body here is nobody's. */
    private static final Montage PLAYERS_ONLY_MONTAGE = montage("players_only", 2f,
            NotifyEvent.state(1, 0.1f, 0.8f, 0, new TurnWindowNotify(TurnMode.CONTROL_ROTATION, 60f)
                    .setSteeredBy(com.lowdragmc.entitystudio.runtime.notify.SteeredBy.PLAYER)),
            NotifyEvent.state(2, 0.1f, 0.8f, 1, new InputLockWindowNotify(List.of(CharacterIntentBlock.MOVE), false)
                    .setSteeredBy(com.lowdragmc.entitystudio.runtime.notify.SteeredBy.PLAYER)),
            NotifyEvent.state(3, 0.1f, 0.8f, 2, new InputLockWindowNotify(List.of(CharacterIntentBlock.JUMP), false)
                    .setSteeredBy(com.lowdragmc.entitystudio.runtime.notify.SteeredBy.NOT_PLAYER)));

    private static ESAssets library() {
        return ESGameTestHelpers.clipLibrary(ref -> "swing".equals(ref) ? constX("swing", "spine", 1f, 3f, false)
                        : constX("idle", "spine", 0f, 1f, true), ref -> null,
                ref -> switch (ref) {
                    case LOCK -> LOCK_MONTAGE;
                    case WALK_OUT -> WALK_OUT_MONTAGE;
                    case TURN -> TURN_MONTAGE;
                    case PLAYERS_ONLY -> PLAYERS_ONLY_MONTAGE;
                    default -> null;
                });
    }

    private record Body(StudioEntity entity, AnimationBlueprintComponent blueprint, MovementComponent mover,
                        Steer steer, AbilitySystemComponent system) {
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
        AnimationBlueprintComponent blueprint = ESGameTestHelpers.giveBlueprint(entity,
                ESGameTestHelpers.montageSlotBlueprint("idle"), library(), root -> {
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
        until(helper, body, "the window opened", () -> body.mover().inputLocks().isLocked(CharacterIntentBlock.MOVE),
                10);
        ticks(body, 2);   // the push it had already built goes
        body.steer().jump = true;
        Vec3 held = body.entity().position();
        ticks(body, 4);
        Vec3 after = body.entity().position();
        assertEq(helper, "⭐ it does not walk inside the window", 0.0,
                Math.hypot(after.x - held.x, after.z - held.z), 0.02);
        assertEq(helper, "⭐ nor jump", held.y, after.y, 0.01);

        until(helper, body, "the window closed", () -> !body.mover().inputLocks().isLocked(CharacterIntentBlock.MOVE),
                12);
        double floor = body.entity().getY();
        Vec3 freed = body.entity().position();
        ticks(body, 3);
        assertTrue(helper, "⭐ the walk comes back the tick it closes",
                Math.hypot(body.x() - freed.x, body.z() - freed.z) > 0.1);
        assertEq(helper, "⭐ but the jump held through it does not fire", floor, body.entity().getY(), 0.01);
        assertTrue(helper, "it waits to be let go of",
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
        int handle = body.system().grantAbility(GameplayAbilities.define("estest:mw_swing", AbilitySettings.NONE,
                () -> run -> {
                }), 1);
        assertTrue(helper, "set up: it starts", body.system().tryActivateAbility(handle));
        AbilityActivation run = body.system().activation(handle);
        body.system().playMontage(run, WALK_OUT, 1f, "", 0f);
        MontageInstance play = body.montages().activeInstance(WALK_OUT_MONTAGE);
        assertTrue(helper, "set up: its montage plays", play != null && body.system().isAnimatingAbility(run));

        until(helper, body, "the window opened", () -> body.mover().inputLocks().isLocked(CharacterIntentBlock.MOVE),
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
        assertEq(helper, "set up: looking away, it does not turn", 0f, body.mover().yaw(), EPS);

        body.montages().play(TURN_MONTAGE, TURN, 1f, 0f, true);
        until(helper, body, "the window turned it", () -> Math.abs(body.mover().yaw()) > 1f, 10);
        float from = body.mover().yaw();
        ticks(body, 4);
        assertEq(helper, "⭐ toward the look, at the window's 60°/s — 3° a tick", from + 12f, body.mover().yaw(), 0.5f);
        assertTrue(helper, "and the producer heard its facing was overruled", body.steer().overridden > 0);

        until(helper, body, "the window closed", () -> body.mover().turnOverride() == null, 14);
        ticks(body, 1);
        float closed = body.mover().yaw();
        ticks(body, 3);
        assertEq(helper, "⭐ its own rules again: no facing asked, no turn", closed, body.mover().yaw(), EPS);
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
        body.steer().strafe = 1f;   // hard left of where it faces
        ticks(body, 3);
        body.steer().strafe = 0f;
        ticks(body, 2);
        float heading = body.mover().yaw();
        assertTrue(helper, "set up: it faced its push and holds it — " + heading, Math.abs(heading) > 45f);

        body.steer().lookYaw = heading + 120f;
        body.mover().pushTurnOverride(com.lowdragmc.entitystudio.core.movement.turn.TurnOverride.of(
                TurnMode.CONTROL_ROTATION, -1f));
        ticks(body, 3);
        float turned = body.mover().yaw();
        assertEq(helper, "the override turned it to the look",
                0f, com.lowdragmc.entitystudio.core.movement.MovementUtils.wrapDegrees(turned - heading - 120f), 1f);

        body.mover().popTurnOverride(body.mover().turnOverride());
        ticks(body, 4);
        assertEq(helper, "⭐ and once it is gone the body stays there, not back to the old push", turned,
                body.mover().yaw(), 1f);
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
        org.joml.Vector3f east = com.lowdragmc.entitystudio.core.movement.Orientation.forward(90f, 0f,
                new org.joml.Vector3f());
        for (int i = 0; i < 3; i++) {
            body.mover().setOrientationIntent(east);
            ticks(body, 1);
        }
        assertEq(helper, "⭐ held where it faced", 0f, body.mover().yaw(), EPS);
        body.mover().popTurnOverride(locked);
        body.mover().setOrientationIntent(east);
        ticks(body, 1);
        assertEq(helper, "⭐ and turned once the override went", 90f,
                com.lowdragmc.entitystudio.core.movement.MovementUtils.wrapDegrees(body.mover().yaw()), 0.5f);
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
        body.mover().pushTurnOverride(com.lowdragmc.entitystudio.core.movement.turn.TurnOverride.of(
                TurnMode.MOVEMENT, -1f));
        body.steer().strafe = 1f;   // hard left of where it faces
        Vec3 from = body.entity().position();
        ticks(body, 3);
        assertEq(helper, "⭐ turned to face its push", 90f,
                Math.abs(com.lowdragmc.entitystudio.core.movement.MovementUtils.wrapDegrees(body.mover().yaw())), 1f);
        assertEq(helper, "⭐ and did not walk", 0.0,
                Math.hypot(body.x() - from.x, body.z() - from.z), 0.02);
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
        until(helper, body, "the not-player window opened",
                () -> body.mover().inputLocks().isLocked(CharacterIntentBlock.JUMP), 8);
        assertTrue(helper, "⭐ a player's turn window does not turn a body nobody steers",
                body.mover().turnOverride() == null);
        assertTrue(helper, "⭐ nor does a player's lock hold it",
                !body.mover().inputLocks().isLocked(CharacterIntentBlock.MOVE));
        helper.succeed();
    }

    // ---- the interruptible window ----

    private static final String SWING = "estest:mw_swing_windows";
    private static final String PLAIN = "estest:mw_swing_plain";
    /** The recovery, 1.0–1.5 of a 2 s swing, may be dodged out of. */
    private static final Montage SWING_MONTAGE = montage("swing_windows", 2f, NotifyEvent.state(1, 1.0f, 0.5f, 0,
            new InterruptWindowNotify(List.of("estest.mw.dodge"))));
    private static final Montage PLAIN_MONTAGE = montage("swing_plain", 2f);

    private static final ESAssets ABILITY_LIBRARY = ESGameTestHelpers.clipLibrary(
            ref -> constX("swing", "spine", 1f, 3f, false), ref -> null,
            ref -> switch (ref) {
                case SWING -> SWING_MONTAGE;
                case PLAIN -> PLAIN_MONTAGE;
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
        return GameplayAbilities.define("estest:mw_" + name, new AbilitySettings(
                GameplayTagContainer.ofNames(List.of(tag)), null, null,
                cancels.isEmpty() ? null : GameplayTagContainer.ofNames(cancels), null, "", "", null, null)
                .withBufferSeconds(buffer), () -> run -> {
        });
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
            assertTrue(helper, "it is the window that says so",
                    system.internalTryActivateAbilityFailureTags().hasTagExact(failTag));
            assertTrue(helper, "and the debugger reads why: " + system.whyNotActivate(dodge),
                    String.valueOf(system.whyNotActivate(dodge)).contains("window"));
            assertTrue(helper, "a buff, which cancels nothing, is not asked", system.tryActivateAbility(buff));
            assertTrue(helper, "and the attack runs on", attack.isActive());

            advance(system, 1.1f);
            assertTrue(helper, "⭐ a hit reaction no window lists is refused even in the recovery",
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
        assertTrue(helper, "⭐ no window on it: the hit reaction cuts it at once",
                plain.tryActivateAbility(plain.grantAbility(hit(), 1)));
        assertTrue(helper, "and it is cut", !attack.isActive());

        AbilitySystemComponent firm = bare(new AbilitySystemComponent());
        AbilityActivation committed = swing(firm, SWING);
        committed.setCanBeCanceled(false);
        assertTrue(helper, "a run that cannot be cancelled is not cancelled, so the window does not refuse",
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
        assertTrue(helper, "⭐ the recovery opened: it came out", system.activation(dodge) != null
                && system.activation(dodge).isActive());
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
        assertTrue(helper, "and it never came out", brief.activation(short_) == null || !brief.activation(short_).isActive());
        assertTrue(helper, "the attack ran on", second.isActive());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>On the player's own client</b>: the press waits there, and comes out predicted — the start runs on the
     * client and asks the server for it under its own key — the tick the recovery opens on the client's play.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBufferedPressOnThePlayersClientIsPredictedWhenItsWindowOpens(GameTestHelper helper) {
        AbilitySystemComponent server = bare(new AbilitySystemComponent());
        int attackHandle = server.grantAbility(attack(), 1);
        int dodge = server.grantAbility(waitingDodge(), 1);
        AbilityCopies.Telling client = bare(new AbilityCopies.Telling());
        AbilityCopies.tell(server, client);
        assertTrue(helper, "set up: the client has both grants", client.ability(attackHandle) != null
                && client.ability(dodge) != null);
        assertTrue(helper, "set up: the attack starts, predicted", client.tryActivateAbility(attackHandle));
        AbilityActivation attack = client.activation(attackHandle);
        client.playMontage(attack, SWING, 1f, "", 0f);
        int asked = client.told.size();

        advance(client, 0.3f);
        assertTrue(helper, "pressed in the blow: not now", !client.tryActivateAbility(dodge));
        assertTrue(helper, "⭐ waiting on the client", client.hasBufferedStart());
        assertEq(helper, "and nothing asked of the server yet", asked, client.told.size());

        advance(client, 0.85f);
        AbilityActivation dodged = client.activation(dodge);
        assertTrue(helper, "⭐ the recovery opened here: it came out", dodged != null && dodged.isActive());
        assertTrue(helper, "⭐ predicted, and asked of the server — " + client.told, client.told.size() > asked
                && client.told.get(asked).startsWith("try "));
        assertTrue(helper, "and it cut the attack short, telling the server so — " + client.told,
                !attack.isActive() && client.told.contains("cancel " + attack.activationKey().current()));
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
        assertTrue(helper, "⭐ half a second short of the window: refused — " + server.told,
                server.told.contains("failed 12"));

        montagesOf(server).advance(0.35f);
        server.serverTryActivateAbility(dodge, true, new PredictionKey(13, 0, false), null);
        assertTrue(helper, "⭐ 0.15 s short, within the slack: started — " + server.told,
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
        assertTrue(helper, "a montage offers all four", onMontage.containsAll(List.of(InputLockWindowNotify.TYPE,
                TurnWindowNotify.TYPE, InterruptWindowNotify.TYPE, ComboWindowNotify.TYPE)));
        assertTrue(helper, "a clip the lock, the turn and the combo", onClip.containsAll(List.of(
                InputLockWindowNotify.TYPE, TurnWindowNotify.TYPE, ComboWindowNotify.TYPE)));
        assertTrue(helper, "⭐ but not the interruptible window", !onClip.contains(InterruptWindowNotify.TYPE));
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
        assertTrue(helper, "and survives the other withers", back.withNet(back.net()).buffers()
                && back.withTriggers(List.of()).bufferSeconds() == 0.35f);
        assertTrue(helper, "none writes nothing",
                !AbilityCodec.writeSettings(AbilitySettings.NONE).contains("bufferSeconds"));
        assertEq(helper, "a negative waits for nothing", 0f, AbilitySettings.NONE.withBufferSeconds(-1f).bufferSeconds(),
                0f);
        assertEq(helper, "and a long one is clamped", AbilitySettings.MAX_BUFFER_SECONDS,
                AbilitySettings.NONE.withBufferSeconds(100f).bufferSeconds(), 0f);
        helper.succeed();
    }

    /**
     * ⭐ Every new window keeps what it was set to across a save — and the tag window, whose fields moved into the base it
     * now shares with the combo window, still does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theWindowsKeepTheirSettingsAcrossASave(GameTestHelper helper) {
        InputLockWindowNotify lock = new InputLockWindowNotify(List.of(CharacterIntentBlock.JUMP,
                CharacterIntentBlock.CROUCH), true);
        InputLockWindowNotify lockBack = new InputLockWindowNotify();
        lockBack.load(lock.save());
        assertEq(helper, "the lock's fields", List.of(CharacterIntentBlock.JUMP, CharacterIntentBlock.CROUCH),
                lockBack.fields());
        assertTrue(helper, "and its walk-out", lockBack.endsOnMove());
        InputLockWindowNotify players = new InputLockWindowNotify().setSteeredBy(
                com.lowdragmc.entitystudio.runtime.notify.SteeredBy.PLAYER);
        InputLockWindowNotify playersBack = new InputLockWindowNotify();
        playersBack.load(players.save());
        assertTrue(helper, "⭐ and whom it holds — the queen's are a player's only, and the boss must not get them",
                playersBack.steeredBy() == com.lowdragmc.entitystudio.runtime.notify.SteeredBy.PLAYER);
        assertEq(helper, "a fresh one locks the walk, the jump and the crouch",
                List.of(CharacterIntentBlock.MOVE, CharacterIntentBlock.VELOCITY, CharacterIntentBlock.JUMP,
                        CharacterIntentBlock.CROUCH), new InputLockWindowNotify().fields());

        TurnWindowNotify turn = new TurnWindowNotify(TurnMode.WARP_TARGET, 45f).setWarpTarget("Track")
                .setSteeredBy(com.lowdragmc.entitystudio.runtime.notify.SteeredBy.PLAYER);
        TurnWindowNotify turnBack = new TurnWindowNotify();
        turnBack.load(turn.save());
        assertTrue(helper, "the turn's mode, rate, target and bodies", turnBack.mode() == TurnMode.WARP_TARGET
                && turnBack.rate() == 45f && "Track".equals(turnBack.warpTarget())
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

        TagWindowNotify tag = new TagWindowNotify(GameplayTag.of("estest.mw.held"));
        CompoundTag saved = tag.save();
        TagWindowNotify tagBack = new TagWindowNotify();
        tagBack.load(saved);
        assertTrue(helper, "⭐ the tag window's tag, from the base", tagBack.tag() == tag.tag());
        helper.succeed();
    }
}
