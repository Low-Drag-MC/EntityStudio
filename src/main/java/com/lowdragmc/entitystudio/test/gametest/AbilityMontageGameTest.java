package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.clipLibrary;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.ability.PredictionKey;
import com.lowdragmc.entitystudio.core.ability.PredictionKeyDelegates;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.effects.GameplayCueEvent;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.NotifyContext;
import com.lowdragmc.entitystudio.core.notify.NotifyEnvironment;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyFire;
import com.lowdragmc.entitystudio.core.notify.NotifyPhase;
import com.lowdragmc.entitystudio.core.notify.NotifyRef;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.tasks.PlayMontageAndWaitTask;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueManager;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotifies;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueNotify;
import com.lowdragmc.entitystudio.runtime.cue.GameplayCueParameters;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * <b>What an ability plays</b> — doc 33 §35.31 (35c): the body's current montage and the ability animating it
 * ({@code AbilitySystemComponent.playMontage}), the ability's own Get Current Montage, Montage Jump To Section, Montage Set
 * Next Section Name and Montage Stop, the ability system's current-montage calls, the three requests a client sends,
 * and Play Montage And Wait on top. Each against Unreal 5.8's {@code PlayMontage}, {@code CurrentMontage*},
 * {@code ServerCurrentMontage*}, {@code NotifyAbilityEnded} and {@code AbilityTask_PlayMontageAndWait}.
 *
 * <p>On ability systems in trees of their own, an animation blueprint beside each: no entity, no world, and the
 * montages advanced by hand.
 */
@GameTestHolder(EntityStudio.MODID)
public final class AbilityMontageGameTest {

    private static final float EPS = 1e-4f;
    private static final float STEP = 0.05f;

    /** Three sections, each linked to the next: A at 0, B at 0.5, C at 1 — a second and a half, a 0.3 s blend-out. */
    private static final String COMBO = "estest:montage_combo";
    /** A second in a group of its own: it plays beside {@link #COMBO}. */
    private static final String UPPER = "estest:montage_upper";
    /** A second in {@link #COMBO}'s group: it cuts it off. */
    private static final String SWAP = "estest:montage_swap";

    private static final Montage COMBO_MONTAGE = montage(
            "combo",
            Montage.DEFAULT_GROUP,
            1.5f,
            List.of(new MontageSection("A", 0f, "B"), new MontageSection("B", 0.5f, "C"), new MontageSection("C", 1f)),
            0.3f);
    private static final Montage UPPER_MONTAGE = montage("upper", "upper", 1f, Montage.defaultSections(), 0.2f);
    private static final Montage SWAP_MONTAGE =
            montage("swap", Montage.DEFAULT_GROUP, 1f, Montage.defaultSections(), 0.2f);

    private static final ESAssets LIBRARY = clipLibrary(
            ref -> "swing".equals(ref) ? constX("swing", "spine", 1f, 1.5f, false) : null,
            ref -> null,
            ref -> switch (ref) {
                case COMBO -> COMBO_MONTAGE;
                case UPPER -> UPPER_MONTAGE;
                case SWAP -> SWAP_MONTAGE;
                default -> null;
            });

    private AbilityMontageGameTest() {}

    // ---- fixtures ----

    private static Montage montage(
            String name, String group, float length, List<MontageSection> sections, float blendOut) {
        return new Montage(
                name,
                group,
                List.of(new MontageSlotTrack(
                        MontageSlotTrack.DEFAULT_SLOT, List.of(new MontageSegment("swing", 0f, length)))),
                sections,
                ESGameTestHelpers.noBlend(),
                new MontageBlend(blendOut, AlphaBlendOption.LINEAR, ""),
                -1f,
                true,
                "",
                0,
                new NotifyEvent[0]);
    }

    /** {@code system} in a tree of its own with an animation blueprint beside it. */
    private static <T extends AbilitySystemComponent> T body(T system) {
        ESObject root = new ESObject();
        root.addComponent(system);
        root.addComponent(new AnimationBlueprintComponent());
        PrefabInstance.in(LIBRARY).editor(true).adopt(root);
        return system;
    }

    /** The authority's body. */
    private static AbilitySystemComponent server() {
        return body(new AbilitySystemComponent());
    }

    /** A copy nobody here steers — a watcher: Unreal's simulated proxy. */
    private static final class Watching extends AbilityCopies.Copy {
        Watching() {
            super(false);
        }

        @Override
        public boolean isLocallyControlled() {
            return false;
        }
    }

    private static MontagePlayer montages(AbilitySystemComponent system) {
        return system.owner().getComponent(AnimationBlueprintComponent.class).montages();
    }

    /** {@code seconds} of the montages' own time, a tick at a time. */
    private static void advance(AbilitySystemComponent system, float seconds) {
        for (float done = 0f; done < seconds - EPS; done += STEP) {
            montages(system).advance(STEP);
        }
    }

