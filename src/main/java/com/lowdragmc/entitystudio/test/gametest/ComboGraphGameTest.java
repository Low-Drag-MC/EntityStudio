package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.combo.ComboGraph;
import com.lowdragmc.entitystudio.core.combo.ComboLink;
import com.lowdragmc.entitystudio.core.combo.ComboMove;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontagePlayer;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.ability.combo.ComboRun;
import com.lowdragmc.entitystudio.runtime.notify.ComboWindowNotify;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESAssets;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.assertTrue;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.constX;

/**
 * <b>A combo graph, run</b> (doc 57 §11) — one ability playing a character's moves one after another as presses come in,
 * on a real ability system with real montages: a chain going on inside its windows and at its cancel points, another
 * string waiting for the swing, a finisher taking nothing new, requirements and cooldowns choosing the way, an AI starting
 * at a move by name, and the combo cut short — what each move holds given back, and the ability's own code told.
 */
@GameTestHolder(EntityStudio.MODID)
public final class ComboGraphGameTest {

    private ComboGraphGameTest() {
    }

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

    private static Montage montage(String name, float length, NotifyEvent... windows) {
        return ESGameTestHelpers.montageOf(name, "swing", length, Montage.defaultSections(),
                ESGameTestHelpers.noBlend(), true, windows);
    }

    /** A combo window named {@code name} over {@code from}…{@code to}. */
    private static NotifyEvent window(String name, float from, float to) {
        return NotifyEvent.state(1, from, to - from, 0, ComboWindowNotify.named(name));
    }

    private static final Montage L1 = montage("combo_l1", 1.0f, window("next", 0.4f, 0.9f));
    private static final Montage L2 = montage("combo_l2", 1.0f, window("next", 0.4f, 0.9f));
    private static final Montage L3 = montage("combo_l3", 1.2f);
    private static final Montage HEAVY_M = montage("combo_heavy", 1.0f);
    private static final Montage SKILL_M = montage("combo_skill", 1.0f);
    private static final Montage SKILL_HOT_M = montage("combo_skill_hot", 1.0f);

    /**
     * Light1 → Light2 → Light3 (a finisher), each next inside the last one's "next" window and from its cancel point at
     * 0.6; Heavy1 from the entry; Skill from the entry — hot-blooded, the other skill first.
     */
    private static ComboGraph graph() {
        ComboGraph graph = new ComboGraph();
        ComboMove light1 = graph.addMove(new ComboMove().setName("Light1").setMontage("estest:combo_l1").setCancelAt(0.6f));
        ComboMove light2 = graph.addMove(new ComboMove().setName("Light2").setMontage("estest:combo_l2").setCancelAt(0.6f));
        ComboMove light3 = graph.addMove(new ComboMove().setName("Light3").setMontage("estest:combo_l3").setCancelAt(0.8f)
                .setFinisher(true));
        ComboMove heavy = graph.addMove(new ComboMove().setName("Heavy1").setMontage("estest:combo_heavy")
                .setCancelAt(0.5f));
        ComboMove skill = graph.addMove(new ComboMove().setName("Skill").setMontage("estest:combo_skill")
                .setCooldownEffect(COOLDOWN).setStartEffects(List.of(BUFF))
                .setOwnedTags(GameplayTagContainer.ofNames(List.of(SKILLING.name()))));
        ComboMove skillHot = graph.addMove(new ComboMove().setName("SkillHot").setMontage("estest:combo_skill_hot"));
        // a cancel point past its montage's end: a press during it goes on as the montage ends
        ComboMove lunge = graph.addMove(new ComboMove().setName("Lunge").setMontage("estest:combo_heavy")
                .setCancelAt(1.5f));
        graph.addLink(new ComboLink(lunge.id(), light1.id()).setInput(LIGHT));
        graph.addLink(new ComboLink(null, light1.id()).setInput(LIGHT));
        graph.addLink(new ComboLink(light1.id(), light2.id()).setInput(LIGHT).setWindow("next"));
        graph.addLink(new ComboLink(light2.id(), light3.id()).setInput(LIGHT).setWindow("next"));
        graph.addLink(new ComboLink(null, heavy.id()).setInput(HEAVY));
        graph.addLink(new ComboLink(null, skillHot.id()).setInput(SKILL).setRequirements(new GameplayTagRequirements(
                GameplayTagContainer.ofNames(List.of(HOT.name())), null, null)));
        graph.addLink(new ComboLink(null, skill.id()).setInput(SKILL));
        return graph;
    }

