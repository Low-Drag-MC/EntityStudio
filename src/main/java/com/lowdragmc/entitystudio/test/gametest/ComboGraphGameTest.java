package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertEq;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.*;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboLatePress;
import com.lowdragmc.entitystudio.core.combo.ComboLink;
import com.lowdragmc.entitystudio.core.combo.ComboMove;
import com.lowdragmc.entitystudio.core.combo.ComboPress;
import com.lowdragmc.entitystudio.core.combo.ComboTiming;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectEntry;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageInstance;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.movement.layered.MoveMixMode;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionMix;
import com.lowdragmc.entitystudio.core.movement.layered.RootMotionTurn;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagCountContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.StandardEffects;
import com.lowdragmc.entitystudio.runtime.ability.combo.ComboRun;
import com.lowdragmc.entitystudio.runtime.notify.ComboCancelPointNotify;
import com.lowdragmc.entitystudio.runtime.notify.ComboWindowNotify;
import com.lowdragmc.entitystudio.runtime.notify.InterruptWindowNotify;
import com.lowdragmc.entitystudio.runtime.notify.MontageNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import com.lowdragmc.entitystudio.runtime.rpc.NetObjects;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * <b>A combo graph, run</b> (doc 57 §11) — one ability playing a character's moves one after another as presses come in,
 * on a real ability system with real montages: a chain going on inside its windows and at its cancel points, another
 * string waiting for the swing, a finisher taking nothing new, requirements and cooldowns choosing the way, an AI starting
 * at a move by name, and the combo cut short — what each move holds given back, and the ability's own code told.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ComboGraphGameTest {

    private ComboGraphGameTest() {}

    private static final String GRAPH = "estest:combo_graph";
    private static final String COOLDOWN = "estest:combo_cooldown";
    private static final String BUFF = "estest:combo_buff";
    private static final String MOVES_TAG = "estest.combo.moves";
    private static final GameplayTag LIGHT = GameplayTag.of("estest.combo.press.light");
    private static final GameplayTag HEAVY = GameplayTag.of("estest.combo.press.heavy");
    private static final GameplayTag SKILL = GameplayTag.of("estest.combo.press.skill");
    private static final GameplayTag HOT = GameplayTag.of("estest.combo.hot");
    private static final GameplayTag SKILLING = GameplayTag.of("estest.combo.skilling");
    private static final GameplayTag ON_COOLDOWN = GameplayTag.of("estest.combo.cd.skill");
    private static final GameplayTag BUFFED = GameplayTag.of("estest.combo.buffed");
    private static final GameplayTag ALLOWED = GameplayTag.of("estest.combo.allowed");
    /** Eight stamina, paid at once — the ability's own cost, and a move's. */
    private static final String COST = "estest:combo_cost";
    /** The ability's own cooldown, five seconds of {@link #ABILITY_COOLING}. */
    private static final String ABILITY_COOLDOWN = "estest:combo_ability_cooldown";

    private static final GameplayTag ABILITY_COOLING = GameplayTag.of("estest.combo.cd.ability");

    private static Montage montage(String name, float length, NotifyEvent... windows) {
        return ESGameTestHelpers.montageOf(
                name, "swing", length, Montage.defaultSections(), ESGameTestHelpers.noBlend(), true, windows);
    }

    /** A combo window named {@code name} over {@code from}…{@code to}. */
    private static NotifyEvent window(String name, float from, float to) {
        return NotifyEvent.state(1, from, to - from, 0, ComboWindowNotify.named(name));
    }

    /** A Combo Cancel Point at {@code at} — where what follows a move goes on. */
    private static NotifyEvent cancelPoint(float at) {
        return NotifyEvent.instant(3, at, 3, new ComboCancelPointNotify());
    }

    /** A Montage Notify the first light stage casts at 0.3 — what the ability's own code hears. */
    private static final String CAST = "Cast";

    private static final Montage L1 = montage(
            "combo_l1",
            1.0f,
            window("next", 0.4f, 0.9f),
            NotifyEvent.instant(2, 0.3f, 2, new MontageNotify(CAST)),
            cancelPoint(0.6f));
    private static final Montage L2 = montage("combo_l2", 1.0f, window("next", 0.4f, 0.9f), cancelPoint(0.6f));
    private static final Montage L3 = montage("combo_l3", 1.2f, cancelPoint(0.8f));
    private static final Montage HEAVY_M = montage("combo_heavy", 1.0f, cancelPoint(0.5f));
    /** No cancel point: a press during it goes on as it ends. */
    private static final Montage LUNGE_M = montage("combo_lunge", 1.0f);
    /** Two cancel points, by name — one montage two moves play, each going on at its own. */
    private static final Montage TWO_POINTS_M = montage(
            "combo_two_points",
            1.0f,
            NotifyEvent.instant(3, 0.3f, 3, ComboCancelPointNotify.named("early")),
            NotifyEvent.instant(4, 0.7f, 3, ComboCancelPointNotify.named("late")));
    /** No cancel point and no blend out at its end: a play of it runs off its end and stays there. */
    private static final Montage HELD_M = ESGameTestHelpers.montageOf(
            "combo_held", "swing", 1.0f, Montage.defaultSections(), ESGameTestHelpers.noBlend(), false);

    private static final Montage SKILL_M = montage("combo_skill", 1.0f);
    private static final Montage SKILL_HOT_M = montage("combo_skill_hot", 1.0f);
    private static final Montage LONG_M = montage("combo_long", 3.0f, cancelPoint(2.0f));
    /** The two sides' A and B ({@link #netGraph}): A's cancel point late, B's early. */
    private static final Montage A_M = montage("combo_a", 1.0f, cancelPoint(0.8f));

    private static final Montage B_M = montage("combo_b", 1.0f, cancelPoint(0.3f));
    /** A dodge's ability tag, and a swing whose recovery — from its cancel point at 0.6 — lets the dodge cut it. */
    private static final GameplayTag DODGE = GameplayTag.of("estest.combo.dodge");

    private static final Montage RECOVERING_M = montage(
            "combo_recovering",
            1.0f,
            NotifyEvent.state(1, 0.6f, 0.4f, 0, new InterruptWindowNotify(List.of(DODGE.name()))),
            cancelPoint(0.6f));

    /**
     * Light1 → Light2 → Light3 (a finisher), each next inside the last one's "next" window and from its cancel point at
     * 0.6; Heavy1 from the entry; Skill from the entry — hot-blooded, the other skill first.
     */
    private static ComboGraph graph() {
        ComboGraph graph = new ComboGraph();
        ComboMove light1 = graph.addMove(new ComboMove()
                .setName("Light1")
                .setMontage("estest:combo_l1")
                .setMixMode(MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY));
        ComboMove light2 = graph.addMove(new ComboMove().setName("Light2").setMontage("estest:combo_l2"));
        ComboMove light3 = graph.addMove(
                new ComboMove().setName("Light3").setMontage("estest:combo_l3").setFinisher(true));
        ComboMove heavy = graph.addMove(new ComboMove().setName("Heavy1").setMontage("estest:combo_heavy"));
        ComboMove skill = graph.addMove(new ComboMove()
                .setName("Skill")
                .setMontage("estest:combo_skill")
                .setCooldownEffect(COOLDOWN)
                .setStartEffects(List.of(EffectEntry.of(BUFF)))
                .setOwnedTags(GameplayTagContainer.ofNames(List.of(SKILLING.name()))));
        ComboMove skillHot = graph.addMove(new ComboMove().setName("SkillHot").setMontage("estest:combo_skill_hot"));
        // its montage marks no cancel point: a press during it goes on as the montage ends
        ComboMove lunge = graph.addMove(new ComboMove().setName("Lunge").setMontage("estest:combo_lunge"));
        graph.addLink(new ComboLink(lunge.id(), light1.id()).setInput(LIGHT));
        ComboMove held = graph.addMove(new ComboMove().setName("Held").setMontage("estest:combo_held"));
        graph.addLink(new ComboLink(held.id(), light1.id()).setInput(LIGHT));
        // one montage, two moves: each goes on at the cancel point it picks by name
        ComboMove early = graph.addMove(new ComboMove()
                .setName("Early")
                .setMontage("estest:combo_two_points")
                .setCancelPointName("early"));
        ComboMove late = graph.addMove(new ComboMove()
                .setName("Late")
                .setMontage("estest:combo_two_points")
                .setCancelPointName("late"));
        graph.addLink(new ComboLink(early.id(), light1.id()).setInput(LIGHT));
        graph.addLink(new ComboLink(late.id(), light1.id()).setInput(LIGHT));
        // a way on only a body holding a tag may take — what the server decides by its own body's tags
        graph.addLink(new ComboLink(heavy.id(), light3.id())
                .setInput(LIGHT)
                .setRequirements(new GameplayTagRequirements(
                        GameplayTagContainer.ofNames(List.of(ALLOWED.name())), null, null)));
        graph.addLink(new ComboLink(null, light1.id()).setInput(LIGHT));
        graph.addLink(new ComboLink(light1.id(), light2.id()).setInput(LIGHT).setWindow("next"));
        graph.addLink(new ComboLink(light2.id(), light3.id()).setInput(LIGHT).setWindow("next"));
        graph.addLink(new ComboLink(null, heavy.id()).setInput(HEAVY));
        graph.addLink(new ComboLink(null, skillHot.id())
                .setInput(SKILL)
                .setRequirements(
                        new GameplayTagRequirements(GameplayTagContainer.ofNames(List.of(HOT.name())), null, null)));
        graph.addLink(new ComboLink(null, skill.id()).setInput(SKILL));
        return graph;
    }

    private static final ESAssets LIBRARY = ESGameTestHelpers.withComboGraphs(
            ESGameTestHelpers.withEffects(
                    ESGameTestHelpers.clipLibrary(
                            ref -> constX("swing", "spine", 1f, 3f, false), ref -> null, ref -> switch (ref) {
                                case "estest:combo_l1" -> L1;
                                case "estest:combo_l2" -> L2;
                                case "estest:combo_l3" -> L3;
                                case "estest:combo_heavy" -> HEAVY_M;
                                case "estest:combo_lunge" -> LUNGE_M;
                                case "estest:combo_held" -> HELD_M;
                                case "estest:combo_two_points" -> TWO_POINTS_M;
                                case "estest:combo_a" -> A_M;
                                case "estest:combo_b" -> B_M;
                                case "estest:combo_skill" -> SKILL_M;
                                case "estest:combo_skill_hot" -> SKILL_HOT_M;
                                case "estest:combo_long" -> LONG_M;
                                case "estest:combo_recovering" -> RECOVERING_M;
                                default -> null;
                            }),
                    ref -> switch (ref) {
                        case COOLDOWN ->
                            EffectDef.builder(COOLDOWN)
                                    .lasting(2f)
                                    .component(new EffectComponents.GrantTagsToTarget(
                                            GameplayTagContainer.ofNames(List.of(ON_COOLDOWN.name()))))
                                    .build();
                        case BUFF ->
                            EffectDef.builder(BUFF)
                                    .lasting(5f)
                                    .component(new EffectComponents.GrantTagsToTarget(
                                            GameplayTagContainer.ofNames(List.of(BUFFED.name()))))
                                    .build();
                        case COST ->
                            EffectDef.instant(COST, EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, -8f));
                        case ABILITY_COOLDOWN ->
                            EffectDef.builder(ABILITY_COOLDOWN)
                                    .lasting(5f)
                                    .component(new EffectComponents.GrantTagsToTarget(
                                            GameplayTagContainer.ofNames(List.of(ABILITY_COOLING.name()))))
                                    .build();
                        default -> null;
                    }),
            ref -> GRAPH.equals(ref)
                    ? ComboGraphGameTest.GRAPH_ASSET
                    : ComboGraphGameTest.SHARED_GRAPH.equals(ref)
                            ? ComboGraphGameTest.SHARED_GRAPH_ASSET
                            : ComboGraphGameTest.TREE_GRAPH.equals(ref)
                                    ? ComboGraphGameTest.TREE_GRAPH_ASSET
                                    : ComboGraphGameTest.NET_GRAPH.equals(ref)
                                            ? ComboGraphGameTest.NET_GRAPH_ASSET
                                            : ComboGraphGameTest.RECOVERY_GRAPH.equals(ref)
                                                    ? ComboGraphGameTest.RECOVERY_GRAPH_ASSET
                                                    : ComboGraphGameTest.INPUT_GRAPH.equals(ref)
                                                            ? ComboGraphGameTest.INPUT_GRAPH_ASSET
                                                            : ComboGraphGameTest.PAID_GRAPH.equals(ref)
                                                                    ? ComboGraphGameTest.PAID_GRAPH_ASSET
                                                                    : null);

    /** Jab, free, from the light press; Spend, costing {@link #COST}, from Jab's "next" window or the heavy press. */
    private static final String PAID_GRAPH = "estest:combo_graph_paid";

    private static ComboGraph paidGraph() {
        ComboGraph graph = new ComboGraph();
        ComboMove jab = graph.addMove(new ComboMove().setName("Jab").setMontage("estest:combo_l1"));
        ComboMove spend = graph.addMove(
                new ComboMove().setName("Spend").setMontage("estest:combo_l2").setCost(EffectEntry.of(COST)));
        graph.addLink(new ComboLink(null, jab.id()).setInput(LIGHT));
        graph.addLink(new ComboLink(jab.id(), spend.id()).setInput(LIGHT).setWindow("next"));
        graph.addLink(new ComboLink(null, spend.id()).setInput(HEAVY));
        return graph;
    }

    private static final ComboGraph PAID_GRAPH_ASSET = paidGraph();

    /** What each move of the recovery graph holds through its committed part — to its cancel point. */
    private static final GameplayTag SWINGING = GameplayTag.of("estest.combo.swinging");
    /** Swing → Swing again on a light press, each a swing whose recovery the dodge may cut. */
    private static final String RECOVERY_GRAPH = "estest:combo_graph_recovery";

    private static final ComboGraph RECOVERY_GRAPH_ASSET = recoveryGraph();

    private static ComboGraph recoveryGraph() {
        ComboGraph graph = new ComboGraph();
        GameplayTagContainer committed = GameplayTagContainer.ofNames(List.of(SWINGING.name()));
        ComboMove swing = graph.addMove(new ComboMove()
                .setName("Swing")
                .setMontage("estest:combo_recovering")
                .setCommittedTags(committed));
        ComboMove again = graph.addMove(new ComboMove()
                .setName("Again")
                .setMontage("estest:combo_recovering")
                .setCommittedTags(committed));
        graph.addLink(new ComboLink(null, swing.id()).setInput(LIGHT));
        graph.addLink(new ComboLink(swing.id(), again.id()).setInput(LIGHT));
        return graph;
    }

    /**
     * One graph for the library: an asset is shared by every body playing it. Two tests set a move's
     * {@code latePress} on it for their own synchronous run, and put it back.
     */
    private static final ComboGraph GRAPH_ASSET = graph();

    /**
     * One move from the skill press that names no effect of its own: its cooldown is the built-in one, carrying its
     * seconds and tag, and its start effect the shipped super armour, given how long.
     */
    private static final String SHARED_GRAPH = "estest:combo_graph_shared";

    private static final GameplayTag COOLING_SHARED = GameplayTag.of("estest.combo.cd.shared");

    private static ComboGraph sharedGraph() {
        ComboGraph graph = new ComboGraph();
        ComboMove cooled = graph.addMove(new ComboMove()
                .setName("Cooled")
                .setMontage("estest:combo_skill")
                .setCooldownSeconds(1.5f)
                .setCooldownTags(GameplayTagContainer.ofNames(List.of(COOLING_SHARED.name())))
                .setStartEffects(
                        List.of(EffectEntry.of(StandardEffects.SUPER_ARMOR).with(EsGameplayTags.DATA_DURATION, 0.4f))));
        graph.addLink(new ComboLink(null, cooled.id()).setInput(SKILL));
        return graph;
    }

    private static final ComboGraph SHARED_GRAPH_ASSET = sharedGraph();

    private static final String TREE_GRAPH = "estest:combo_graph_tree";
    private static final GameplayTag TAP = GameplayTag.of("estest.combo.tap");
    private static final GameplayTag TAP_LIGHT = GameplayTag.of("estest.combo.tap.light");

    /**
     * Inputs one under another: the entry takes the light tap, Light1's own link the tap above it — so one light tap could
     * be heard at both tags.
     */
    private static ComboGraph treeGraph() {
        ComboGraph graph = new ComboGraph();
        ComboMove light1 = graph.addMove(new ComboMove().setName("Light1").setMontage("estest:combo_l1"));
        ComboMove light2 = graph.addMove(new ComboMove().setName("Light2").setMontage("estest:combo_l2"));
        graph.addLink(new ComboLink(null, light1.id()).setInput(TAP_LIGHT));
        graph.addLink(new ComboLink(light1.id(), light2.id()).setInput(TAP));
        return graph;
    }

    private static final ComboGraph TREE_GRAPH_ASSET = treeGraph();

    private static final String NET_GRAPH = "estest:combo_graph_net";
    private static final GameplayTag IN_A = GameplayTag.of("estest.combo.in_a");

    /**
     * For the two sides: A — its cancel point late, holding a tag while it plays — goes on to B at once, but only for a body
     * holding {@link #ALLOWED}; B to C at once; and Slow, a long move from the heavy press, to B.
     */
    private static ComboGraph netGraph() {
        ComboGraph graph = new ComboGraph();
        ComboMove a = graph.addMove(new ComboMove()
                .setName("A")
                .setMontage("estest:combo_a")
                .setOwnedTags(GameplayTagContainer.ofNames(List.of(IN_A.name()))));
        ComboMove b = graph.addMove(new ComboMove().setName("B").setMontage("estest:combo_b"));
        ComboMove c = graph.addMove(new ComboMove().setName("C").setMontage("estest:combo_l3"));
        ComboMove slow = graph.addMove(new ComboMove().setName("Slow").setMontage("estest:combo_long"));
        graph.addLink(new ComboLink(null, a.id()).setInput(LIGHT));
        graph.addLink(new ComboLink(a.id(), b.id())
                .setInput(LIGHT)
                .setRequirements(new GameplayTagRequirements(
                        GameplayTagContainer.ofNames(List.of(ALLOWED.name())), null, null)));
        graph.addLink(new ComboLink(b.id(), c.id()).setInput(LIGHT));
        graph.addLink(new ComboLink(null, slow.id()).setInput(HEAVY));
        graph.addLink(new ComboLink(slow.id(), b.id()).setInput(LIGHT));
        return graph;
    }

    private static final ComboGraph NET_GRAPH_ASSET = netGraph();

    private static final String INPUT_GRAPH = "estest:combo_graph_input";
    private static final GameplayTag CHARGE_IN = GameplayTag.of("input.estest_combo.charge");
    private static final GameplayTag HOLD_IN = GameplayTag.of("input.estest_combo.hold");
    private static final GameplayTag UP_IN = GameplayTag.of("input.estest_combo.up");

    /**
     * For the input tags: Charge, a long move with no window, let go of — Big if held half a second, else Small, tried in
     * that order and gone on with at once; Hold1 to Hold2 while its key is still down as Hold1's "next" window opens;
     * and Small from nothing as its own key comes up.
     */
    private static ComboGraph inputGraph() {
        ComboGraph graph = new ComboGraph();
        ComboMove charge = graph.addMove(new ComboMove().setName("Charge").setMontage("estest:combo_long"));
        ComboMove big = graph.addMove(new ComboMove().setName("Big").setMontage("estest:combo_heavy"));
        ComboMove small = graph.addMove(new ComboMove().setName("Small").setMontage("estest:combo_l3"));
        ComboMove hold1 = graph.addMove(new ComboMove().setName("Hold1").setMontage("estest:combo_l2"));
        ComboMove hold2 = graph.addMove(new ComboMove().setName("Hold2").setMontage("estest:combo_l3"));
        graph.addLink(new ComboLink(null, charge.id()).setInput(CHARGE_IN));
        graph.addLink(new ComboLink(charge.id(), big.id())
                .setInput(CHARGE_IN)
                .setTiming(ComboTiming.RELEASE)
                .setMinHeldSeconds(0.5f)
                .setImmediate(true));
        graph.addLink(new ComboLink(charge.id(), small.id())
                .setInput(CHARGE_IN)
                .setTiming(ComboTiming.RELEASE)
                .setImmediate(true));
        graph.addLink(new ComboLink(null, hold1.id()).setInput(HOLD_IN));
        graph.addLink(new ComboLink(hold1.id(), hold2.id())
                .setInput(HOLD_IN)
                .setTiming(ComboTiming.HOLD)
                .setWindow("next"));
        graph.addLink(new ComboLink(null, small.id()).setInput(UP_IN).setTiming(ComboTiming.RELEASE));
        return graph;
    }

    private static final ComboGraph INPUT_GRAPH_ASSET = inputGraph();

    /**
     * What the ability's own code heard: "+Move<From" as a move began, "-Move" as it ended, "!" when cut short — and, given
     * a move's name, its own End Ability as that move begins.
     */
    private static final class Heard implements GameplayAbility {
        final List<String> said = new ArrayList<>();
        /** "~Move<From" as a move was starting, and "(playing)" when its montage already played then. */
        final List<String> starting = new ArrayList<>();
        /** "Move:Notify" as a Montage Notify of the move playing fired. */
        final List<String> notified = new ArrayList<>();

        @Nullable
        String endsAt;
        /** A move whose play this code locks the turning of as it starts. */
        @Nullable
        String locks;
        /** A move this code ends the ability at as it hears it starting, before its montage plays. */
        @Nullable
        String endsStarting;
        /** What this code commits itself as it activates: {@code "all"}, {@code "cost"}, {@code "cooldown"} or nothing. */
        String commitsOnActivate = "";
        /**
         * Whether this code calls Commit Ability as the first move starts, ending the ability when it is refused — the
         * way a graph is written to commit.
         */
        boolean commitsAsTheFirstMoveStarts;
        /** What that Commit Ability answered, or null before it was called. */
        @Nullable
        Boolean firstMoveCommit;

        @Override
        public void onActivate(AbilityActivation run) {
            switch (commitsOnActivate) {
                case "all" -> run.commitAbility();
                case "cost" -> run.commitAbilityCost(false);
                case "cooldown" -> run.commitAbilityCooldown(false, false);
                default -> {}
            }
        }

        @Override
        public void onComboMoveNotify(AbilityActivation run, String move, String notify) {
            notified.add(move + ":" + notify);
        }

        @Override
        public void onComboMoveStarting(AbilityActivation run, String move, String from) {
            ComboRun combo = run.combo();
            starting.add("~" + move + "<" + from + (combo != null && combo.play() != null ? " (playing)" : ""));
            if (move.equals(locks)) {
                run.setComboMoveTurn(RootMotionTurn.LOCKED);
            }
            if (move.equals(endsStarting)) {
                run.endAbility();
            }
        }

        @Override
        public void onComboMoveStarted(AbilityActivation run, String move, String from) {
            said.add("+" + move + "<" + from);
            if (commitsAsTheFirstMoveStarts && from.isEmpty()) {
                firstMoveCommit = run.commitAbility();
                if (!firstMoveCommit) {
                    run.endAbility();
                }
            }
            if (move.equals(endsAt)) {
                run.endAbility();
            }
        }

        @Override
        public void onComboMoveEnded(AbilityActivation run, String move, boolean interrupted) {
            said.add("-" + move + (interrupted ? "!" : ""));
        }
    }

    // Defined as each test asks, not in static fields: the Java ability registry is the running game's
    private static AbilityDef moves(Heard heard) {
        return GameplayAbilities.register("estest:combo_moves", settings(GRAPH), () -> heard);
    }

    private static AbilitySettings settings(String graph) {
        return new AbilitySettings(
                        GameplayTagContainer.ofNames(List.of(MOVES_TAG)), null, null, null, null, "", "", null, null)
                .withComboGraph(graph);
    }

    private static AbilitySystemComponent bare() {
        return bare(new AbilitySystemComponent());
    }

    /** A body with twenty stamina, the most it holds. */
    private static AbilitySystemComponent paying() {
        AbilitySystemComponent system = bare(ESGameTestHelpers.withStamina(new AbilitySystemComponent()));
        system.attributes().setBase(AttributeSets.STAMINA, 20f);
        return system;
    }

    private static AbilitySystemComponent bare(AbilitySystemComponent system) {
        ESObject root = new ESObject();
        root.addComponent(system);
        root.addComponent(new AnimationBlueprintComponent());
        PrefabInstance.in(LIBRARY).editor(true).adopt(root);
        return system;
    }

    private static MontagePlayer montagesOf(AbilitySystemComponent system) {
        return system.owner().getComponent(AnimationBlueprintComponent.class).montages();
    }

    private static void advance(AbilitySystemComponent system, float seconds) {
        for (float done = 0f; done < seconds - 1e-4f; done += 0.05f) {
            montagesOf(system).advance(0.05f);
            system.updateTick(0.05f);
        }
    }

    private static void press(AbilitySystemComponent system, GameplayTag input) {
        system.handleGameplayEvent(GameplayEventData.of(input));
    }

    private static final GameplayTagContainer MOVES = GameplayTagContainer.ofNames(List.of(MOVES_TAG));

    private static String playing(AbilitySystemComponent system) {
        return system.getComboMove(MOVES);
    }

    @Nullable
    private static ComboRun combo(AbilitySystemComponent system, int handle) {
        AbilityActivation run = system.activation(handle);
        return run == null ? null : run.combo();
    }

    private static String pending(AbilitySystemComponent system, int handle) {
        ComboRun combo = combo(system, handle);
        ComboMove move = combo == null ? null : combo.pendingMove();
        return move == null ? "" : move.name();
    }

    /**
     * <b>A chain, as a player taps it</b>: the first tap starts it; a tap before the stage's window does nothing — the
     * next stage is not the first one again; a tap inside the window before the cancel point waits for it, and the next
     * stage starts there; the finisher takes no tap, of its own string or another, until it ends; then the ability ends,
     * and a press starts afresh. The ability's own code heard every move begin and end, in order, from the one before.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aChainGoesOnInsideItsWindowsAtItsCancelPoints(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        Heard heard = new Heard();
        int handle = system.grantAbility(moves(heard), 1);
        press(system, LIGHT);
        assertTrue(helper, "⭐ the first tap starts the chain: " + playing(system), "Light1".equals(playing(system)));

        advance(system, 0.2f);
        press(system, LIGHT);
        assertTrue(
                helper,
                "⭐ a tap before the window does nothing — no wait, not the first stage again",
                "Light1".equals(playing(system)) && pending(system, handle).isEmpty());

        advance(system, 0.3f);
        press(system, LIGHT);
        assertTrue(
                helper,
                "⭐ inside the window, before the cancel point: it waits for it — " + pending(system, handle),
                "Light1".equals(playing(system)) && "Light2".equals(pending(system, handle)));
        advance(system, 0.05f);
        assertTrue(helper, "still before the cancel point: still waiting", "Light1".equals(playing(system)));
        advance(system, 0.05f);
        ComboRun combo = combo(system, handle);
        assertTrue(
                helper,
                "⭐ at the cancel point the second stage starts: " + playing(system),
                "Light2".equals(playing(system)) && combo != null && combo.position() < 0.06f);

        advance(system, 0.65f);
        press(system, LIGHT);
        assertTrue(
                helper,
                "⭐ past the cancel point, inside the window: on at once — " + playing(system),
                "Light3".equals(playing(system)));
        press(system, LIGHT);
        press(system, HEAVY);
        assertTrue(
                helper,
                "⭐ the finisher takes no tap, of its string or another",
                "Light3".equals(playing(system)) && pending(system, handle).isEmpty());

        advance(system, 1.3f);
        assertTrue(
                helper,
                "⭐ it played out: the ability ended",
                playing(system).isEmpty()
                        && (system.activation(handle) == null
                                || !system.activation(handle).isActive()));
        assertTrue(
                helper,
                "⭐ the ability's own code heard each move, from the one before: " + heard.said,
                heard.said.equals(
                        List.of("+Light1<", "-Light1", "+Light2<Light1", "-Light2", "+Light3<Light2", "-Light3")));

        press(system, HEAVY);
        assertTrue(helper, "and a press starts afresh: " + playing(system), "Heavy1".equals(playing(system)));
        helper.succeed();
    }

    /**
     * <b>Another string during a swing waits for it and then follows</b> — the playing move has no link for the press,
     * so the entry's is taken at its cancel point; the first press wins, one after it while it waits does nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anotherStringWaitsForTheSwingThenFollows(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        int handle = system.grantAbility(moves(new Heard()), 1);
        press(system, LIGHT);
        advance(system, 0.2f);
        press(system, HEAVY);
        assertTrue(
                helper,
                "⭐ the heavy waits for the light's cancel point",
                "Light1".equals(playing(system)) && "Heavy1".equals(pending(system, handle)));
        advance(system, 0.25f);
        press(system, LIGHT);
        assertTrue(
                helper,
                "⭐ the first press wins: the light in the window while the heavy waits does nothing",
                "Heavy1".equals(pending(system, handle)));
        advance(system, 0.2f);
        assertTrue(
                helper,
                "⭐ at the cancel point the heavy follows: " + playing(system),
                "Heavy1".equals(playing(system)));
        helper.succeed();
    }

    /**
     * <b>A move's own key past its windows does what the move says</b> (doc 57 §11.16): by default nothing, the move
     * plays out; set to the entry, the chain starts over; set to itself, the move starts over — and its own key pressed
     * while it swings, before its cancel point, is nothing whatever it is set to. The modes are set on the shared asset
     * for the test's own synchronous run and put back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMovesOwnKeyPastItsWindowsDoesWhatTheMoveSays(GameTestHelper helper) {
        ComboMove light1 = GRAPH_ASSET.moveNamed("Light1");
        ComboMove heavy1 = GRAPH_ASSET.moveNamed("Heavy1");
        try {
            AbilitySystemComponent plain = bare();
            Heard plainHeard = new Heard();
            int plainHandle = plain.grantAbility(moves(plainHeard), 1);
            press(plain, LIGHT);
            advance(plain, 0.95f);
            press(plain, LIGHT);
            assertTrue(
                    helper,
                    "⭐ by default, after the window closed: nothing — " + plainHeard.said,
                    plainHeard.said.equals(List.of("+Light1<"))
                            && pending(plain, plainHandle).isEmpty());

            light1.setLatePress(ComboLatePress.ENTRY);
            AbilitySystemComponent entry = bare();
            Heard entryHeard = new Heard();
            entry.grantAbility(moves(entryHeard), 1);
            press(entry, LIGHT);
            advance(entry, 0.95f);
            press(entry, LIGHT);
            assertTrue(
                    helper,
                    "⭐ back to the entry: the chain over, at once — " + entryHeard.said,
                    entryHeard.said.equals(List.of("+Light1<", "-Light1", "+Light1<Light1")));

            heavy1.setLatePress(ComboLatePress.SELF);
            AbilitySystemComponent self = bare();
            Heard selfHeard = new Heard();
            int selfHandle = self.grantAbility(moves(selfHeard), 1);
            press(self, HEAVY);
            advance(self, 0.2f);
            press(self, HEAVY);
            assertTrue(
                    helper,
                    "⭐ itself, its own key in the swing: nothing, not queued — " + pending(self, selfHandle),
                    "Heavy1".equals(playing(self)) && pending(self, selfHandle).isEmpty());
            advance(self, 0.4f);
            press(self, HEAVY);
            assertTrue(
                    helper,
                    "⭐ past its cancel point: over again, at once — " + selfHeard.said,
                    selfHeard.said.equals(List.of("+Heavy1<", "-Heavy1", "+Heavy1<Heavy1")));
        } finally {
            light1.setLatePress(ComboLatePress.NOTHING);
            heavy1.setLatePress(ComboLatePress.NOTHING);
        }
        helper.succeed();
    }

    /**
     * <b>Both sides start a move over under one key</b> — the way a move starts itself over is no arrow of the graph's,
     * and the server must know the one the client names: the same id on both.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void bothSidesStartAMoveOverUnderOneKey(GameTestHelper helper) {
        ComboMove heavy1 = GRAPH_ASSET.moveNamed("Heavy1");
        heavy1.setLatePress(ComboLatePress.SELF);
        try {
            AbilityCopies.Link link = linked(helper, 3);
            link.server.grantAbility(GameplayAbilities.register("estest:combo_linked", settings(GRAPH), Heard::new), 1);
            AbilityCopies.tell(link.server, link.client);
            press(link.client, HEAVY);
            advance(link, 0.7f);
            press(link.client, HEAVY);
            int key = lastKeyTold(link);
            assertTrue(
                    helper,
                    "the client started it over at once: " + keyOf(link.client) + " / " + key,
                    "Heavy1".equals(playing(link.client)) && keyOf(link.client) == key);
            advance(link, 0.4f);
            assertTrue(
                    helper,
                    "⭐ and the server under the same key: " + keyOf(link.server) + ", told " + link.toClient,
                    "Heavy1".equals(playing(link.server)) && keyOf(link.server) == key && !refusedAny(link));
        } finally {
            heavy1.setLatePress(ComboLatePress.NOTHING);
        }
        helper.succeed();
    }

    /**
     * <b>Requirements and cooldowns choose the way; a move's cooldown, start effects and held tags go on as it
     * starts</b>: not hot-blooded, the skill press takes its second link; the skill's cooldown goes on and it holds its tag
     * while it plays, given back as it ends; on cooldown nothing starts; hot-blooded, the first link is taken.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void requirementsAndCooldownsChooseTheWay(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        system.grantAbility(moves(new Heard()), 1);
        press(system, SKILL);
        assertTrue(helper, "⭐ not hot-blooded: the plain skill — " + playing(system), "Skill".equals(playing(system)));
        assertTrue(helper, "⭐ it holds its tag while it plays", system.hasTag(SKILLING));
        assertTrue(helper, "⭐ its start effect went on", system.hasTag(BUFFED));
        assertTrue(helper, "⭐ and its cooldown", system.hasTag(ON_COOLDOWN));

        advance(system, 1.15f);
        assertTrue(
                helper,
                "it played out: its tag given back, the cooldown still on",
                playing(system).isEmpty() && !system.hasTag(SKILLING) && system.hasTag(ON_COOLDOWN));
        press(system, SKILL);
        assertTrue(
                helper,
                "⭐ on cooldown: the skill press starts nothing",
                playing(system).isEmpty());

        system.addLooseTag(HOT);
        press(system, SKILL);
        assertTrue(
                helper,
                "⭐ hot-blooded: the first link is taken — " + playing(system),
                "SkillHot".equals(playing(system)));
        helper.succeed();
    }

    /**
     * <b>A move names its cooldown's seconds and tag, and hands its start effects their numbers</b>, as an ability does:
     * with no cooldown effect of its own the built-in one goes on, by the move's own tag for the move's own seconds, and
     * no way leads to it meanwhile; a shipped super armour given 0.4 seconds lasts 0.4, not its own second.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoveHandsItsCooldownAndStartEffectsTheirNumbers(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        system.grantAbility(
                GameplayAbilities.register("estest:combo_shared", settings(SHARED_GRAPH), () -> new Heard()), 1);
        press(system, SKILL);
        assertTrue(helper, "it starts — " + playing(system), "Cooled".equals(playing(system)));
        assertTrue(helper, "⭐ cooling down by its own tag, on the built-in cooldown", system.hasTag(COOLING_SHARED));
        assertTrue(helper, "⭐ its start effect went on", system.hasTag(EsGameplayTags.STATE_SUPER_ARMOR));

        advance(system, 0.5f);
        assertTrue(
                helper,
                "⭐ the super armour lasted the 0.4 seconds it was given, not its own second",
                !system.hasTag(EsGameplayTags.STATE_SUPER_ARMOR));

        advance(system, 0.7f);
        assertTrue(
                helper, "played out, still cooling down", playing(system).isEmpty() && system.hasTag(COOLING_SHARED));
        press(system, SKILL);
        assertTrue(
                helper,
                "⭐ on cooldown: the press starts nothing",
                playing(system).isEmpty());

        advance(system, 0.5f);
        assertTrue(helper, "⭐ the move's own 1.5 seconds over", !system.hasTag(COOLING_SHARED));
        press(system, SKILL);
        assertTrue(helper, "and it starts again — " + playing(system), "Cooled".equals(playing(system)));
        helper.succeed();
    }

    /**
     * <b>A dodge waiting for the recovery goes before the move waiting for the cancel point</b> — the same point: the
     * press waiting for a window has its turn first (doc 57 §4.4), and takes the waiting move back by cancelling the combo.
     * The next move never begins. This side's update ticks its tasks before it retries what waits for a window, so the
     * combo used to go on first and the dodge then waited on the next move's committed part.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aDodgeWaitingForTheRecoveryGoesBeforeTheMoveWaitingForTheCancelPoint(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        Heard heard = new Heard();
        system.grantAbility(
                GameplayAbilities.register("estest:combo_recovery", settings(RECOVERY_GRAPH), () -> heard), 1);
        int dodge = system.grantAbility(
                GameplayAbilities.register(
                        "estest:combo_dodger",
                        new AbilitySettings(
                                        GameplayTagContainer.ofNames(List.of(DODGE.name())),
                                        null,
                                        null,
                                        MOVES,
                                        null,
                                        "",
                                        "",
                                        null,
                                        null)
                                .withBufferSeconds(1f),
                        () -> run -> {}),
                1);
        press(system, LIGHT);
        advance(system, 0.2f);
        press(system, LIGHT);
        assertTrue(
                helper,
                "the next swing waits for the cancel point",
                pendingAny(system).equals("Again"));
        assertTrue(helper, "the dodge pressed in the blow is refused", !system.tryActivateAbility(dodge));
        assertTrue(helper, "and waits for the recovery", system.hasBufferedStart());
        advance(system, 0.5f);
        assertTrue(
                helper,
                "⭐ the dodge went, through the recovery's opening",
                system.activation(dodge) != null && system.activation(dodge).isActive());
        assertTrue(
                helper,
                "⭐ and took the waiting swing back: it never began — " + heard.said,
                heard.said.equals(List.of("+Swing<", "-Swing!"))
                        && playing(system).isEmpty());
        helper.succeed();
    }

    /**
     * <b>A move holds its committed tags from the instant it starts to its cancel point</b> — before its montage has
     * updated once, with no frame between one move's and the next's — <b>and lets go of them there before the move waiting
     * there goes on</b>: what waits on them hears they went while the move before is still the one playing, and goes
     * first. A window on the montage opens only on its first update, and a waiter took that gap and cut the next move on
     * its first frame.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoveHoldsItsCommittedTagsToItsCancelPointAndLetsGoBeforeTheNextGoesOn(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        system.grantAbility(
                GameplayAbilities.register("estest:combo_committed", settings(RECOVERY_GRAPH), Heard::new), 1);
        List<String> told = new ArrayList<>();
        system.addTagListener(
                SWINGING,
                GameplayTagCountContainer.EventType.NEW_OR_REMOVED,
                (tag, now, was) -> told.add((now > 0 ? "+" : "-") + playing(system)));
        press(system, LIGHT);
        assertTrue(helper, "⭐ held at once, before any update", system.hasTag(SWINGING));
        advance(system, 0.2f);
        press(system, LIGHT);
        assertTrue(
                helper,
                "the next waits for the cancel point",
                pendingAny(system).equals("Again"));
        advance(system, 0.5f);
        assertTrue(helper, "on to it", "Again".equals(playing(system)));
        assertTrue(
                helper,
                "⭐ let go of while the first still played, held again by the next at once: " + told,
                told.equals(List.of("+Swing", "-Swing", "+Again")));
        advance(system, 0.55f);
        assertTrue(
                helper,
                "⭐ and the next lets go of them at its own cancel point, nothing waiting there",
                !system.hasTag(SWINGING) && "Again".equals(playing(system)));
        helper.succeed();
    }

    /** The move waiting in whichever combo of {@code system}'s is going, or empty. */
    private static String pendingAny(AbilitySystemComponent system) {
        for (var spec : system.abilities()) {
            ComboRun combo = system.goingCombo(spec);
            if (combo != null && combo.pendingMove() != null) {
                return combo.pendingMove().name();
            }
        }
        return "";
    }

    /**
     * <b>The Ignore Cooldowns cheat covers a move's cooldown</b>, as it covers an ability's: a move started under it puts
     * no cooldown on, and one cooling down already is not passed over — Unreal's {@code CheckCooldown} and
     * {@code CommitAbilityCooldown} asking {@code ShouldIgnoreCooldowns}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theIgnoreCooldownsCheatCoversAMovesCooldown(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        system.grantAbility(moves(new Heard()), 1);
        boolean was = AbilitySystemCheats.ignoreCooldowns;
        try {
            AbilitySystemCheats.ignoreCooldowns = true;
            press(system, SKILL);
            assertTrue(helper, "the skill plays", "Skill".equals(playing(system)));
            assertTrue(helper, "⭐ and puts no cooldown on, the cheat on", !system.hasTag(ON_COOLDOWN));
            advance(system, 1.15f);

            AbilitySystemCheats.ignoreCooldowns = false;
            press(system, SKILL);
            assertTrue(
                    helper,
                    "the cheat off, it cools down",
                    "Skill".equals(playing(system)) && system.hasTag(ON_COOLDOWN));
            advance(system, 1.15f);
            press(system, SKILL);
            assertTrue(
                    helper, "and is passed over while it does", playing(system).isEmpty());

            AbilitySystemCheats.ignoreCooldowns = true;
            press(system, SKILL);
            assertTrue(
                    helper,
                    "⭐ the cheat on again: cooling down, and played all the same — " + playing(system),
                    "Skill".equals(playing(system)) && system.hasTag(ON_COOLDOWN));
        } finally {
            AbilitySystemCheats.ignoreCooldowns = was;
        }
        helper.succeed();
    }

    /**
     * <b>The global ability scale speeds a move's montage up</b>, as it does Play Montage And Wait's: read as the move
     * starts, set and put back inside this one call so no other test runs under it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theGlobalAbilityScaleSpeedsUpAMove(GameTestHelper helper) {
        AbilitySystemComponent plain = bare();
        int plainHandle = plain.grantAbility(moves(new Heard()), 1);
        press(plain, LIGHT);
        AbilityActivation plainRun = plain.activation(plainHandle);
        MontageInstance unscaled = plainRun == null ? null : plainRun.currentMontagePlay();

        AbilitySystemComponent system = bare();
        int handle = system.grantAbility(moves(new Heard()), 1);
        float was = AbilitySystemCheats.globalAbilityScale;
        MontageInstance scaled;
        try {
            AbilitySystemCheats.globalAbilityScale = 2f;
            press(system, LIGHT);
            AbilityActivation run = system.activation(handle);
            scaled = run == null ? null : run.currentMontagePlay();
        } finally {
            AbilitySystemCheats.globalAbilityScale = was;
        }
        assertTrue(
                helper,
                "the first move plays on both",
                "Light1".equals(playing(plain))
                        && "Light1".equals(playing(system))
                        && unscaled != null
                        && scaled != null);
        assertTrue(
                helper,
                "⭐ at twice the rate it plays at unscaled: " + scaled.playRate() + " vs " + unscaled.playRate(),
                Math.abs(scaled.playRate() - 2f * unscaled.playRate()) < 1e-4f);
        helper.succeed();
    }

    /**
     * <b>An AI starts at a move by name, and goes on to another</b> ({@code tryActivateComboAt}): started there when the
     * combo is not going, on to it at once when it is; a move the graph has not got, or one on cooldown, refused.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAiStartsAtAMoveByName(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        Heard heard = new Heard();
        system.grantAbility(moves(heard), 1);
        assertTrue(
                helper,
                "⭐ started at the heavy",
                system.tryActivateComboAt(MOVES, "Heavy1") && "Heavy1".equals(playing(system)));
        advance(system, 0.2f);
        assertTrue(
                helper,
                "⭐ on to the second light at once, the combo going",
                system.tryActivateComboAt(MOVES, "Light2") && "Light2".equals(playing(system)));
        assertTrue(
                helper,
                "a move it has not got is refused",
                !system.tryActivateComboAt(MOVES, "Nope") && "Light2".equals(playing(system)));
        assertTrue(
                helper,
                "the ability's code heard it begin at the heavy and go on: " + heard.said,
                heard.said.equals(List.of("+Heavy1<", "-Heavy1", "+Light2<Heavy1")));

        AbilitySystemComponent cooling = bare();
        cooling.grantAbility(moves(new Heard()), 1);
        assertTrue(helper, "the skill, once", cooling.tryActivateComboAt(MOVES, "Skill"));
        advance(cooling, 1.15f);
        assertTrue(
                helper,
                "⭐ and not again while it cools down",
                !cooling.tryActivateComboAt(MOVES, "Skill") && playing(cooling).isEmpty());
        helper.succeed();
    }

    /**
     * <b>Cut short</b>: an ability that cancels the combo's ends it — what the move held is given back, its own code told
     * the move was cut short, and its montage stopped.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComboCutShortGivesBackWhatItsMoveHeld(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        Heard heard = new Heard();
        system.grantAbility(moves(heard), 1);
        int dodge = system.grantAbility(
                GameplayAbilities.register(
                        "estest:combo_dodge",
                        new AbilitySettings(
                                GameplayTagContainer.ofNames(List.of("estest.combo.dodge")),
                                null,
                                null,
                                GameplayTagContainer.ofNames(List.of(MOVES_TAG)),
                                null,
                                "",
                                "",
                                null,
                                null),
                        () -> run -> {}),
                1);
        press(system, SKILL);
        advance(system, 0.2f);
        assertTrue(
                helper, "the skill plays, holding its tag", "Skill".equals(playing(system)) && system.hasTag(SKILLING));
        assertTrue(helper, "the dodge starts", system.tryActivateAbility(dodge));
        assertTrue(helper, "⭐ the combo is over", playing(system).isEmpty());
        assertTrue(helper, "⭐ its move's tag given back", !system.hasTag(SKILLING));
        assertTrue(
                helper,
                "⭐ the ability's code told the move was cut short: " + heard.said,
                heard.said.equals(List.of("+Skill<", "-Skill!")));
        advance(system, 0.05f);
        assertTrue(helper, "⭐ its montage stopped", !montagesOf(system).isPlaying(SKILL_M));
        helper.succeed();
    }

    /**
     * <b>Cut by another play, the combo is over at once</b> — not when the blend out ends: a press waiting at the cancel
     * point does not go on over what cut it, and the move is told it was cut short.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlayOverTheMoveEndsTheComboAtOnce(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        Heard heard = new Heard();
        int handle = system.grantAbility(moves(heard), 1);
        press(system, LIGHT);
        advance(system, 0.5f);
        press(system, LIGHT);
        assertTrue(helper, "a press waits at the cancel point", "Light2".equals(pending(system, handle)));
        system.playMontage(null, "estest:combo_heavy", 1f, "", 0f);
        advance(system, 0.2f);
        assertTrue(
                helper,
                "⭐ the combo is over — the waiting press did not go on: " + playing(system),
                playing(system).isEmpty());
        assertTrue(helper, "⭐ what cut it plays on", montagesOf(system).isPlaying(HEAVY_M));
        assertTrue(
                helper,
                "⭐ the move was told it was cut short: " + heard.said,
                heard.said.equals(List.of("+Light1<", "-Light1!")));
        helper.succeed();
    }

    /**
     * <b>A montage that marks no cancel point plays out</b>: a press during the move waits for the montage's end and goes
     * on there.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoveWhoseMontageMarksNoCancelPointGoesOnAsItEnds(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        int handle = system.grantAbility(moves(new Heard()), 1);
        assertTrue(helper, "the lunge", system.tryActivateComboAt(MOVES, "Lunge"));
        advance(system, 0.2f);
        press(system, LIGHT);
        assertTrue(helper, "the light waits", "Light1".equals(pending(system, handle)));
        advance(system, 0.7f);
        assertTrue(helper, "still the lunge before its end", "Lunge".equals(playing(system)));
        advance(system, 0.25f);
        assertTrue(
                helper,
                "⭐ the lunge ended and the light went on: " + playing(system),
                "Light1".equals(playing(system)));
        helper.succeed();
    }

    /**
     * <b>Two moves playing one montage go on at their own cancel points</b> — the marker each picks by name: pressed at
     * the same point of the same montage, the one whose point is behind it goes on at once, the other waits for its own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoMovesOnOneMontageGoOnAtTheirOwnCancelPoints(GameTestHelper helper) {
        AbilitySystemComponent early = bare();
        early.grantAbility(moves(new Heard()), 1);
        assertTrue(helper, "the early one", early.tryActivateComboAt(MOVES, "Early"));
        advance(early, 0.5f);
        press(early, LIGHT);
        assertTrue(helper, "⭐ past its point at 0.3: on at once — " + playing(early), "Light1".equals(playing(early)));

        AbilitySystemComponent late = bare();
        int handle = late.grantAbility(moves(new Heard()), 1);
        assertTrue(helper, "the late one", late.tryActivateComboAt(MOVES, "Late"));
        advance(late, 0.5f);
        press(late, LIGHT);
        assertTrue(
                helper,
                "⭐ short of its point at 0.7: it waits — " + playing(late) + ", waiting " + pending(late, handle),
                "Late".equals(playing(late)) && "Light1".equals(pending(late, handle)));
        advance(late, 0.25f);
        assertTrue(helper, "and goes on there: " + playing(late), "Light1".equals(playing(late)));
        helper.succeed();
    }

    /**
     * <b>A play held at its end takes a press at once</b> — its montage marks no cancel point and does not blend out:
     * the play runs off its end and parks just inside it, for good. The end it waits for has to be one it reaches; a
     * press there used to wait for ever, and every press after it was refused.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPlayHeldAtItsEndTakesAPressAtOnce(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        int handle = system.grantAbility(moves(new Heard()), 1);
        assertTrue(helper, "the held move", system.tryActivateComboAt(MOVES, "Held"));
        advance(system, 1.3f);
        ComboRun combo = combo(system, handle);
        assertTrue(
                helper,
                "it ran off its end and stays there, still the move: " + playing(system) + " at "
                        + (combo == null ? -1 : combo.position()),
                "Held".equals(playing(system))
                        && combo != null
                        && combo.play() != null
                        && !combo.play().isPlaying());
        press(system, LIGHT);
        assertTrue(
                helper,
                "⭐ the press goes on at once: " + playing(system) + ", waiting " + pending(system, handle),
                "Light1".equals(playing(system)) && pending(system, handle).isEmpty());
        helper.succeed();
    }

    /**
     * <b>One press is one press</b>, with inputs one under another: a light tap starts the chain at its own tag and is not
     * also taken by the first move's link on the tag above it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPressIsTakenOnceUpItsTags(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        int handle = system.grantAbility(
                GameplayAbilities.register("estest:combo_tree", settings(TREE_GRAPH), Heard::new), 1);
        press(system, TAP_LIGHT);
        assertTrue(
                helper,
                "⭐ the tap started the chain, and only that: " + playing(system) + " / " + pending(system, handle),
                "Light1".equals(playing(system)) && pending(system, handle).isEmpty());
        press(system, TAP_LIGHT);
        assertTrue(
                helper,
                "a second tap goes on along the link on the tag above it, at the cancel point: "
                        + pending(system, handle),
                "Light2".equals(pending(system, handle)));
        helper.succeed();
    }

    /**
     * <b>The ability ended from inside a move's start</b> (its own code's End Ability): the move is told once, what it
     * holds is given back, its montage stopped — none of it left behind.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEndFromInsideAMovesStartLeavesNothingBehind(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        Heard heard = new Heard();
        heard.endsAt = "Skill";
        system.grantAbility(moves(heard), 1);
        press(system, SKILL);
        assertTrue(helper, "⭐ the combo is over", playing(system).isEmpty());
        assertTrue(helper, "⭐ the move's tag given back", !system.hasTag(SKILLING));
        assertTrue(helper, "⭐ told once each way: " + heard.said, heard.said.equals(List.of("+Skill<", "-Skill!")));
        advance(system, 0.05f);
        assertTrue(helper, "⭐ its montage stopped", !montagesOf(system).isPlaying(SKILL_M));
        helper.succeed();
    }

    /**
     * <b>The ability's code hears a move starting before its montage plays, and may lock its play's turning</b>: each
     * move's play takes its own mix and turn; the code locks the second's as it starts — what an aimed move does — and
     * outside that moment it is not heard.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoveStartingIsHeardBeforeItPlaysAndItsTurnMayBeLocked(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        Heard heard = new Heard();
        heard.locks = "Light2";
        int handle = system.grantAbility(moves(heard), 1);
        press(system, LIGHT);
        ComboRun combo = combo(system, handle);
        assertTrue(
                helper,
                "the first move plays with its own mix and turn: "
                        + (combo == null || combo.play() == null
                                ? null
                                : combo.play().rootMotionMix()),
                combo != null
                        && combo.play() != null
                        && combo.play()
                                .rootMotionMix()
                                .equals(new RootMotionMix(
                                        MoveMixMode.OVERRIDE_EXCEPT_VERTICAL_VELOCITY, RootMotionTurn.MOVER_SETTING)));
        assertTrue(
                helper,
                "⭐ outside a move starting, the turn is not the code's to set",
                !system.activation(handle).setComboMoveTurn(RootMotionTurn.LOCKED));
        advance(system, 0.7f);
        press(system, LIGHT);
        assertTrue(helper, "on to the second", "Light2".equals(playing(system)));
        assertTrue(
                helper,
                "⭐ its play locked by the code as it started: " + combo.play().rootMotionMix(),
                combo.play()
                        .rootMotionMix()
                        .equals(new RootMotionMix(MoveMixMode.OVERRIDE_ALL, RootMotionTurn.LOCKED)));
        assertTrue(
                helper,
                "⭐ heard starting, each before its montage played, the one before ended by then: " + heard.starting
                        + " / " + heard.said,
                heard.starting.equals(List.of("~Light1<", "~Light2<Light1"))
                        && heard.said.equals(List.of("+Light1<", "-Light1", "+Light2<Light1")));
        helper.succeed();
    }

    /**
     * <b>Ended as the next move is starting, before it plays</b> — the ability's code giving up on it (a "nothing to aim
     * at, don't"): the last move's montage, still the body's, stops with the ability rather than playing on with no
     * ability — its blows landing for nobody.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEndAsTheNextMoveStartsStopsTheLastMovesMontage(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        Heard heard = new Heard();
        heard.endsStarting = "Light2";
        system.grantAbility(moves(heard), 1);
        press(system, LIGHT);
        advance(system, 0.7f);
        press(system, LIGHT);
        assertTrue(
                helper,
                "the combo is over: " + heard.said,
                playing(system).isEmpty() && heard.said.equals(List.of("+Light1<", "-Light1")));
        assertTrue(helper, "and the second never played", !montagesOf(system).isPlaying(L2));
        advance(system, 0.05f);
        assertTrue(
                helper,
                "⭐ the first's montage stopped with it",
                !montagesOf(system).isPlaying(L1));
        helper.succeed();
    }

    /** <b>A Montage Notify of the move playing</b> reaches the ability's own code, with the move — once. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMovesMontageNotifyReachesTheAbilitysCode(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        Heard heard = new Heard();
        system.grantAbility(moves(heard), 1);
        press(system, LIGHT);
        animate(system, 0.2f);
        assertTrue(helper, "not before it fires: " + heard.notified, heard.notified.isEmpty());
        animate(system, 0.2f);
        assertTrue(
                helper,
                "⭐ heard as it fired, with the move: " + heard.notified,
                heard.notified.equals(List.of("Light1:" + CAST)));
        animate(system, 1.0f);
        assertTrue(helper, "and only once: " + heard.notified, heard.notified.size() == 1);
        helper.succeed();
    }

    /** On by {@code seconds} through the blueprint component's own advance — the one that fires the montages' notifies. */
    private static void animate(AbilitySystemComponent system, float seconds) {
        AnimationBlueprintComponent animation = system.owner().getComponent(AnimationBlueprintComponent.class);
        for (float done = 0f; done < seconds - 1e-4f; done += 0.05f) {
            animation.advance(0.05f);
            system.updateTick(0.05f);
        }
    }

    /**
     * <b>A body with two combos</b>: Try Activate Combo At goes to the one whose graph has the move — not the first one
     * it finds that has the tags; and with no tags, to any combo of the body's whose graph has it, as Get Combo Move reads
     * any.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAiStartAtAMoveFindsTheComboWhoseGraphHasIt(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        system.grantAbility(GameplayAbilities.register("estest:combo_other", settings(TREE_GRAPH), Heard::new), 1);
        system.grantAbility(moves(new Heard()), 1);
        assertTrue(
                helper,
                "⭐ the heavy, from the second combo: " + playing(system),
                system.tryActivateComboAt(MOVES, "Heavy1") && "Heavy1".equals(playing(system)));
        assertTrue(helper, "a move neither has is refused", !system.tryActivateComboAt(MOVES, "Nope"));
        system.cancelAbilities(MOVES, null, null);
        assertTrue(helper, "the combo over", playing(system).isEmpty());
        assertTrue(
                helper,
                "⭐ with no tags, the combo whose graph has it: " + system.getComboMove(null),
                system.tryActivateComboAt(null, "Heavy1") && "Heavy1".equals(system.getComboMove(null)));
        assertTrue(
                helper,
                "and none for a move no graph has",
                !system.tryActivateComboAt(new GameplayTagContainer(), "Nope"));
        helper.succeed();
    }

    // ---- a player's combo, on both sides (doc 57 §11.5) ----

    private static <T extends AbilitySystemComponent> T placed(T system) {
        ESObject root = new ESObject();
        root.addComponent(system);
        root.addComponent(new AnimationBlueprintComponent());
        PrefabInstance.in(LIBRARY).editor(true).adopt(root);
        return system;
    }

    /**
     * A player's client and the server's copy, each in a tree of its own, the wire taking {@code delayTicks} — each reading
     * what crosses it in {@code helper}'s world: the press that starts an ability goes to the server as its event.
     */
    private static AbilityCopies.Link linked(GameTestHelper helper, int delayTicks) {
        AbilityCopies.Link link = new AbilityCopies.Link(delayTicks);
        placed(link.client).readingIn(helper.getLevel());
        placed(link.server).readingIn(helper.getLevel());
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

    @Nullable
    private static ComboRun comboOn(AbilitySystemComponent system) {
        for (var spec : system.abilities()) {
            ComboRun going = system.goingCombo(spec);
            if (going != null) {
                return going;
            }
        }
        return null;
    }

    private static int keyOf(AbilitySystemComponent system) {
        ComboRun combo = comboOn(system);
        return combo == null || combo.play() == null ? 0 : combo.play().predictionKey();
    }

    /** The key of the last press the client told the server of, or 0. */
    private static int lastKeyTold(AbilityCopies.Link link) {
        for (int i = link.toServer.size() - 1; i >= 0; i--) {
            String said = link.toServer.get(i);
            if (said.startsWith("combo ")) {
                return Integer.parseInt(said.substring("combo ".length()));
            }
        }
        return 0;
    }

    private static int netCombo(AbilityCopies.Link link) {
        return link.server.grantAbility(
                GameplayAbilities.register("estest:combo_net", settings(NET_GRAPH), Heard::new), 1);
    }

    private static boolean refusedAny(AbilityCopies.Link link) {
        return link.toClient.stream().anyMatch(said -> said.startsWith("combo_rejected") || said.startsWith("failed"));
    }

    /**
     * <b>Both sides, joined by a wire with a delay</b>: the player taps the next stage inside its window before the
     * cancel point; the client tells the server at once, and each side starts the next stage as its own play reaches the
     * cancel point — the server's behind — under one key, acknowledged by the server. Nobody is refused.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void bothSidesGoOnAtTheirOwnCancelPointUnderOneKey(GameTestHelper helper) {
        AbilityCopies.Link link = linked(helper, 3);
        link.server.grantAbility(GameplayAbilities.register("estest:combo_linked", settings(GRAPH), Heard::new), 1);
        AbilityCopies.tell(link.server, link.client);
        press(link.client, LIGHT);
        assertTrue(helper, "the first stage, on the client at once", "Light1".equals(playing(link.client)));
        advance(link, 0.5f);
        int granted = link.server.abilities().getFirst().handle();
        assertTrue(
                helper,
                "and on the server, behind — told " + link.toClient + ", running "
                        + link.server.activations(granted) + ", why not " + link.server.whyNotActivate(granted)
                        + ", client runs " + link.client.activations(granted),
                "Light1".equals(playing(link.server)));
        press(link.client, LIGHT);
        int key = lastKeyTold(link);
        assertTrue(
                helper,
                "⭐ the server told of the press at once, under a key of the client's: " + link.toServer,
                key > 0);
        advance(link, 0.1f);
        assertTrue(helper, "the client's second stage at its cancel point", "Light2".equals(playing(link.client)));
        advance(link, 0.3f);
        assertTrue(
                helper,
                "⭐ and the server's at its own: " + playing(link.server),
                "Light2".equals(playing(link.server)));
        assertTrue(
                helper,
                "⭐ both filed under the client's key: " + keyOf(link.client) + " / " + keyOf(link.server),
                keyOf(link.client) == key && keyOf(link.server) == key);
        assertTrue(helper, "⭐ acknowledged by the server", link.server.isAcknowledged(key));
        assertTrue(helper, "nobody refused: " + link.toClient, !refusedAny(link));
        helper.succeed();
    }

    /**
     * A player's combo started by an input tag and gone on by its release: the client starts it and lets go, and the
     * server, told the start and then the release, takes the same entry link and the same release link.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReleaseTheClientTakesTheServerTakesToo(GameTestHelper helper) {
        AbilityCopies.Link link = linked(helper, 3);
        link.server.grantAbility(AbilitySpec.Grant.of(inputMoves(new Heard()))
                .withDynamicSpecSourceTags(GameplayTagContainer.of(CHARGE_IN)));
        AbilityCopies.tell(link.server, link.client);
        link.client.abilityInputTagPressed(CHARGE_IN);
        assertTrue(helper, "started on the client by the tag", "Charge".equals(playing(link.client)));
        advance(link, 0.3f);
        assertTrue(helper, "and on the server: " + link.toClient, "Charge".equals(playing(link.server)));
        link.client.abilityInputTagReleased(CHARGE_IN);
        assertTrue(helper, "let go: the client's release link", "Small".equals(playing(link.client)));
        advance(link, 0.3f);
        assertTrue(
                helper,
                "⭐ the server told it as a release, not a press: " + playing(link.server) + ", told " + link.toServer,
                "Small".equals(playing(link.server)));
        assertTrue(helper, "nobody refused: " + link.toClient, !refusedAny(link));
        helper.succeed();
    }

    /** What a combo is pressed with crosses as it was: its tag, its timing, its hold and how its tag is matched. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComboPressCrossesTheWireWhole(GameTestHelper helper) {
        for (ComboPress sent : List.of(
                ComboPress.press(CHARGE_IN),
                ComboPress.inputPressed(CHARGE_IN),
                ComboPress.release(CHARGE_IN, 0.75f),
                ComboPress.held(HOLD_IN))) {
            Object read = NetObjects.read(NetObjects.write(sent), helper.getLevel());
            assertTrue(helper, "⭐ " + sent + " read back as " + read, sent.equals(read));
        }
        helper.succeed();
    }

    /**
     * A combo the server starts goes on by the server's word alone: the copy its player's client runs takes no press of
     * its own — it would go on where the server never hears of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aServerStartedCombosClientCopyTakesNoPress(GameTestHelper helper) {
        AbilityCopies.Link link = linked(helper, 3);
        link.server.grantAbility(
                GameplayAbilities.register(
                        "estest:combo_server_initiated",
                        settings(GRAPH)
                                .withNet(AbilityNetSettings.DEFAULT.withExecutionPolicy(
                                        NetExecutionPolicy.SERVER_INITIATED)),
                        Heard::new),
                1);
        AbilityCopies.tell(link.server, link.client);
        press(link.server, LIGHT);
        advance(link, 0.5f);
        ComboRun copy = comboOn(link.client);
        assertTrue(
                helper,
                "running on both: " + playing(link.server) + " / " + playing(link.client),
                "Light1".equals(playing(link.server)) && copy != null);
        assertTrue(helper, "⭐ the client's copy takes no press", !copy.press(ComboPress.press(LIGHT)));
        assertTrue(helper, "the server's does", comboOn(link.server).press(ComboPress.press(LIGHT)));
        helper.succeed();
    }

    /**
     * <b>A press the server will not go on with is taken back</b>: the client holds the tag a way on needs and goes on
     * at once; the server's body does not — it refuses the key, and the client's predicted move stops, ending its combo.
     * The server never plays it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPressTheServerRefusesIsTakenBack(GameTestHelper helper) {
        AbilityCopies.Link link = linked(helper, 3);
        link.server.grantAbility(GameplayAbilities.register("estest:combo_linked", settings(GRAPH), Heard::new), 1);
        AbilityCopies.tell(link.server, link.client);
        link.client.addLooseTag(ALLOWED);
        press(link.client, HEAVY);
        advance(link, 0.6f);
        assertTrue(
                helper,
                "the heavy on both",
                "Heavy1".equals(playing(link.client)) && "Heavy1".equals(playing(link.server)));
        press(link.client, LIGHT);
        int key = lastKeyTold(link);
        assertTrue(helper, "the client went on at once, holding the tag", "Light3".equals(playing(link.client)));
        advance(link, 0.4f);
        assertTrue(
                helper,
                "⭐ the server refused the key: " + link.toClient,
                link.toClient.contains("combo_rejected " + key));
        assertTrue(
                helper,
                "⭐ the client took its move back — its combo over",
                !"Light3".equals(playing(link.client))
                        && !montagesOf(link.client).isPlaying(L3));
        assertTrue(
                helper,
                "⭐ and the server never played it",
                !montagesOf(link.server).isPlaying(L3));
        helper.succeed();
    }

    /**
     * <b>The server holds a press made ahead of its play</b>: the wire got faster after the attack began, so a press the
     * client went on with at once, past the cancel point, reaches the server while its own play is well short of where
     * the press was made — it is held, not refused, and goes on as the server's play gets within the slack of it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theServerHoldsAPressMadeAheadOfItsPlay(GameTestHelper helper) {
        AbilityCopies.Link link = linked(helper, 10);
        link.server.grantAbility(GameplayAbilities.register("estest:combo_linked", settings(GRAPH), Heard::new), 1);
        AbilityCopies.tell(link.server, link.client);
        press(link.client, LIGHT);
        // the start went slow; from here the wire is fast — the server's answer and the next press with it (one wire,
        // in the order sent: a press sent behind a slow answer would arrive no sooner)
        link.delay(1);
        advance(link, 0.7f);
        press(link.client, LIGHT);
        int key = lastKeyTold(link);
        assertTrue(helper, "the client went on at once, past its cancel point", "Light2".equals(playing(link.client)));
        // a tick: the press arrives, the server's play a little way into the move — short of the press and its slack
        advance(link, 0.05f);
        ComboRun server = comboOn(link.server);
        assertTrue(
                helper,
                "⭐ arrived early: held, unanswered — at " + (server == null ? -1 : server.position())
                        + ", held " + (server == null ? -1 : server.clientPressesHeld()) + ", told " + link.toClient
                        + ", sent " + link.toServer,
                server != null
                        && server.clientPressesHeld() == 1
                        && "Light1".equals(playing(link.server))
                        && !refusedAny(link));
        advance(link, 0.5f);
        assertTrue(
                helper,
                "⭐ gone on with as the server got there: " + playing(link.server),
                "Light2".equals(playing(link.server)) && keyOf(link.server) == key);
        assertTrue(helper, "nobody refused: " + link.toClient, !refusedAny(link));
        helper.succeed();
    }

    /**
     * <b>A move the client began after waiting begins on the server as it hears</b>: the server is well behind; the press
     * made before the cancel point waits on both sides, and the client tells the server as its own play reaches the point
     * and the move begins — the server begins it then, not at its own cancel point, so what the client sends next finds
     * it in that move.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoveTheClientBeganAfterWaitingBeginsOnTheServerAsItHears(GameTestHelper helper) {
        AbilityCopies.Link link = linked(helper, 10);
        link.server.grantAbility(GameplayAbilities.register("estest:combo_linked", settings(GRAPH), Heard::new), 1);
        AbilityCopies.tell(link.server, link.client);
        press(link.client, LIGHT);
        link.delay(1);
        advance(link, 0.5f);
        press(link.client, LIGHT);
        int key = lastKeyTold(link);
        ComboRun client = comboOn(link.client);
        assertTrue(
                helper,
                "the press waits for the client's cancel point",
                client != null
                        && client.pendingMove() != null
                        && "Light2".equals(client.pendingMove().name()));
        advance(link, 0.25f);
        assertTrue(
                helper,
                "⭐ the client told the server the move began: " + link.toServer,
                link.toServer.contains("went_on " + key));
        ComboRun server = comboOn(link.server);
        assertTrue(
                helper,
                "⭐ and the server began it, its own play of the first far short of the cancel point: "
                        + playing(link.server) + " at " + (server == null ? -1 : server.position()),
                "Light2".equals(playing(link.server)) && keyOf(link.server) == key);
        assertTrue(helper, "nobody refused: " + link.toClient, !refusedAny(link));
        helper.succeed();
    }

    /**
     * <b>A refused move takes back the moves predicted after it</b>: the client may go on from A and the server's body
     * may not; the client goes on to B, and from B to C, before the refusal of B arrives — both are refused, and the
     * refusal of B ends the client's combo there, C's play with it. The server never left A.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRefusedMoveTakesBackTheMovesPredictedAfterIt(GameTestHelper helper) {
        AbilityCopies.Link link = linked(helper, 10);
        netCombo(link);
        AbilityCopies.tell(link.server, link.client);
        link.client.addLooseTag(ALLOWED);
        press(link.client, LIGHT);
        advance(link, 0.85f);
        press(link.client, LIGHT);
        int b = lastKeyTold(link);
        advance(link, 0.4f);
        press(link.client, LIGHT);
        int c = lastKeyTold(link);
        assertTrue(
                helper,
                "the client in C, the refusal of B not back yet: " + playing(link.client),
                "C".equals(playing(link.client)));
        advance(link, 1.0f);
        assertTrue(
                helper,
                "⭐ both refused: " + link.toClient,
                link.toClient.contains("combo_rejected " + b) && link.toClient.contains("combo_rejected " + c));
        assertTrue(
                helper,
                "⭐ the client's combo over, C's play with it: " + playing(link.client),
                playing(link.client).isEmpty()
                        && !montagesOf(link.client).isPlaying(B_M)
                        && !montagesOf(link.client).isPlaying(L3));
        assertTrue(
                helper,
                "⭐ the server never played B or C",
                !montagesOf(link.server).isPlaying(B_M)
                        && !montagesOf(link.server).isPlaying(L3));
        helper.succeed();
    }

    /**
     * <b>A waiting press the server refuses is let go</b>: pressed before A's cancel point, it waits on the client; the
     * refusal arrives before the point — the press is let go, A plays on, and nothing begins at the point.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitingPressTheServerRefusesIsLetGo(GameTestHelper helper) {
        AbilityCopies.Link link = linked(helper, 2);
        netCombo(link);
        AbilityCopies.tell(link.server, link.client);
        link.client.addLooseTag(ALLOWED);
        press(link.client, LIGHT);
        advance(link, 0.3f);
        press(link.client, LIGHT);
        int key = lastKeyTold(link);
        ComboRun client = comboOn(link.client);
        assertTrue(helper, "the press waits", client != null && client.pendingMove() != null);
        advance(link, 0.3f);
        assertTrue(helper, "⭐ refused: " + link.toClient, link.toClient.contains("combo_rejected " + key));
        assertTrue(
                helper,
                "⭐ let go — A plays on, its combo going",
                client.pendingMove() == null && client.isGoing() && "A".equals(playing(link.client)));
        // to 0.9: past the cancel point (0.8), short of A's end (1.0)
        advance(link, 0.3f);
        assertTrue(
                helper,
                "⭐ and nothing began at the cancel point: " + playing(link.client),
                "A".equals(playing(link.client)) && !montagesOf(link.client).isPlaying(B_M));
        helper.succeed();
    }

    /**
     * <b>An ability the client starts after a press finds the server in the move it went on to</b>: the client goes on
     * from A at once — the server, behind, holds the press — and then starts one A's tag blocks. Its request arrives
     * behind the press; the server catches up with the press first, so the request is asked in B, and the ability starts
     * on both sides.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityStartedAfterAPressFindsTheServerInTheNextMove(GameTestHelper helper) {
        AbilityCopies.Link link = linked(helper, 10);
        netCombo(link);
        AbilitySettings dodging = new AbilitySettings(
                GameplayTagContainer.ofNames(List.of("estest.combo.dodge")),
                new GameplayTagRequirements(
                        GameplayTagContainer.ofNames(List.of()),
                        GameplayTagContainer.ofNames(List.of(IN_A.name())),
                        null),
                null,
                null,
                null,
                "",
                "",
                null,
                null);
        int dodge = link.server.grantAbility(GameplayAbilities.register("estest:combo_dodge", dodging, Heard::new), 1);
        AbilityCopies.tell(link.server, link.client);
        link.client.addLooseTag(ALLOWED);
        link.server.addLooseTag(ALLOWED);
        press(link.client, LIGHT);
        link.delay(1);
        advance(link, 0.85f);
        press(link.client, LIGHT);
        int key = lastKeyTold(link);
        assertTrue(
                helper,
                "the client in B, A's tag given back",
                "B".equals(playing(link.client)) && !link.client.hasTag(IN_A));
        assertTrue(helper, "the dodge starts on the client", link.client.tryActivateAbility(dodge));
        advance(link, 0.05f);
        assertTrue(
                helper,
                "⭐ the server caught up with the press: " + playing(link.server),
                "B".equals(playing(link.server)) && keyOf(link.server) == key);
        assertTrue(
                helper,
                "⭐ and started the dodge there — not refused by A's tag: " + link.toClient,
                !link.server.activations(dodge).isEmpty() && !refusedAny(link));
        helper.succeed();
    }

    /**
     * <b>A press held past the patience is refused</b>: the server is far behind — a long move's press, made past its
     * cancel point, would be held longer than {@link ComboRun#CLIENT_PRESS_PATIENCE_SECONDS} before the server's play got
     * near it; it is refused then, and the client's combo ends.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPressHeldPastThePatienceIsRefused(GameTestHelper helper) {
        AbilityCopies.Link link = linked(helper, 34);
        netCombo(link);
        AbilityCopies.tell(link.server, link.client);
        press(link.client, HEAVY);
        link.delay(1);
        advance(link, 2.05f);
        press(link.client, LIGHT);
        int key = lastKeyTold(link);
        assertTrue(helper, "the client went on at once", "B".equals(playing(link.client)));
        advance(link, 0.1f);
        ComboRun server = comboOn(link.server);
        assertTrue(helper, "held", server != null && server.clientPressesHeld() == 1 && !refusedAny(link));
        advance(link, 0.5f);
        assertTrue(helper, "still held at half the patience", server.clientPressesHeld() == 1 && !refusedAny(link));
        advance(link, 0.6f);
        assertTrue(
                helper,
                "⭐ refused once the patience ran out, the server's play still short of the press: " + link.toClient
                        + ", server at " + server.position(),
                link.toClient.contains("combo_rejected " + key) && server.position() + 0.25f < 2.05f);
        advance(link, 0.1f);
        assertTrue(
                helper,
                "⭐ the client's combo over: " + playing(link.client),
                playing(link.client).isEmpty());
        helper.succeed();
    }

    /** <b>A combo the server ends refuses the presses it holds</b> — the client takes back what it predicted under them. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComboTheServerEndsRefusesThePressesItHolds(GameTestHelper helper) {
        AbilityCopies.Link link = linked(helper, 34);
        netCombo(link);
        AbilityCopies.tell(link.server, link.client);
        press(link.client, HEAVY);
        link.delay(1);
        advance(link, 2.05f);
        press(link.client, LIGHT);
        int key = lastKeyTold(link);
        advance(link, 0.1f);
        ComboRun server = comboOn(link.server);
        assertTrue(helper, "held", server != null && server.clientPressesHeld() == 1);
        link.server.cancelAbilities(MOVES, null, null);
        assertTrue(
                helper,
                "⭐ refused as the server's combo ended: " + link.toClient,
                link.toClient.contains("combo_rejected " + key) && !server.isGoing());
        helper.succeed();
    }

    /**
     * <b>A press arriving just after the server's play ended is still taken</b>: the wire slowed as the client pressed
     * near the end of A — the press reaches the server after its own play of A has played out, and the server, waiting a
     * moment for such a press, goes on with it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPressJustAfterTheServersPlayEndedIsStillTaken(GameTestHelper helper) {
        AbilityCopies.Link link = linked(helper, 1);
        netCombo(link);
        AbilityCopies.tell(link.server, link.client);
        link.client.addLooseTag(ALLOWED);
        link.server.addLooseTag(ALLOWED);
        press(link.client, LIGHT);
        advance(link, 0.95f);
        link.delay(4);
        press(link.client, LIGHT);
        int key = lastKeyTold(link);
        advance(link, 0.1f);
        ComboRun server = comboOn(link.server);
        assertTrue(
                helper,
                "the server's A played out, the press not yet there: " + (server == null ? null : server.debugString()),
                server != null && !montagesOf(link.server).isPlaying(A_M) && server.clientPressesHeld() == 0);
        advance(link, 0.15f);
        assertTrue(
                helper,
                "⭐ gone on with all the same: " + playing(link.server) + ", told " + link.toClient,
                "B".equals(playing(link.server)) && keyOf(link.server) == key && !refusedAny(link));
        helper.succeed();
    }

    /**
     * <b>A press made in a move the server is not in yet waits for it</b>: the player taps the second and the third stage
     * fast; the third is made in the second, which the server, behind, has still to go on to — it holds the press until it
     * has, and both end in the third stage under its key.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPressMadeInAMoveTheServerIsNotInYetWaitsForIt(GameTestHelper helper) {
        AbilityCopies.Link link = linked(helper, 6);
        link.server.grantAbility(GameplayAbilities.register("estest:combo_linked", settings(GRAPH), Heard::new), 1);
        AbilityCopies.tell(link.server, link.client);
        press(link.client, LIGHT);
        advance(link, 0.5f);
        press(link.client, LIGHT);
        advance(link, 0.6f);
        assertTrue(helper, "the client in the second stage, inside its window", "Light2".equals(playing(link.client)));
        press(link.client, LIGHT);
        int third = lastKeyTold(link);
        advance(link, 1.0f);
        assertTrue(
                helper,
                "⭐ both in the third stage: " + playing(link.client) + " / " + playing(link.server),
                "Light3".equals(playing(link.client)) && "Light3".equals(playing(link.server)));
        assertTrue(helper, "⭐ under its key on both", keyOf(link.client) == third && keyOf(link.server) == third);
        assertTrue(helper, "nobody refused: " + link.toClient, !refusedAny(link));
        helper.succeed();
    }

    /** <b>An ability instanced per actor</b> plays its combo, and the next one after it ends, on its one instance. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPerActorAbilityPlaysItsComboEachTime(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        Heard heard = new Heard();
        AbilitySettings perActor = settings(GRAPH)
                .withNet(AbilitySettings.NONE.net().withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR));
        system.grantAbility(GameplayAbilities.register("estest:combo_per_actor", perActor, () -> heard), 1);
        press(system, LIGHT);
        advance(system, 0.7f);
        press(system, LIGHT);
        assertTrue(helper, "⭐ on to the second light: " + playing(system), "Light2".equals(playing(system)));
        advance(system, 1.2f);
        assertTrue(helper, "it played out", playing(system).isEmpty());
        press(system, HEAVY);
        assertTrue(
                helper,
                "⭐ and the next combo on the same instance: " + playing(system),
                "Heavy1".equals(playing(system)));
        helper.succeed();
    }

    // ---- by input tags ----

    private static AbilityDef inputMoves(Heard heard) {
        return GameplayAbilities.register("estest:combo_input_moves", settings(INPUT_GRAPH), () -> heard);
    }

    /** The combo's grant, answering to both its keys' input tags — as an ability set's row lists them. */
    private static int grantByTags(AbilitySystemComponent system) {
        return system.grantAbility(AbilitySpec.Grant.of(inputMoves(new Heard()))
                .withDynamicSpecSourceTags(GameplayTagContainer.of(CHARGE_IN, HOLD_IN, UP_IN)));
    }

    /**
     * <b>A charge let go of</b>: the input tag's press starts the combo from its entry, and its release goes on by how
     * long it was held — the first release link it was held long enough for, in the graph's order: the big one past
     * half a second, the small one under it. A press of the key is never taken for a release.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReleaseGoesOnByHowLongTheInputWasHeld(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        int handle = grantByTags(system);
        system.abilityInputTagPressed(CHARGE_IN);
        assertTrue(helper, "⭐ the press started it: " + playing(system), "Charge".equals(playing(system)));
        advance(system, 0.3f);
        ComboRun combo = combo(system, handle);
        assertTrue(
                helper, "a press is not a release", combo != null && !combo.press(ComboPress.inputPressed(CHARGE_IN)));
        assertTrue(
                helper,
                "⭐ let go after 0.8 s: the big one — " + playing(system),
                combo.press(ComboPress.release(CHARGE_IN, 0.8f)) && "Big".equals(playing(system)));

        advance(system, 1.5f);
        system.abilityInputTagReleased(CHARGE_IN);
        system.abilityInputTagPressed(CHARGE_IN);
        advance(system, 0.3f);
        assertTrue(
                helper,
                "⭐ let go after 0.2 s: the small one — " + playing(system),
                combo(system, handle).press(ComboPress.release(CHARGE_IN, 0.2f)) && "Small".equals(playing(system)));
        helper.succeed();
    }

    /**
     * The ability system's release reaches the combo going, as a release held as long as its clock says — the world's
     * time, the clock a Wait Input Release times itself by, which a body in no world reads as 0: let go, the small one.
     * Not asserted here: a longer hold by that clock, which only a body in a world could show.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theAbilitySystemsReleaseReachesTheComboGoing(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        grantByTags(system);
        system.abilityInputTagPressed(CHARGE_IN);
        assertTrue(helper, "started", "Charge".equals(playing(system)));
        advance(system, 0.3f);
        system.abilityInputTagReleased(CHARGE_IN);
        assertTrue(helper, "⭐ let go: the release went on — " + playing(system), "Small".equals(playing(system)));
        helper.succeed();
    }

    /** An ability system switched off holds no input down: a tag pressed and never let go is forgotten. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSwitchedOffAbilitySystemHoldsNoInput(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        int handle = grantByTags(system);
        system.abilityInputTagPressed(HOLD_IN);
        assertTrue(
                helper,
                "down, and the grant pressed",
                system.isInputTagHeld(HOLD_IN) && system.ability(handle).isInputPressed());
        system.setEnabled(false);
        assertTrue(
                helper,
                "⭐ off: nothing held — " + system.heldInputTags(),
                system.heldInputTags().isEmpty() && !system.ability(handle).isInputPressed());
        helper.succeed();
    }

    /**
     * A hold link goes on only for a tag its grant answers to, as a press of it would: the combo started by an event,
     * and the key held being one the grant does not answer to, it stays.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHoldLinkGoesOnOnlyForATagItsGrantAnswersTo(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        int handle = system.grantAbility(AbilitySpec.Grant.of(inputMoves(new Heard()))
                .withDynamicSpecSourceTags(GameplayTagContainer.of(CHARGE_IN)));
        press(system, HOLD_IN);
        assertTrue(helper, "started by the event", "Hold1".equals(playing(system)));
        system.abilityInputTagPressed(HOLD_IN);
        assertTrue(helper, "the key is down", system.isInputTagHeld(HOLD_IN));
        advance(system, 0.45f);
        assertTrue(
                helper,
                "⭐ held through its window, not the grant's key: nothing waits — " + pending(system, handle),
                pending(system, handle).isEmpty());
        helper.succeed();
    }

    /**
     * A combo whose entry has a release link starts as its key comes up, and not as it goes down; a key whose entry
     * link is a press starts nothing as it comes up, and is not told anybody as a refused start.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aReleaseStartsFromAnEntryReleaseLinkAndNothingElse(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        grantByTags(system);
        List<AbilitySystemComponent.AbilityFailed> failed = new ArrayList<>();
        system.onAbilityFailed(failed::add);

        system.abilityInputTagPressed(UP_IN);
        assertTrue(
                helper,
                "down: nothing yet — " + playing(system),
                playing(system).isEmpty());
        system.abilityInputTagReleased(UP_IN);
        assertTrue(helper, "⭐ up: the entry's release link — " + playing(system), "Small".equals(playing(system)));

        AbilitySystemComponent idle = bare();
        GameplayTag unlinked = GameplayTag.of("input.estest_combo.unlinked");
        idle.grantAbility(AbilitySpec.Grant.of(inputMoves(new Heard()))
                .withDynamicSpecSourceTags(GameplayTagContainer.of(CHARGE_IN, unlinked)));
        List<AbilitySystemComponent.AbilityFailed> idleFailed = new ArrayList<>();
        idle.onAbilityFailed(idleFailed::add);
        idle.abilityInputTagReleased(CHARGE_IN);
        assertTrue(
                helper,
                "a release with no press before it starts nothing",
                playing(idle).isEmpty());
        idle.abilityInputTagPressed(unlinked);
        idle.abilityInputTagReleased(unlinked);
        assertTrue(
                helper,
                "⭐ nor is a key the entry has no link for told as a failed start: " + idleFailed + failed,
                playing(idle).isEmpty() && idleFailed.isEmpty() && failed.isEmpty());
        helper.succeed();
    }

    /**
     * A release goes on a combo only after a press it could have seen: not while input is blocked, nor after a press the
     * block swallowed — though the running ability is still told its key is up.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBlockedOrUnseenReleaseTakesNoReleaseLink(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        int handle = grantByTags(system);
        system.abilityInputTagPressed(CHARGE_IN);
        assertTrue(helper, "started", "Charge".equals(playing(system)));
        advance(system, 0.3f);
        system.addLooseTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED);
        system.abilityInputTagReleased(CHARGE_IN);
        assertTrue(
                helper,
                "⭐ blocked: let go, but no release link — " + playing(system),
                "Charge".equals(playing(system)));
        assertTrue(
                helper,
                "the grant is told its key is up",
                !system.ability(handle).isInputPressed());

        system.abilityInputTagPressed(CHARGE_IN);
        system.removeLooseTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED);
        system.abilityInputTagReleased(CHARGE_IN);
        assertTrue(
                helper,
                "⭐ a press the block swallowed: its release takes nothing either — " + playing(system),
                "Charge".equals(playing(system)));
        helper.succeed();
    }

    /**
     * <b>Held through the move</b>: a hold link goes on while its input is still down as its window opens — at the
     * cancel point, as a press there would; let go before the window, nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHoldLinkGoesOnWhileItsInputIsStillDown(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        int handle = grantByTags(system);
        system.abilityInputTagPressed(HOLD_IN);
        assertTrue(helper, "the press started it", "Hold1".equals(playing(system)));
        advance(system, 0.3f);
        assertTrue(
                helper,
                "before its window: nothing waits",
                pending(system, handle).isEmpty());
        advance(system, 0.15f);
        assertTrue(
                helper,
                "⭐ held as the window opened: the next waits for the cancel point — " + pending(system, handle),
                "Hold2".equals(pending(system, handle)));
        advance(system, 0.2f);
        assertTrue(helper, "⭐ and goes on there: " + playing(system), "Hold2".equals(playing(system)));

        system.abilityInputTagReleased(HOLD_IN);
        advance(system, 1.5f);
        system.abilityInputTagPressed(HOLD_IN);
        system.abilityInputTagReleased(HOLD_IN);
        advance(system, 0.7f);
        assertTrue(
                helper,
                "⭐ let go before the window: it stays — " + playing(system),
                "Hold1".equals(playing(system)) && pending(system, handle).isEmpty());
        helper.succeed();
    }

    /**
     * <b>A waiting move's key let go before it starts is its release</b>: the charge pressed during another swing
     * waits for that swing's cancel point; let go while it waits, the charge, as it starts, hears the key come up and
     * goes on along its short release — rather than charging until the key is pressed and let go again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitingMovesKeyLetGoIsToldAsItStarts(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        int handle = grantByTags(system);
        system.abilityInputTagPressed(HOLD_IN);
        system.abilityInputTagReleased(HOLD_IN);
        assertTrue(helper, "the swing started", "Hold1".equals(playing(system)));
        advance(system, 0.1f);
        system.abilityInputTagPressed(CHARGE_IN);
        assertTrue(
                helper,
                "the charge waits for the swing's cancel point — " + pending(system, handle),
                "Charge".equals(pending(system, handle)));
        advance(system, 0.1f);
        system.abilityInputTagReleased(CHARGE_IN);
        assertTrue(helper, "let go while it waits: still waiting", "Charge".equals(pending(system, handle)));
        advance(system, 0.5f);
        assertTrue(
                helper,
                "⭐ the charge started and heard the key up: the short release — " + playing(system),
                "Small".equals(playing(system)));
        helper.succeed();
    }

    /**
     * <b>An event presses what the graph takes now</b>: the graph saved again with its entry on another tag (a saved
     * asset is a new object), an event of the new tag starts the combo and one of the old tag no longer does — on the
     * grant the body already had, without granting it again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEventFollowsTheGraphAsItWasLastSaved(GameTestHelper helper) {
        String ref = "estest:combo_graph_resaved";
        ComboGraph[] saved = {entryOn(LIGHT)};
        ESAssets library = ESGameTestHelpers.withComboGraphs(LIBRARY, asked -> ref.equals(asked) ? saved[0] : null);
        AbilitySystemComponent system = new AbilitySystemComponent();
        ESObject root = new ESObject();
        root.addComponent(system);
        root.addComponent(new AnimationBlueprintComponent());
        PrefabInstance.in(library).editor(true).adopt(root);
        AbilityDef def = GameplayAbilities.register("estest:combo_resaved", settings(ref), Heard::new);
        int handle = system.grantAbility(def, 1);

        press(system, HEAVY);
        assertTrue(helper, "as granted, the other tag starts nothing", system.activation(handle) == null);

        saved[0] = entryOn(HEAVY);
        press(system, HEAVY);
        assertTrue(
                helper, "⭐ saved again: the new tag starts it — " + playing(system), "Light1".equals(playing(system)));
        system.cancelAbility(def);
        assertTrue(helper, "cancelled", system.activation(handle) == null);
        press(system, LIGHT);
        assertTrue(helper, "⭐ and the old tag no longer does", system.activation(handle) == null);
        helper.succeed();
    }

    /** One move, entered on a press of {@code input}. */
    private static ComboGraph entryOn(GameplayTag input) {
        ComboGraph graph = new ComboGraph();
        ComboMove move = graph.addMove(new ComboMove().setName("Light1").setMontage("estest:combo_l1"));
        graph.addLink(new ComboLink(null, move.id()).setInput(input));
        return graph;
    }

    /**
     * <b>Blocked input holds a hold link back</b>, as it does a press and a release: the key held through the window
     * with {@code state.ability_input_blocked} on, nothing waits; the block off with the key still down, it goes on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHoldLinkWaitsWhileInputIsBlocked(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        int handle = grantByTags(system);
        system.abilityInputTagPressed(HOLD_IN);
        assertTrue(helper, "the press started it", "Hold1".equals(playing(system)));
        system.addLooseTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED);
        advance(system, 0.45f);
        assertTrue(
                helper,
                "⭐ held through the window while blocked: nothing waits — " + pending(system, handle),
                pending(system, handle).isEmpty() && "Hold1".equals(playing(system)));
        system.removeLooseTag(EsGameplayTags.STATE_ABILITY_INPUT_BLOCKED);
        advance(system, 0.05f);
        assertTrue(
                helper,
                "unblocked, the key still down: it goes on — " + pending(system, handle) + " / " + playing(system),
                "Hold2".equals(pending(system, handle)) || "Hold2".equals(playing(system)));
        helper.succeed();
    }

    /** An input tag is its own key: one under the link's tag, pressed as an input, takes nothing — sent as an event, it does. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anInputTagTakesOnlyALinkOfThatVeryTag(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        GameplayTag under = GameplayTag.of(LIGHT.name() + ".extra");
        system.grantAbility(AbilitySpec.Grant.of(moves(new Heard()))
                .withDynamicSpecSourceTags(GameplayTagContainer.of(LIGHT, under)));
        system.abilityInputTagPressed(under);
        assertTrue(
                helper,
                "⭐ pressed as an input, a tag under the link's starts nothing",
                playing(system).isEmpty());
        system.abilityInputTagReleased(under);
        system.abilityInputTagPressed(LIGHT);
        assertTrue(helper, "its own tag does: " + playing(system), "Light1".equals(playing(system)));
        helper.succeed();
    }

    private static float stamina(AbilitySystemComponent system) {
        return system.attribute(AttributeSets.STAMINA);
    }

    /** The combo ability with its own Cost and Cooldown, under {@code name}. */
    private static AbilityDef paidMoves(String name, Heard heard) {
        return GameplayAbilities.register(
                name,
                new AbilitySettings(
                                GameplayTagContainer.ofNames(List.of(MOVES_TAG)),
                                null,
                                null,
                                null,
                                null,
                                COST,
                                ABILITY_COOLDOWN,
                                null,
                                null)
                        .withComboGraph(GRAPH),
                () -> heard);
    }

    /**
     * <b>A combo ability pays its own Cost and Cooldown as it starts, once</b>: the first press starts the first move, the
     * cost spent and the cooldown on; the next move costs nothing more; once it is over, the cooldown keeps a press from
     * starting it again. A body that cannot pay starts nothing.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComboAbilityPaysItsOwnCostAndCooldownAsItStarts(GameTestHelper helper) {
        AbilitySystemComponent system = paying();
        system.grantAbility(paidMoves("estest:combo_paid_ability", new Heard()), 1);
        press(system, LIGHT);
        assertTrue(helper, "the first press starts the combo: " + playing(system), "Light1".equals(playing(system)));
        assertTrue(helper, "⭐ the ability's own cost paid as it started: " + stamina(system), stamina(system) == 12f);
        assertTrue(helper, "⭐ and its cooldown on", system.hasTag(ABILITY_COOLING));

        advance(system, 0.5f);
        press(system, LIGHT);
        advance(system, 0.15f);
        assertTrue(helper, "the cooldown does not stop the combo going on", "Light2".equals(playing(system)));
        assertTrue(helper, "⭐ once for the whole combo: " + stamina(system), stamina(system) == 12f);

        advance(system, 1.1f);
        assertTrue(helper, "it played out", playing(system).isEmpty());
        press(system, LIGHT);
        assertTrue(
                helper,
                "⭐ cooling down, a press does not start it again",
                playing(system).isEmpty() && stamina(system) == 12f);

        AbilitySystemComponent poor = paying();
        poor.attributes().setBase(AttributeSets.STAMINA, 5f);
        poor.grantAbility(paidMoves("estest:combo_paid_ability", new Heard()), 1);
        press(poor, LIGHT);
        assertTrue(
                helper,
                "a body that cannot pay starts nothing",
                playing(poor).isEmpty() && stamina(poor) == 5f && !poor.hasTag(ABILITY_COOLING));
        helper.succeed();
    }

    /**
     * <b>A combo ability whose own code commits as it activates is not committed again</b>: paid once, and the combo
     * starts rather than being refused by the cooldown the first commit put on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComboAbilityItsCodeCommitsIsNotPaidTwice(GameTestHelper helper) {
        AbilitySystemComponent system = paying();
        Heard heard = new Heard();
        heard.commitsOnActivate = "all";
        system.grantAbility(paidMoves("estest:combo_paid_ability_committing", heard), 1);
        press(system, LIGHT);
        assertTrue(helper, "⭐ the combo starts: " + playing(system), "Light1".equals(playing(system)));
        assertTrue(helper, "⭐ paid once: " + stamina(system), stamina(system) == 12f);
        assertTrue(helper, "its cooldown on", system.hasTag(ABILITY_COOLING));
        helper.succeed();
    }

    /**
     * <b>A combo ability whose own code started only its cooldown as it activated</b> — a graph wanting one cooldown
     * for the whole combo and leaving the costs to the moves: the combo's commit is not refused by that cooldown, pays
     * the cost the code did not, and starts no second cooldown.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComboAbilityItsCodeCooledDownStillStartsAndPaysItsCost(GameTestHelper helper) {
        AbilitySystemComponent system = paying();
        Heard heard = new Heard();
        heard.commitsOnActivate = "cooldown";
        system.grantAbility(paidMoves("estest:combo_paid_ability_cooling", heard), 1);
        press(system, LIGHT);
        assertTrue(helper, "⭐ the combo starts: " + playing(system), "Light1".equals(playing(system)));
        assertTrue(helper, "⭐ its cost paid, once: " + stamina(system), stamina(system) == 12f);
        assertEq(helper, "⭐ one cooldown", 1, system.getGameplayEffectCount(ABILITY_COOLDOWN));
        helper.succeed();
    }

    /**
     * <b>A combo ability whose own code paid only its cost as it activated</b>: the combo's commit starts the cooldown
     * and does not take the cost again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComboAbilityItsCodePaidIsNotPaidAgain(GameTestHelper helper) {
        AbilitySystemComponent system = paying();
        Heard heard = new Heard();
        heard.commitsOnActivate = "cost";
        system.grantAbility(paidMoves("estest:combo_paid_ability_paying", heard), 1);
        press(system, LIGHT);
        assertTrue(helper, "the combo starts: " + playing(system), "Light1".equals(playing(system)));
        assertTrue(helper, "⭐ its cost paid once: " + stamina(system), stamina(system) == 12f);
        assertEq(helper, "⭐ its cooldown started by the combo", 1, system.getGameplayEffectCount(ABILITY_COOLDOWN));
        helper.succeed();
    }

    /**
     * <b>A combo ability whose own code commits as the first move starts</b>, ending the ability when that is refused:
     * the combo has committed already, so the code's commit succeeds, pays nothing more and starts no second
     * cooldown, and the combo goes on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComboAbilityItsCodeCommitsAsTheFirstMoveStartsGoesOn(GameTestHelper helper) {
        AbilitySystemComponent system = paying();
        Heard heard = new Heard();
        heard.commitsAsTheFirstMoveStarts = true;
        system.grantAbility(paidMoves("estest:combo_paid_ability_late", heard), 1);
        press(system, LIGHT);
        assertTrue(helper, "it committed as the first move started", heard.firstMoveCommit != null);
        assertTrue(helper, "⭐ and was not refused", heard.firstMoveCommit);
        assertTrue(helper, "⭐ the combo goes on: " + playing(system), "Light1".equals(playing(system)));
        assertTrue(helper, "⭐ paid once: " + stamina(system), stamina(system) == 12f);
        assertEq(helper, "⭐ one cooldown", 1, system.getGameplayEffectCount(ABILITY_COOLDOWN));
        advance(system, 0.5f);
        press(system, LIGHT);
        advance(system, 0.15f);
        assertTrue(helper, "and its next move follows: " + playing(system), "Light2".equals(playing(system)));
        assertTrue(helper, "paying nothing more: " + stamina(system), stamina(system) == 12f);
        helper.succeed();
    }

    /**
     * <b>A move's cost is checked before a way to it is taken, and paid as it starts</b>: Spend, costing eight, waits for
     * Jab's cancel point and is paid only there; with too little left, neither Jab's way on nor the entry's way to it is
     * taken, and an AI cannot start at it — with enough again, it can, and pays.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMoveCostIsCheckedBeforeItsWayAndPaidAsItStarts(GameTestHelper helper) {
        AbilitySystemComponent system = paying();
        int handle = system.grantAbility(
                GameplayAbilities.register("estest:combo_paid_moves", settings(PAID_GRAPH), Heard::new), 1);
        press(system, LIGHT);
        assertTrue(helper, "Jab, free", "Jab".equals(playing(system)) && stamina(system) == 20f);
        advance(system, 0.5f);
        press(system, LIGHT);
        assertTrue(
                helper,
                "Spend waits for Jab's cancel point, not paid yet: " + stamina(system),
                "Spend".equals(pending(system, handle)) && stamina(system) == 20f);
        advance(system, 0.15f);
        assertTrue(helper, "Spend started: " + playing(system), "Spend".equals(playing(system)));
        assertTrue(helper, "⭐ its cost paid as it started: " + stamina(system), stamina(system) == 12f);
        advance(system, 1.1f);
        assertTrue(helper, "it played out", playing(system).isEmpty());

        system.attributes().setBase(AttributeSets.STAMINA, 5f);
        press(system, HEAVY);
        assertTrue(
                helper,
                "⭐ too little left: the entry's way to it is not taken",
                playing(system).isEmpty());
        press(system, LIGHT);
        advance(system, 0.5f);
        press(system, LIGHT);
        assertTrue(
                helper,
                "⭐ nor Jab's way on to it: " + pending(system, handle),
                "Jab".equals(playing(system)) && pending(system, handle).isEmpty());
        advance(system, 0.6f);
        assertTrue(helper, "Jab played out", playing(system).isEmpty());
        assertTrue(
                helper,
                "⭐ and an AI cannot start at it",
                !system.tryActivateComboAt(MOVES, "Spend") && playing(system).isEmpty());
        assertTrue(helper, "nothing was spent meanwhile: " + stamina(system), stamina(system) == 5f);

        system.attributes().setBase(AttributeSets.STAMINA, 20f);
        assertTrue(
                helper,
                "with enough again an AI starts at it, and it pays",
                system.tryActivateComboAt(MOVES, "Spend") && "Spend".equals(playing(system)) && stamina(system) == 12f);
        helper.succeed();
    }
}