    /** An ability that runs until something ends it — what the tests play montages for, from outside. */
    private static AbilityDef idle(String name) {
        return idle(name, AbilitySettings.NONE);
    }

    private static AbilityDef idle(String name, AbilitySettings settings) {
        return GameplayAbilities.define("estest:montage_" + name, settings, () -> run -> {});
    }

    /** Grants {@code ability} and starts it — a test that cannot start it has nothing to test. */
    private static AbilityActivation start(AbilitySystemComponent system, AbilityDef ability) {
        int handle = system.grantAbility(ability, 1);
        if (!system.tryActivateAbility(handle)) {
            throw new IllegalStateException(ability.id() + " did not start");
        }
        return system.activation(handle);
    }

    /**
     * Play Montage And Wait, begun on {@code run} as an ability's graph begins it, writing down what it says.
     */
    private static PlayMontageAndWaitTask playAndWait(
            AbilityActivation run,
            String montage,
            boolean stopWhenAbilityEnds,
            boolean allowInterruptAfterBlendOut,
            List<String> heard) {
        PlayMontageAndWaitTask task = PlayMontageAndWaitTask.playMontageAndWait(
                run,
                "",
                montage,
                1f,
                "",
                stopWhenAbilityEnds,
                0f,
                allowInterruptAfterBlendOut,
                run.system().owner(),
                true,
                0,
                MoveMixMode.OVERRIDE_ALL,
                RootMotionTurn.MOVER_SETTING);
        task.onCompleted.add(event -> heard.add("completed"));
        task.onBlendOut.add(event -> heard.add("blendOut"));
        task.onInterrupted.add(event -> heard.add("interrupted"));
        task.onCancelled.add(event -> heard.add("cancelled"));
        run.beginTask(task);
        return task;
    }

    // ---- A–C. the current montage, and the ability animating it ----