    private static final ESAssets LIBRARY = ESGameTestHelpers.withComboGraphs(ESGameTestHelpers.withEffects(
            ESGameTestHelpers.clipLibrary(ref -> constX("swing", "spine", 1f, 3f, false), ref -> null,
                    ref -> switch (ref) {
                        case "estest:combo_l1" -> L1;
                        case "estest:combo_l2" -> L2;
                        case "estest:combo_l3" -> L3;
                        case "estest:combo_heavy" -> HEAVY_M;
                        case "estest:combo_skill" -> SKILL_M;
                        case "estest:combo_skill_hot" -> SKILL_HOT_M;
                        default -> null;
                    }),
            ref -> switch (ref) {
                case COOLDOWN -> EffectDef.builder(COOLDOWN).lasting(2f).component(
                        new EffectComponents.GrantTagsToTarget(GameplayTagContainer.ofNames(List.of(ON_COOLDOWN.name()))))
                        .build();
                case BUFF -> EffectDef.builder(BUFF).lasting(5f).component(
                        new EffectComponents.GrantTagsToTarget(GameplayTagContainer.ofNames(List.of(BUFFED.name()))))
                        .build();
                default -> null;
            }), ref -> GRAPH.equals(ref) ? ComboGraphGameTest.GRAPH_ASSET
            : ComboGraphGameTest.TREE_GRAPH.equals(ref) ? ComboGraphGameTest.TREE_GRAPH_ASSET : null);

    /** One graph for the library: an asset is shared by every body playing it, and nothing here changes it. */
    private static final ComboGraph GRAPH_ASSET = graph();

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

    /**
     * What the ability's own code heard: "+Move<From" as a move began, "-Move" as it ended, "!" when cut short — and, given
     * a move's name, its own End Ability as that move begins.
     */
    private static final class Heard implements GameplayAbility {
        final List<String> said = new ArrayList<>();
        @Nullable
        String endsAt;

        @Override
        public void onActivate(AbilityActivation run) {
        }

        @Override
        public void onComboMoveStarted(AbilityActivation run, String move, String from) {
            said.add("+" + move + "<" + from);
            if (move.equals(endsAt)) {
                run.endAbility();
            }
        }

        @Override
        public void onComboMoveEnded(AbilityActivation run, String move, boolean interrupted) {
            said.add("-" + move + (interrupted ? "!" : ""));
        }
    }

    // ⚠️ Defined as each test asks, not in static fields: the Java ability registry is the running game's
    private static AbilityDef moves(Heard heard) {
        return GameplayAbilities.define("estest:combo_moves", settings(GRAPH), () -> heard);
    }

    private static AbilitySettings settings(String graph) {
        return new AbilitySettings(GameplayTagContainer.ofNames(List.of(MOVES_TAG)), null, null, null, null, "", "", null,
                null).withComboGraph(graph);
    }

    private static AbilitySystemComponent bare() {
        AbilitySystemComponent system = new AbilitySystemComponent();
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
     * ⭐⭐ <b>A chain, as a player taps it</b>: the first tap starts it; a tap before the stage's window does nothing — the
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
        assertTrue(helper, "⭐ a tap before the window does nothing — no wait, not the first stage again",
                "Light1".equals(playing(system)) && pending(system, handle).isEmpty());

        advance(system, 0.3f);
        press(system, LIGHT);
        assertTrue(helper, "⭐ inside the window, before the cancel point: it waits for it — " + pending(system, handle),
                "Light1".equals(playing(system)) && "Light2".equals(pending(system, handle)));
        advance(system, 0.05f);
        assertTrue(helper, "still before the cancel point: still waiting", "Light1".equals(playing(system)));
        advance(system, 0.05f);
        ComboRun combo = combo(system, handle);
        assertTrue(helper, "⭐ at the cancel point the second stage starts: " + playing(system),
                "Light2".equals(playing(system)) && combo != null && combo.position() < 0.06f);

        advance(system, 0.65f);
        press(system, LIGHT);
        assertTrue(helper, "⭐ past the cancel point, inside the window: on at once — " + playing(system),
                "Light3".equals(playing(system)));
        press(system, LIGHT);
        press(system, HEAVY);
        assertTrue(helper, "⭐ the finisher takes no tap, of its string or another",
                "Light3".equals(playing(system)) && pending(system, handle).isEmpty());

        advance(system, 1.3f);
        assertTrue(helper, "⭐ it played out: the ability ended", playing(system).isEmpty()
                && (system.activation(handle) == null || !system.activation(handle).isActive()));
        assertTrue(helper, "⭐ the ability's own code heard each move, from the one before: " + heard.said,
                heard.said.equals(List.of("+Light1<", "-Light1", "+Light2<Light1", "-Light2", "+Light3<Light2",
                        "-Light3")));

        press(system, HEAVY);
        assertTrue(helper, "and a press starts afresh: " + playing(system), "Heavy1".equals(playing(system)));
        helper.succeed();
    }

    /**
     * ⭐ <b>Another string during a swing waits for it and then follows</b> — the playing move has no link for the press,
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
        assertTrue(helper, "⭐ the heavy waits for the light's cancel point", "Light1".equals(playing(system))
                && "Heavy1".equals(pending(system, handle)));
        advance(system, 0.25f);
        press(system, LIGHT);
        assertTrue(helper, "⭐ the first press wins: the light in the window while the heavy waits does nothing",
                "Heavy1".equals(pending(system, handle)));
        advance(system, 0.2f);
        assertTrue(helper, "⭐ at the cancel point the heavy follows: " + playing(system), "Heavy1".equals(playing(system)));
        helper.succeed();
    }

    /**
     * ⭐ <b>Requirements and cooldowns choose the way; a move's cooldown, start effects and held tags go on as it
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
        assertTrue(helper, "it played out: its tag given back, the cooldown still on",
                playing(system).isEmpty() && !system.hasTag(SKILLING)
                        && system.hasTag(ON_COOLDOWN));
        press(system, SKILL);
        assertTrue(helper, "⭐ on cooldown: the skill press starts nothing", playing(system).isEmpty());

        system.addLooseTag(HOT);
        press(system, SKILL);
        assertTrue(helper, "⭐ hot-blooded: the first link is taken — " + playing(system),
                "SkillHot".equals(playing(system)));
        helper.succeed();
    }

    /**
     * ⭐ <b>An AI starts at a move by name, and goes on to another</b> ({@code tryActivateComboAt}): started there when the
     * combo is not going, on to it at once when it is; a move the graph has not got, or one on cooldown, refused.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAiStartsAtAMoveByName(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        Heard heard = new Heard();
        system.grantAbility(moves(heard), 1);
        assertTrue(helper, "⭐ started at the heavy", system.tryActivateComboAt(MOVES, "Heavy1")
                && "Heavy1".equals(playing(system)));
        advance(system, 0.2f);
        assertTrue(helper, "⭐ on to the second light at once, the combo going", system.tryActivateComboAt(MOVES, "Light2")
                && "Light2".equals(playing(system)));
        assertTrue(helper, "a move it has not got is refused", !system.tryActivateComboAt(MOVES, "Nope")
                && "Light2".equals(playing(system)));
        assertTrue(helper, "the ability's code heard it begin at the heavy and go on: " + heard.said,
                heard.said.equals(List.of("+Heavy1<", "-Heavy1", "+Light2<Heavy1")));

        AbilitySystemComponent cooling = bare();
        cooling.grantAbility(moves(new Heard()), 1);
        assertTrue(helper, "the skill, once", cooling.tryActivateComboAt(MOVES, "Skill"));
        advance(cooling, 1.15f);
        assertTrue(helper, "⭐ and not again while it cools down", !cooling.tryActivateComboAt(MOVES, "Skill")
                && playing(cooling).isEmpty());
        helper.succeed();
    }

    /**
     * ⭐ <b>Cut short</b>: an ability that cancels the combo's ends it — what the move held is given back, its own code told
     * the move was cut short, and its montage stopped.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aComboCutShortGivesBackWhatItsMoveHeld(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        Heard heard = new Heard();
        system.grantAbility(moves(heard), 1);
        int dodge = system.grantAbility(GameplayAbilities.define("estest:combo_dodge", new AbilitySettings(
                GameplayTagContainer.ofNames(List.of("estest.combo.dodge")), null, null,
                GameplayTagContainer.ofNames(List.of(MOVES_TAG)), null, "", "", null, null), () -> run -> {
        }), 1);
        press(system, SKILL);
        advance(system, 0.2f);
        assertTrue(helper, "the skill plays, holding its tag", "Skill".equals(playing(system))
                && system.hasTag(SKILLING));
        assertTrue(helper, "the dodge starts", system.tryActivateAbility(dodge));
        assertTrue(helper, "⭐ the combo is over", playing(system).isEmpty());
        assertTrue(helper, "⭐ its move's tag given back", !system.hasTag(SKILLING));
        assertTrue(helper, "⭐ the ability's code told the move was cut short: " + heard.said,
                heard.said.equals(List.of("+Skill<", "-Skill!")));
        advance(system, 0.05f);
        assertTrue(helper, "⭐ its montage stopped", !montagesOf(system).isPlaying(SKILL_M));
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>Cut by another play, the combo is over at once</b> — not when the blend out ends: a press waiting at the cancel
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
        assertTrue(helper, "⭐ the combo is over — the waiting press did not go on: " + playing(system),
                playing(system).isEmpty());
        assertTrue(helper, "⭐ what cut it plays on", montagesOf(system).isPlaying(HEAVY_M));
        assertTrue(helper, "⭐ the move was told it was cut short: " + heard.said,
                heard.said.equals(List.of("+Light1<", "-Light1!")));
        helper.succeed();
    }

    /** ⭐ <b>A cancel point past the montage's end</b>: a press during the move goes on as the montage ends. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCancelPointPastTheEndGoesOnAsTheMontageEnds(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        int handle = system.grantAbility(moves(new Heard()), 1);
        assertTrue(helper, "the lunge", system.tryActivateComboAt(MOVES, "Lunge"));
        advance(system, 0.2f);
        press(system, LIGHT);
        assertTrue(helper, "the light waits", "Light1".equals(pending(system, handle)));
        advance(system, 0.7f);
        assertTrue(helper, "still the lunge before its end", "Lunge".equals(playing(system)));
        advance(system, 0.25f);
        assertTrue(helper, "⭐ the lunge ended and the light went on: " + playing(system), "Light1".equals(playing(system)));
        helper.succeed();
    }

    /**
     * ⭐ <b>One press is one press</b>, with inputs one under another: a light tap starts the chain at its own tag and is not
     * also taken by the first move's link on the tag above it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPressIsTakenOnceUpItsTags(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        int handle = system.grantAbility(GameplayAbilities.define("estest:combo_tree", settings(TREE_GRAPH),
                Heard::new), 1);
        press(system, TAP_LIGHT);
        assertTrue(helper, "⭐ the tap started the chain, and only that: " + playing(system) + " / "
                        + pending(system, handle),
                "Light1".equals(playing(system)) && pending(system, handle).isEmpty());
        press(system, TAP_LIGHT);
        assertTrue(helper, "a second tap goes on along the link on the tag above it: " + playing(system),
                "Light2".equals(playing(system)));
        helper.succeed();
    }

    /**
     * ⭐ <b>The ability ended from inside a move's start</b> (its own code's End Ability): the move is told once, what it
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

    /** ⭐ <b>An ability instanced per actor</b> plays its combo, and the next one after it ends, on its one instance. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPerActorAbilityPlaysItsComboEachTime(GameTestHelper helper) {
        AbilitySystemComponent system = bare();
        Heard heard = new Heard();
        AbilitySettings perActor = settings(GRAPH).withNet(AbilitySettings.NONE.net()
                .withInstancingPolicy(com.lowdragmc.entitystudio.core.ability.InstancingPolicy.INSTANCED_PER_ACTOR));
        system.grantAbility(GameplayAbilities.define("estest:combo_per_actor", perActor, () -> heard), 1);
        press(system, LIGHT);
        advance(system, 0.7f);
        press(system, LIGHT);
        assertTrue(helper, "⭐ on to the second light: " + playing(system), "Light2".equals(playing(system)));
        advance(system, 1.2f);
        assertTrue(helper, "it played out", playing(system).isEmpty());
        press(system, HEAVY);
        assertTrue(helper, "⭐ and the next combo on the same instance: " + playing(system),
                "Heavy1".equals(playing(system)));
        helper.succeed();
    }
}