    /**
     * ⭐⭐ <b>What an ability plays through the ability system is the body's current montage, and the ability the one
     * animating it</b> — Unreal's {@code PlayMontage} ({@code AbilitySystemComponent_Abilities.cpp:3035-3140}): its length
     * back, or -1 for nothing played, which changes nothing. Started at a section, it starts there. A montage the
     * animation blueprint plays by itself is not the ability system's: cutting this one off, it leaves no current
     * montage — and lets go of nobody.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void whatAnAbilityPlaysIsTheCurrentMontageAndTheAbilityTheOneAnimatingIt(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("records"));
        assertEq(helper, "nothing current before anything plays", "", system.getCurrentMontage());
        assertTrue(helper, "and nobody animating", system.getAnimatingAbility() == null);
        assertEq(
                helper,
                "a montage the library has not got plays nothing",
                -1f,
                system.playMontage(run, "estest:montage_nowhere", 1f, "", 0f),
                EPS);
        assertTrue(helper, "and makes nobody animating", system.getAnimatingAbility() == null);

        assertEq(helper, "⭐ it plays: its length back", 1.5f, system.playMontage(run, COMBO, 1f, "", 0f), EPS);
        assertEq(helper, "the current montage", COMBO, system.getCurrentMontage());
        assertTrue(
                helper,
                "⭐ its ability the one animating",
                system.getAnimatingAbility() == run && system.isAnimatingAbility(run));
        assertEq(helper, "and the ability's own current montage", COMBO, run.getCurrentMontage());
        assertTrue(
                helper,
                "the play the ability's own",
                run.currentMontagePlay() != null
                        && run.currentMontagePlay() == montages(system).activeInstance(COMBO_MONTAGE));

        system.playMontage(run, COMBO, 1f, "B", 0f);
        assertEq(helper, "started at the section it was told", "B", system.getCurrentMontageSectionName());
        assertEq(
                helper,
                "at its start",
                0.5f,
                montages(system).activeInstance(COMBO_MONTAGE).position(),
                EPS);

        montages(system).play(SWAP_MONTAGE, SWAP, 1f, 0f, true);
        assertEq(
                helper,
                "⚠️ cut off by the blueprint's own play, the current montage is no longer active",
                "",
                system.getCurrentMontage());
        assertTrue(helper, "and that play is not the ability system's", system.getAnimatingAbility() == run);
        assertEq(helper, "nor did it touch the ability's own", COMBO, run.getCurrentMontage());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The ability's montage calls act only while it is the ability animating the body</b> — Unreal's
     * {@code MontageJumpToSection}, {@code MontageSetNextSectionName} and {@code MontageStop}
     * ({@code GameplayAbility.cpp:1470-1504}): another ability's do nothing, and once another ability's montage is the
     * body's current one, neither do this one's — though its own still plays beside it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theAbilitysMontageCallsActOnlyWhileItIsTheOneAnimating(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation first = start(system, idle("gate_first"));
        AbilityActivation second = start(system, idle("gate_second"));
        system.playMontage(first, COMBO, 1f, "", 0f);
        MontageInstance combo = montages(system).activeInstance(COMBO_MONTAGE);

        second.montageJumpToSection("C");
        assertEq(helper, "⭐ another ability's jump does nothing", "A", combo.currentSection());
        second.montageSetNextSectionName("A", "C");
        assertEq(helper, "nor its relink", 1, combo.nextSectionIndex(0));
        second.montageStop(-1f);
        assertTrue(helper, "nor its stop", combo.isActive());

        first.montageSetNextSectionName("A", "C");
        assertEq(helper, "the animating ability's relink", 2, combo.nextSectionIndex(0));
        first.montageJumpToSection("B");
        assertEq(helper, "and its jump", "B", combo.currentSection());

        system.playMontage(second, UPPER, 1f, "", 0f);
        MontageInstance upper = montages(system).activeInstance(UPPER_MONTAGE);
        assertTrue(helper, "both play, in groups of their own", combo.isActive() && upper.isActive());
        first.montageJumpToSection("C");
        assertEq(helper, "⭐ no longer the one animating: the first's jump does nothing", "B", combo.currentSection());
        first.montageStop(-1f);
        assertTrue(helper, "nor its stop", combo.isActive());
        second.montageStop(0.05f);
        assertTrue(helper, "the second's stop stops its own", upper.isStopped());
        assertEq(helper, "over the blend-out it was given", 0.05f, upper.blendTime(), EPS);
        assertTrue(helper, "and not the first's", combo.isActive());
        helper.succeed();
    }

    /**
     * ⭐ <b>Montage Stop blends out over the montage's own time unless told one</b> — Unreal's {@code CurrentMontageStop}
     * ({@code :3504-3521}): an override of zero or more is the time, below zero the montage's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void montageStopBlendsOutOverTheMontagesOwnTimeUnlessToldOne(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("stop"));
        system.playMontage(run, COMBO, 1f, "", 0f);
        MontageInstance own = montages(system).activeInstance(COMBO_MONTAGE);
        run.montageStop(-1f);
        assertTrue(helper, "stopped", own.isStopped());
        assertEq(helper, "⭐ over its own blend-out", 0.3f, own.blendTime(), EPS);
        assertEq(helper, "and no longer the current montage", "", system.getCurrentMontage());
        system.playMontage(run, COMBO, 1f, "", 0f);
        MontageInstance told = montages(system).activeInstance(COMBO_MONTAGE);
        run.montageStop(0f);
        assertTrue(helper, "zero is a time too", told.isStopped());
        assertEq(helper, "the one it was told", 0f, told.blendTime(), EPS);
        system.currentMontageStop();
        assertTrue(helper, "nothing active, nothing to stop — and nothing thrown", true);

        system.playMontage(run, COMBO, 1f, "", 0f);
        MontageInstance named = montages(system).activeInstance(COMBO_MONTAGE);
        system.stopMontageIfCurrent(UPPER, -1f);
        assertTrue(helper, "Stop Montage If Current: another montage's name stops nothing", named.isActive());
        system.stopMontageIfCurrent(COMBO, 0.1f);
        assertTrue(helper, "⭐ the current one's stops it", named.isStopped());
        assertEq(helper, "over the time it was given", 0.1f, named.blendTime(), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>An ability's end lets go of it as the one animating</b> — Unreal's {@code NotifyAbilityEnded}
     * ({@code AbilitySystemComponent_Abilities.cpp:1240-1244}): its own current montage with it, the montage playing on.
     * ⚠️ As Unreal's, an ability that is not the one animating as it ends keeps naming what it played — a Per Actor one
     * into its next run.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilitysEndLetsGoOfItAsTheOneAnimating(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("ends"));
        system.playMontage(run, COMBO, 1f, "", 0f);
        run.endAbility();
        assertTrue(helper, "⭐ its end let go of it", system.getAnimatingAbility() == null);
        assertEq(helper, "and of its own current montage", "", run.getCurrentMontage());
        assertEq(
                helper, "the montage plays on: nothing of the ability's stopped it", COMBO, system.getCurrentMontage());

        AbilitySettings perActor = AbilitySettings.NONE.withNet(
                AbilitySettings.NONE.net().withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR));
        int keptHandle = system.grantAbility(idle("kept", perActor), 1);
        assertTrue(helper, "the Per Actor one starts", system.tryActivateAbility(keptHandle));
        AbilityActivation kept = system.activation(keptHandle);
        system.playMontage(kept, COMBO, 1f, "", 0f);
        AbilityActivation other = start(system, idle("takes_over"));
        system.playMontage(other, UPPER, 1f, "", 0f);
        kept.endAbility();
        assertTrue(helper, "the other is still the one animating", system.getAnimatingAbility() == other);
        assertEq(
                helper,
                "⚠️ not the one animating as it ended, it still names what it played (Unreal)",
                COMBO,
                kept.getCurrentMontage());
        assertTrue(helper, "it starts again", system.tryActivateAbility(keptHandle));
        assertTrue(helper, "on the same instance", system.activation(keptHandle) == kept);
        assertEq(helper, "and still names it — a run is not where it is emptied", COMBO, kept.getCurrentMontage());
        helper.succeed();
    }

    // ---- D. the current-montage calls ----

    /**
     * ⭐ <b>The current montage answers for its active play</b> — Unreal's {@code GetCurrentMontageSectionID / Name /
     * Length / TimeLeft} and {@code CurrentMontageGetNextSectionName} ({@code :3598-3611}, {@code :3783-3854}): the section
     * it is in, how long that lasts and how long is left, what follows it; nothing once it blends out. A next section
     * the montage has not got unlinks, as Unreal's {@code SetNextSectionName} does ({@code AnimMontage.cpp:1839-1873}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theCurrentMontageAnswersForItsActivePlay(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("queries"));
        system.playMontage(run, COMBO, 1f, "", 0f);
        advance(system, 0.2f);
        assertEq(helper, "in its first section", 0, system.getCurrentMontageSectionID());
        assertEq(helper, "by name", "A", system.getCurrentMontageSectionName());
        assertEq(helper, "half a second long", 0.5f, system.getCurrentMontageSectionLength(), EPS);
        assertEq(helper, "with 0.3 left", 0.3f, system.getCurrentMontageSectionTimeLeft(), 1e-3f);
        assertEq(helper, "B after it", "B", system.currentMontageGetNextSectionName());

        run.montageSetNextSectionName("A", "C");
        assertEq(helper, "relinked", "C", system.currentMontageGetNextSectionName());
        run.montageSetNextSectionName("A", "nowhere");
        assertEq(helper, "⭐ a section it has not got unlinks (Unreal)", "", system.currentMontageGetNextSectionName());

        run.montageJumpToSection("C");
        assertEq(helper, "the last section", 2, system.getCurrentMontageSectionID());
        assertEq(helper, "to the montage's end", 0.5f, system.getCurrentMontageSectionLength(), EPS);
        assertEq(helper, "all of it left", 0.5f, system.getCurrentMontageSectionTimeLeft(), EPS);
        assertEq(helper, "nothing after it", "", system.currentMontageGetNextSectionName());

        run.montageStop(0.1f);
        assertEq(helper, "blending out, nothing is current", "", system.getCurrentMontage());
        assertEq(helper, "no section", -1, system.getCurrentMontageSectionID());
        assertEq(helper, "no name", "", system.getCurrentMontageSectionName());
        assertEq(helper, "no length", 0f, system.getCurrentMontageSectionLength(), EPS);
        assertEq(helper, "no time left", -1f, system.getCurrentMontageSectionTimeLeft(), EPS);
        assertEq(helper, "nothing next", "", system.currentMontageGetNextSectionName());
        assertEq(
                helper,
                "⚠️ the ability's own still names it while it is the one animating (Unreal)",
                COMBO,
                run.getCurrentMontage());
        helper.succeed();
    }

    // ---- G. Play Montage And Wait ----

    /**
     * ⭐⭐ <b>Play Montage And Wait lets go of the ability as its montage blends out</b> — Unreal's
     * {@code OnMontageBlendingOut} ({@code AbilityTask_PlayMontageAndWait.cpp:32-38}): cut off, always; blending out at
     * its end, only when it may not be interrupted after — with Allow Interrupt After Blend Out it stays the ability's
     * until the ability ends.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void playMontageAndWaitLetsGoOfTheAbilityAsItsMontageBlendsOut(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation plain = start(system, idle("wait_plain"));
        List<String> heard = new ArrayList<>();
        playAndWait(plain, COMBO, true, false, heard);
        assertTrue(
                helper,
                "playing through the ability system",
                system.isAnimatingAbility(plain) && COMBO.equals(system.getCurrentMontage()));
        advance(system, 1.25f);
        assertEq(helper, "its blend-out began", List.of("blendOut"), heard);
        assertTrue(helper, "⭐ and let go of the ability as it did", system.getAnimatingAbility() == null);
        assertEq(helper, "its own current montage with it", "", plain.getCurrentMontage());
        assertTrue(helper, "while the ability runs on", !plain.hasEnded());

        AbilityActivation lingering = start(system, idle("wait_lingering"));
        List<String> lingered = new ArrayList<>();
        playAndWait(lingering, COMBO, true, true, lingered);
        advance(system, 1.25f);
        assertEq(helper, "blending out", List.of("blendOut"), lingered);
        assertTrue(
                helper,
                "⭐ still interruptible after it: still the one animating",
                system.isAnimatingAbility(lingering));
        advance(system, 0.5f);
        assertEq(helper, "it played out", List.of("blendOut", "completed"), lingered);
        assertTrue(helper, "and stays the ability's until the ability ends", system.isAnimatingAbility(lingering));
        lingering.endAbility();
        assertTrue(helper, "as it does", system.getAnimatingAbility() == null);

        for (boolean allow : new boolean[] {false, true}) {
            AbilityActivation cut = start(system, idle("wait_cut_" + allow));
            List<String> cutHeard = new ArrayList<>();
            playAndWait(cut, COMBO, true, allow, cutHeard);
            advance(system, 0.2f);
            montages(system).play(SWAP_MONTAGE, SWAP, 1f, 0f, true);
            advance(system, STEP);
            assertEq(helper, "cut off (" + allow + ")", List.of("interrupted"), cutHeard);
            assertTrue(
                    helper,
                    "⭐ cut off, it is let go of either way (" + allow + ")",
                    system.getAnimatingAbility() == null);
            cut.endAbility();
        }
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A cancel stops the montage while it is still the ability's — paused included — and not once another
     * ability's has taken the body over</b> — Unreal's {@code StopPlayingMontage}
     * ({@code AbilityTask_PlayMontageAndWait.cpp:217-259}): the ability the one animating and its montage the current one,
     * {@code Montage_IsActive} (a paused one is). It used to stop its own play whatever was animating, and not a paused
     * one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCancelStopsTheMontageOnlyWhileItIsStillTheAbilitys(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation paused = start(system, idle("cancel_paused"));
        List<String> heard = new ArrayList<>();
        playAndWait(paused, COMBO, true, false, heard);
        advance(system, 0.2f);
        MontageInstance held = montages(system).activeInstance(COMBO_MONTAGE);
        montages(system).setPaused(true, COMBO_MONTAGE);
        assertTrue(helper, "paused: not playing, still active", !held.isPlaying() && held.isActive());
        paused.cancelAbility();
        assertTrue(helper, "⭐ a paused montage is stopped as its ability is cancelled", held.isStopped());
        assertEq(helper, "and the cancel said On Interrupted", List.of("interrupted"), heard);

        AbilityActivation first = start(system, idle("cancel_first"));
        List<String> firstHeard = new ArrayList<>();
        playAndWait(first, COMBO, true, false, firstHeard);
        MontageInstance combo = montages(system).activeInstance(COMBO_MONTAGE);
        AbilityActivation second = start(system, idle("cancel_second"));
        List<String> secondHeard = new ArrayList<>();
        playAndWait(second, UPPER, true, false, secondHeard);
        first.cancelAbility();
        assertTrue(
                helper,
                "⭐ the body's current montage is the second's: the first's plays on (Unreal)",
                combo.isActive());
        assertEq(helper, "and its cancel says nothing", List.of(), firstHeard);
        second.cancelAbility();
        assertTrue(helper, "the second's is stopped", !montages(system).isActive(UPPER_MONTAGE));
        assertEq(helper, "with On Interrupted", List.of("interrupted"), secondHeard);

        AbilityActivation released = start(system, idle("cancel_released"));
        List<String> releasedHeard = new ArrayList<>();
        playAndWait(released, COMBO, true, false, releasedHeard);
        MontageInstance kept = montages(system).activeInstance(COMBO_MONTAGE);
        system.clearAnimatingAbility(released);
        released.cancelAbility();
        assertTrue(
                helper, "⭐ its montage still the current one, but the ability let go of: it plays on", kept.isActive());
        assertEq(helper, "and the cancel says nothing", List.of(), releasedHeard);

        AbilityActivation both = start(system, idle("cancel_both"));
        List<String> comboHeard = new ArrayList<>();
        playAndWait(both, COMBO, true, false, comboHeard);
        MontageInstance earlier = montages(system).activeInstance(COMBO_MONTAGE);
        List<String> upperHeard = new ArrayList<>();
        playAndWait(both, UPPER, true, false, upperHeard);
        MontageInstance later = montages(system).activeInstance(UPPER_MONTAGE);
        both.cancelAbility();
        assertEq(
                helper,
                "⭐ the task whose montage is no longer the current one says nothing — not even of the one that is",
                List.of(),
                comboHeard);
        assertTrue(helper, "and leaves its montage playing (Unreal)", earlier.isActive());
        assertEq(helper, "the task whose montage is the current one stops it", List.of("interrupted"), upperHeard);
        assertTrue(helper, "and it is stopped", later.isStopped());

        AbilityActivation ending = start(system, idle("cancel_ending"));
        List<String> endingHeard = new ArrayList<>();
        playAndWait(ending, UPPER, true, false, endingHeard);
        MontageInstance own = montages(system).activeInstance(UPPER_MONTAGE);
        ending.endAbility();
        assertTrue(helper, "an end stops it too, while it is the ability's (Stop When Ability Ends)", own.isStopped());
        assertTrue(helper, "and the end then let go of it", system.getAnimatingAbility() == null);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>An ability that plays its montage again keeps its second play</b> — ⚠️ not Unreal's: its
     * {@code OnMontageBlendingOut} asks whether the ability's current montage is the <b>asset</b> it played
     * ({@code AbilityTask_PlayMontageAndWait.cpp:20}), so the first play, cut off by the second, lets the ability go while
     * the second is the body's montage — after which its own jumps do nothing and its cancel stops nothing (doc 33 §35.31
     * G). Ours asks about the play.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityThatPlaysItsMontageAgainKeepsItsSecondPlay(GameTestHelper helper) {
        AbilitySystemComponent system = server();
        AbilityActivation run = start(system, idle("replays"));
        List<String> firstHeard = new ArrayList<>();
        playAndWait(run, COMBO, true, false, firstHeard);
        advance(system, 0.1f);
        List<String> secondHeard = new ArrayList<>();
        playAndWait(run, COMBO, true, false, secondHeard);
        MontageInstance second = montages(system).activeInstance(COMBO_MONTAGE);
        advance(system, STEP);
        assertEq(helper, "the first play heard it was cut off", List.of("interrupted"), firstHeard);
        assertTrue(
                helper,
                "⭐ the ability is still the one animating: its second play is the body's montage",
                system.isAnimatingAbility(run));
        run.montageJumpToSection("C");
        assertEq(helper, "so its jump reaches it", "C", second.currentSection());
        run.cancelAbility();
        assertTrue(helper, "and its cancel stops it", second.isStopped());
        assertEq(helper, "the second play said so", List.of("interrupted"), secondHeard);
        helper.succeed();
    }

    // ---- E–F. the client asks, the server follows ----

    /**
     * ⭐⭐⭐ <b>The client that steers the body does it here and asks the server</b> — Unreal's
     * {@code CurrentMontageJumpToSection}, {@code CurrentMontageSetNextSectionName} and {@code CurrentMontageSetPlayRate}
     * ({@code AbilitySystemComponent_Abilities.cpp:3540-3632}): each done at once on this copy and sent; a stop is not.
     * ⚠️ Ours: the relink and the rate each go up under a key of their own, and are held against the server's older
     * records until the server answers it (doc 33 §35.31 F); the jump is held as an ability's jump always was.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theClientDoesItHereAndAsksTheServer(GameTestHelper helper) {
        AbilitySystemComponent server = server();
        AbilityDef plays = GameplayAbilities.define(
                "estest:montage_owner_plays",
                AbilitySettings.NONE,
                () -> run -> run.system().playMontage(run, COMBO, 1f, "", 0f));
        int handle = server.grantAbility(plays, 1);
        int bystanderHandle = server.grantAbility(idle("owner_bystander"), 1);
        AbilityCopies.Telling owner = body(new AbilityCopies.Telling());
        tell(server, owner);
        assertTrue(helper, "it starts here, predicted", owner.tryActivateAbility(handle));
        AbilityActivation run = owner.activation(handle);
        MontageInstance combo = montages(owner).activeInstance(COMBO_MONTAGE);
        assertTrue(helper, "playing here, under a key", combo != null && combo.predictionKey() != 0);
        assertTrue(helper, "and it is the one animating here", owner.isAnimatingAbility(run));
        assertTrue(helper, "a bystander starts too", owner.tryActivateAbility(bystanderHandle));
        AbilityActivation bystander = owner.activation(bystanderHandle);
        owner.told.clear();

        bystander.montageJumpToSection("C");
        bystander.montageSetNextSectionName("A", "C");
        assertEq(helper, "⭐ an ability not animating does nothing here and asks nothing", List.of(), owner.told);

        run.montageJumpToSection("B");
        assertEq(helper, "⭐ jumped here", "B", combo.currentSection());
        assertTrue(helper, "ahead of the server", combo.isSectionPredicted());
        run.montageSetNextSectionName("B", "A");
        assertEq(helper, "relinked here", 0, combo.nextSectionIndex(1));
        assertTrue(helper, "⭐ and held", combo.isLinkHeld(1));
        owner.currentMontageSetPlayRate(2f);
        assertEq(helper, "faster here", 2f, combo.playRate(), EPS);
        assertTrue(helper, "and held", combo.isRateHeld());
        run.montageStop(-1f);
        assertTrue(helper, "stopped here", combo.isStopped());
        run.montageJumpToSection("C");
        run.montageSetNextSectionName("A", "B");
        owner.currentMontageSetPlayRate(3f);

        assertEq(
                helper,
                "three requests: a stop is not one, and ⚠️ nothing is asked of a montage no longer playing here",
                3,
                owner.told.size());
        assertEq(helper, "the jump", "jump " + COMBO + " B", owner.told.get(0));
        String[] next = owner.told.get(1).split(" ");
        assertEq(
                helper,
                "the relink: the montage, where this copy is, the two sections",
                List.of("next", COMBO, "0.5", "B", "A"),
                List.of(next).subList(0, 5));
        String[] rate = owner.told.get(2).split(" ");
        assertEq(
                helper, "the rate", List.of("rate", COMBO, "2.0"), List.of(rate).subList(0, 3));
        int linkKey = Integer.parseInt(next[5]);
        int rateKey = Integer.parseInt(rate[3]);
        assertTrue(helper, "each under a key of its own", linkKey > 0 && rateKey > linkKey);

        PredictionKeyDelegates.catchUpTo(linkKey);
        assertTrue(helper, "⭐ the server answered the relink: no longer held", !combo.isLinkHeld(1));
        assertTrue(helper, "the rate still is", combo.isRateHeld());
        PredictionKeyDelegates.catchUpTo(rateKey);
        assertTrue(helper, "and then the rate", !combo.isRateHeld());

        owner.playMontage(run, COMBO, 1f, "", 0f);
        MontageInstance again = montages(owner).activeInstance(COMBO_MONTAGE);
        owner.told.clear();
        owner.currentMontageSetPlayRate(Float.NaN);
        assertEq(helper, "a rate that is not a number does not get through the door", List.of(), owner.told);
        assertTrue(helper, "⚠️ and what nobody will answer is not held", again != null && !again.isRateHeld());

        assertTrue(helper, "it starts again", owner.tryActivateAbility(handle));
        int tryKey = Integer.parseInt(owner.told.getFirst().substring("try ".length()));
        MontageInstance predicted = montages(owner).activeInstance(COMBO_MONTAGE);
        assertEq(
                helper,
                "⭐ played under the key its start was sent under",
                tryKey,
                predicted == null ? 0 : predicted.predictionKey());
        PredictionKeyDelegates.reject(tryKey);
        assertTrue(helper, "⭐ and taken back when the server refuses the start", predicted.isStopped());
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>The server does what the client asked of the montage that is current there, whoever animates it</b> —
     * Unreal's {@code ServerCurrentMontage*} ({@code AbilitySystemComponent_Abilities.cpp:3639-3739}): another montage's
     * request is nothing; a relink moves this playhead to the client's when it is not in the client's section, or not in
     * the section relinked ({@code :3649-3663}) — kept inside the montage, where Unreal takes it as it is; each answered
     * under its key whatever was done. A rate or a position that is not a number is refused at the door.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServerFollowsTheClientOnlyForItsCurrentMontage(GameTestHelper helper) {
        AbilitySystemComponent server = server();
        AbilityActivation run = start(server, idle("served"));
        server.playMontage(run, COMBO, 1f, "", 0f);
        MontageInstance combo = montages(server).activeInstance(COMBO_MONTAGE);

        server.serverCurrentMontageJumpToSectionName(UPPER, "C");
        assertEq(helper, "another montage's jump is not this one's", "A", combo.currentSection());
        server.clearAnimatingAbility(run);
        server.serverCurrentMontageJumpToSectionName(COMBO, "B");
        assertEq(helper, "⭐ the current montage's is done, nobody animating it", "B", combo.currentSection());

        PredictionKey same = PredictionKey.createNewPredictionKey(false);
        server.serverCurrentMontageSetNextSectionName(COMBO, 0.6f, "B", "A", same);
        assertEq(helper, "relinked", 0, combo.nextSectionIndex(1));
        assertEq(helper, "in the client's section and the one relinked: not moved", 0.5f, combo.position(), EPS);
        assertTrue(helper, "and answered", server.isAcknowledged(same.current()));

        server.serverCurrentMontageSetNextSectionName(
                COMBO, 1.1f, "C", "A", PredictionKey.createNewPredictionKey(false));
        assertEq(helper, "⭐ the client was in another section: moved to where it was", 1.1f, combo.position(), EPS);
        assertEq(helper, "into its section", "C", combo.currentSection());
        server.serverCurrentMontageSetNextSectionName(
                COMBO, 1.2f, "B", "C", PredictionKey.createNewPredictionKey(false));
        assertEq(helper, "⭐ in the client's section but not the one relinked: moved too", 1.2f, combo.position(), EPS);
        server.serverCurrentMontageSetNextSectionName(
                COMBO, 99f, "A", "B", PredictionKey.createNewPredictionKey(false));
        assertEq(helper, "⚠️ a position past the end is kept inside the montage", 1.5f, combo.position(), EPS);

        PredictionKey other = PredictionKey.createNewPredictionKey(false);
        server.serverCurrentMontageSetNextSectionName(UPPER, 0.1f, "A", "C", other);
        assertEq(helper, "another montage's relink is not this one's", 1, combo.nextSectionIndex(0));
        assertTrue(
                helper,
                "⭐ and still answered, so the client lets go of what it held",
                server.isAcknowledged(other.current()));

        PredictionKey faster = PredictionKey.createNewPredictionKey(false);
        server.serverCurrentMontageSetPlayRate(COMBO, 0.5f, faster);
        assertEq(helper, "the rate", 0.5f, combo.playRate(), EPS);
        assertTrue(helper, "answered", server.isAcknowledged(faster.current()));
        server.serverCurrentMontageSetPlayRate(UPPER, 3f, PredictionKey.createNewPredictionKey(false));
        assertEq(helper, "another montage's rate is not this one's", 0.5f, combo.playRate(), EPS);

        assertTrue(
                helper,
                "⚠️ a rate that is not a number is refused at the door",
                !server.rpc("server_current_montage_set_play_rate", COMBO, Float.NaN, 0));
        assertTrue(
                helper,
                "and a position",
                !server.rpc(
                        "server_current_montage_set_next_section_name", COMBO, Float.POSITIVE_INFINITY, "A", "B", 0));
        assertEq(helper, "nothing changed", 0.5f, combo.playRate(), EPS);
        assertTrue(helper, "a number gets through", server.rpc("server_current_montage_set_play_rate", COMBO, 1f, 0));
        assertEq(helper, "and is done", 1f, combo.playRate(), EPS);
        helper.succeed();
    }

    // ---- I. a watcher ----

    /**
     * ⭐ <b>A copy that only watches the body is told which montage is current, and the copy that steers it keeps its
     * own</b> — Unreal's {@code PlayMontageSimulated} setting {@code AnimMontage} on a simulated proxy
     * ({@code AbilitySystemComponent_Abilities.cpp:3142-3156}) — with nobody animating — and its
     * {@code OnRep_ReplicatedAnimMontage} doing nothing for a body that is locally controlled ({@code :3303}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWatcherIsToldWhichMontageIsCurrentAndTheOwnerKeepsItsOwn(GameTestHelper helper) {
        AbilitySystemComponent server = server();
        AbilityActivation run = start(server, idle("watched"));
        server.playMontage(run, COMBO, 1f, "", 0f);

        Watching watcher = body(new Watching());
        tell(server, watcher);
        assertEq(helper, "told, but not playing here yet: not active", "", watcher.getCurrentMontage());
        montages(watcher).play(COMBO_MONTAGE, COMBO, 1f, 0f, true); // what its blueprint's records play
        assertEq(helper, "⭐ playing here, it is the current montage", COMBO, watcher.getCurrentMontage());
        assertEq(helper, "and answers for its sections", "A", watcher.getCurrentMontageSectionName());
        assertTrue(helper, "nobody animating it, as Unreal's simulated proxy", watcher.getAnimatingAbility() == null);

        AbilityCopies.Copy owner = body(new AbilityCopies.Copy(true));
        tell(server, owner);
        montages(owner).play(COMBO_MONTAGE, COMBO, 1f, 0f, true);
        assertEq(
                helper,
                "⭐ the owner's copy is not told: what it plays itself is its own",
                "",
                owner.getCurrentMontage());
        helper.succeed();
    }

    // ---- J. a cue on the montage ----

    private static NotifyContext crossing(AbilitySystemComponent system, int montageInstanceId, NotifyEvent event) {
        NotifyRef ref = new NotifyRef(event, "montage", "combo", 1f, event.time(), false, montageInstanceId);
        return new NotifyContext(
                new NotifyFire(ref, NotifyPhase.POINT, 0f, 0f, false, 1),
                system.owner(),
                null,
                montages(system),
                new NotifyEnvironment());
    }

    /**
     * ⭐ <b>A cue on the ability's montage carries the ability's level</b> — Unreal's {@code AnimNotify_GameplayCue}
     * ({@code AnimNotify_GameplayCue.cpp:39-49}): when the montage is the body's current one and an ability animates it;
     * any other play's, or once the ability is let go of, the default.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCueOnTheAbilitysMontageCarriesTheAbilitysLevel(GameTestHelper helper) {
        GameplayTag tag = GameplayTag.of("gameplaycue.amgt.level");
        List<Integer> levels = new ArrayList<>();
        GameplayCueManager.register(tag, new GameplayCueNotify() {
            @Override
            public void handle(ESObject target, GameplayCueEvent event, GameplayCueParameters parameters) {
                levels.add(parameters.abilityLevel());
            }
        });
        try {
            AbilitySystemComponent system = server();
            int handle = system.grantAbility(idle("cue_level"), 4);
            assertTrue(helper, "it starts", system.tryActivateAbility(handle));
            AbilityActivation run = system.activation(handle);
            system.playMontage(run, COMBO, 1f, "", 0f);
            int combo = montages(system).activeInstance(COMBO_MONTAGE).instanceId();
            GameplayCueNotifies.Burst burst = new GameplayCueNotifies.Burst(tag);
            NotifyEvent event = NotifyEvent.instant(0, 0.2f, 0, burst);
            burst.notify(crossing(system, combo, event));
            assertEq(helper, "⭐ the ability's level", List.of(4), levels);

            int upper = montages(system).play(UPPER_MONTAGE, UPPER, 1f, 0f, true);
            burst.notify(crossing(system, upper, event));
            assertEq(helper, "another play's notify: the default", List.of(4, 1), levels);

            system.clearAnimatingAbility(run);
            burst.notify(crossing(system, combo, event));
            assertEq(helper, "nobody animating: the default", List.of(4, 1, 1), levels);
        } finally {
            GameplayCueManager.unregister(tag);
        }
        helper.succeed();
    }
}
