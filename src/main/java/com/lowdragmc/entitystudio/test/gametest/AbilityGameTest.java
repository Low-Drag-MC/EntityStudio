package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.ability.AbilityTrigger;
import com.lowdragmc.entitystudio.core.ability.GameplayEventData;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.script.ScriptCallable;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitAttributeChangeTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEventTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagAddedTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayTagRemovedTask;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsDelegateNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode;
import com.lowdragmc.kilagraph.blueprint.nodes.logic.NotNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.variable.VariableKind;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.variable.VariableDeclarationModelBase;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>An ability is its own graph</b> — doc 33 §4.4 / §13: a body granted an ability, an
 * <b>activation</b> that runs the ability's own graph, a wind-up it waits through, an effect it
 * applies when it lands, and an {@code On End Ability} that runs however it ended.
 *
 * <p>Every link in that chain is a separate way for the whole thing to do nothing, and all of them
 * look identical from outside: an ability that was never granted, one that was refused, a graph with
 * no entry, an effect reference that resolved to null. Each assertion here is about one link, so
 * that a failure says which.
 *
 * <h2>⚠️ Everything is read off the world, not off a variable</h2>
 *
 * <p>A Per Execution activation's runner goes away with the activation, so a variable it set cannot be read after
 * it ends — which is most of what these tests want to assert about. Each stage therefore moves a
 * <b>different attribute</b>: health for "the body ran", stamina for "the end entries ran", armour
 * for "it ended as a cancellation". Three readings on one body, each of which a working ability
 * changes exactly once.
 */
@GameTestHolder(EntityStudio.MODID)
public class AbilityGameTest {

    private static final float EPS = 1e-4f;
    private static final String SCRIPT_REF = "estest:ability_script";
    private static final String DAMAGE_REF = "estest:ability_damage";
    /** Applied by {@code On End Ability}, whatever ended it — "the end entries ran". */
    private static final String END_MARK_REF = "estest:ability_ended";
    /** Applied only down the cancelled branch of {@code On End Ability}. */
    private static final String CANCEL_MARK_REF = "estest:ability_cancelled";

    private static final String SWING_REF = "estest:swing";
    /** What the swing <b>is</b>, for the cancel set to match — a tag, not the id. */
    private static final String CANCELLABLE_TAG = "ability.swing";
    /** A cost whose magnitude is a curve over level — {@code level → level} stamina. */
    private static final String SCALING_COST_REF = "estest:scaling_cost";

    /**
     * <b>This file's two counters, as attributes of its own.</b>
     *
     * <p>⚠️ Declared rather than borrowed. Every built-in attribute is now something the framework
     * itself may reason about — a vital Minecraft owns, a number the damage formula reads, one the
     * bridge pushes onto Minecraft's — so "nothing else touches this one" is no longer a property
     * any of them have. A set nobody but this file grants is the only thing that keeps a counter a
     * counter.
     */
    private static final String MARK_SET = "estest:ability_marks";

    private static final String MARK_ENDS = "estest:ends";
    private static final String MARK_CANCELLATIONS = "estest:cancellations";
    /** How many times the graph's own custom event has run — see {@link #anEndedGraphRefusesItsOwnEvents}. */
    private static final String MARK_EVENTS = "estest:events";

    private static final String EVENT_MARK_REF = "estest:ability_event";
    private static final String EVENT_NAME = "Ping";
    /** What {@link Probes#holdTag} puts on, from inside a run — see {@link #aFiringQueuedBehindItsRunGoesWithTheRun}. */
    private static final String FIRED_INSIDE = "test.fired_inside";
    /** Whatever ran after the graph's own End Ability — see {@link #anAbilityEndingItselfRunsOnEndWhileItIsStillWhole}. */
    private static final String MARK_AFTER_END = "estest:after_end";

    private static final String AFTER_END_MARK_REF = "estest:ability_after_end";
    /** Whatever ran past a {@link #brokenBranch} — which nothing does, if it broke. */
    private static final String MARK_PAST_BROKEN = "estest:past_broken";

    private static final String PAST_BROKEN_MARK_REF = "estest:ability_past_broken";

    static {
        AttributeSets.define(com.lowdragmc.entitystudio.core.attributes.AttributeSetDef.of(
                MARK_SET,
                com.lowdragmc.entitystudio.core.attributes.AttributeDef.atLeast(MARK_ENDS, 0f, 0f),
                com.lowdragmc.entitystudio.core.attributes.AttributeDef.atLeast(MARK_CANCELLATIONS, 0f, 0f),
                com.lowdragmc.entitystudio.core.attributes.AttributeDef.atLeast(MARK_EVENTS, 0f, 0f),
                com.lowdragmc.entitystudio.core.attributes.AttributeDef.atLeast(MARK_AFTER_END, 0f, 0f),
                com.lowdragmc.entitystudio.core.attributes.AttributeDef.atLeast(MARK_PAST_BROKEN, 0f, 0f)));
    }

    private static EffectDef damageOne() {
        return EffectDef.instant(DAMAGE_REF, EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
    }

    /**
     * ⚠️ On a counter of this test's own. It was on stamina until the cost tests arrived and spent
     * stamina too — and then "how many ends have there been" and "how much has been paid" were the
     * same reading, which is a test that cannot fail for the right reason.
     *
     * <p>⚠️⚠️ Then it was on {@code es:max_health}, "which nothing else in this file touches" — and
     * M3b-2 gave that a meaning: for a {@code LivingEntity} the ceiling is now Minecraft's, brought
     * back in line every tick. A counter parked on it was being <b>wiped between ends</b>. A
     * declared test attribute cannot be taken over by anything, which is the property this needed
     * all along.
     */
    private static EffectDef endMark() {
        return EffectDef.instant(END_MARK_REF, EffectModifier.of(MARK_ENDS, ModOp.ADD_BASE, 1f));
    }

    private static EffectDef cancelMark() {
        return EffectDef.instant(CANCEL_MARK_REF, EffectModifier.of(MARK_CANCELLATIONS, ModOp.ADD_BASE, 1f));
    }

    private static EffectDef effect(String ref) {
        return switch (ref) {
            case DAMAGE_REF -> damageOne();
            case END_MARK_REF -> endMark();
            case CANCEL_MARK_REF -> cancelMark();
            case EVENT_MARK_REF ->
                EffectDef.instant(EVENT_MARK_REF, EffectModifier.of(MARK_EVENTS, ModOp.ADD_BASE, 1f));
            case AFTER_END_MARK_REF ->
                EffectDef.instant(AFTER_END_MARK_REF, EffectModifier.of(MARK_AFTER_END, ModOp.ADD_BASE, 1f));
            case PAST_BROKEN_MARK_REF ->
                EffectDef.instant(PAST_BROKEN_MARK_REF, EffectModifier.of(MARK_PAST_BROKEN, ModOp.ADD_BASE, 1f));
            // ⚠️ A curve over level, which is the only magnitude form that can tell "checked at
            // level 5" apart from "checked at level 1" — a constant reads the same either way.
            case SCALING_COST_REF ->
                EffectDef.instant(
                        SCALING_COST_REF,
                        EffectModifier.of(
                                AttributeSets.STAMINA,
                                ModOp.ADD_BASE,
                                EffectMagnitude.scalable(
                                        -1f,
                                        new com.lowdragmc.entitystudio.core.clip.ClipCurve(
                                                "level",
                                                com.lowdragmc.entitystudio.core.clip.Interpolation.LINEAR,
                                                new float[] {1f, 5f},
                                                new float[] {1f, 5f}))));
            case COST_REF -> costFive();
            case ARMOUR_COST_REF ->
                EffectDef.instant(ARMOUR_COST_REF, EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, -1f));
            case COOLDOWN_REF -> cooldown();
            default -> null;
        };
    }

    /**
     * <b>The ability an author would write.</b>
     *
     * <pre>
     *   [Activate Ability] → (Wait castSeconds) → Apply Effect(damage) → (End Ability)
     *   [On End Ability]   → Apply Effect(endMark) → Branch(wasCancelled) → Apply Effect(cancelMark)
     * </pre>
     *
     * @param castSeconds a wind-up before it lands; {@code 0} for an ability that lands at once
     * @param endItself   whether its own graph ends it — false leaves it running, which is a thing
     *                    an author can legitimately write and a thing Unreal leaves sharp
     */
    private static CompoundTag abilityGraph(float castSeconds, boolean endItself) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        // ⚠️ Commit, then branch on it — the shape every ability has. Without it a cost is never
        // spent and a cooldown never starts, however carefully the asset declares them: activation
        // only CHECKS the gates, and this is what pays them.
        NodeModel commit = addFunction(model, AbilityActivation.class, "commitAbility", new Vector2f(200, 0));
        wire(model, activate, "next", commit, "trigger");
        NodeModel paid =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new Vector2f(400, 0));
        wire(model, commit, MemberNodes.RESULT, paid, "cond");
        wire(model, commit, "next", paid, "in");

        NodeModel from = paid;
        String pin = "trueExec";
        if (castSeconds > 0f) {
            NodeModel wait = addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(600, 0));
            setInputConstant(wait, "duration", castSeconds);
            wire(model, paid, "trueExec", wait, "trigger");
            from = wait;
            pin = "completed";
        }
        NodeModel hurt = addApplyEffectToSelf(model, new Vector2f(800, 0));
        setInputConstant(hurt, EFFECT_CLASS_PIN, DAMAGE_REF);
        wire(model, from, pin, hurt, "trigger");
        if (endItself) {
            NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(1000, 0));
            wire(model, hurt, "next", end, "trigger");
            wire(model, paid, "falseExec", end, "trigger");
        }

        // ⚠️ The ability's OWN custom event — the thing that makes "its variables are its own" more
        // than a slogan. Read back by anEndedGraphRefusesItsOwnEvents; harmless to every other test
        // here, because nothing calls it.
        NodeModel event = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 800));
        setOption(event, "name", EVENT_NAME);
        NodeModel eventMark = addApplyEffectToSelf(model, new Vector2f(300, 800));
        setInputConstant(eventMark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, event, "next", eventMark, "trigger");

        NodeModel ended = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 400));
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(300, 400));
        setInputConstant(mark, EFFECT_CLASS_PIN, END_MARK_REF);
        wire(model, ended, "next", mark, "trigger");
        NodeModel branch =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new Vector2f(600, 400));
        wire(model, ended, "wasCancelled", branch, "cond");
        wire(model, mark, "next", branch, "in");
        NodeModel cancelled = addApplyEffectToSelf(model, new Vector2f(900, 400));
        setInputConstant(cancelled, EFFECT_CLASS_PIN, CANCEL_MARK_REF);
        wire(model, branch, "trueExec", cancelled, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static AbilityDef swing(float castSeconds, boolean endItself) {
        return AbilityDef.of(SWING_REF, abilityGraph(castSeconds, endItself));
    }

    private record Fixture(
            net.minecraft.world.entity.Entity pig,
            ScriptComponent script,
            AbilitySystemComponent system,
            AbilityDef ability) {}

    private static Fixture fixture(GameTestHelper helper, boolean endItself) {
        return fixture(helper, 0f, endItself);
    }

    private static Fixture fixture(GameTestHelper helper, float castSeconds, boolean endItself) {
        return fixtureWith(helper, abilityGraph(castSeconds, endItself));
    }

    /**
     * The same, with an {@code InstancedPerActor} ability — one instance for the grant, one run at a time. Unreal's
     * default, which {@link #fixture} has, is Per Execution: a second press runs a second one beside the first.
     */
    private static Fixture perActorFixture(GameTestHelper helper, float castSeconds, boolean endItself) {
        return fixtureWith(helper, abilityGraph(castSeconds, endItself), PER_ACTOR);
    }

    private static final AbilitySettings PER_ACTOR = AbilitySettings.NONE.withNet(
            com.lowdragmc.entitystudio.core.ability.AbilityNetSettings.DEFAULT.withInstancingPolicy(
                    com.lowdragmc.entitystudio.core.ability.InstancingPolicy.INSTANCED_PER_ACTOR));

    /** The same body and library, with an ability whose graph the caller drew. */
    private static Fixture fixtureWith(GameTestHelper helper, CompoundTag graph) {
        return fixtureWith(helper, graph, AbilitySettings.NONE);
    }

    /** The same, with the ability's settings the caller chose. */
    private static Fixture fixtureWith(GameTestHelper helper, CompoundTag graph, AbilitySettings settings) {
        AbilityDef ability = AbilityDef.of(SWING_REF, graph, settings);
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withAbilities(
                withEffects(clipLibrary(ref -> null, ref -> null), AbilityGameTest::effect),
                ref -> SWING_REF.equals(ref) ? ability : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(java.util.List.of(AttributeSets.VITALS, AttributeSets.COMBAT, MARK_SET));
            root.addComponent(system);
            ScriptComponent scripted = new ScriptComponent();
            scripted.setScriptRef(SCRIPT_REF);
            root.addComponent(scripted);
        });
        var root = component.owner();
        return new Fixture(
                pig,
                root.getComponent(ScriptComponent.class),
                root.getComponent(AbilitySystemComponent.class),
                ability);
    }

    private static void ticks(net.minecraft.world.entity.Entity pig, int times) {
        for (int i = 0; i < times; i++) {
            frameThenTick(pig);
        }
    }

    private static float health(Fixture f) {
        return f.system.attribute(AttributeSets.HEALTH);
    }

    /** How many times {@code On End Ability} has run — one per end. */
    private static float ends(Fixture f) {
        return f.system.attribute(MARK_ENDS);
    }

    /** How many of those ends were cancellations. */
    private static float cancellations(Fixture f) {
        return f.system.attribute(MARK_CANCELLATIONS);
    }

    /**
     * ⚠️ <b>A cost is checked and spent at the ability's level, not at one</b>, as Unreal passes
     * {@code GetAbilityLevel} to both: an ability granted at level 5 with a cost curve of {@code level → level} takes
     * <b>five</b> — the reading is the stamina, not the refusal.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCostIsSpentAtTheAbilitysLevel(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        AbilityDef costly = new AbilityDef(
                SWING_REF, f.ability.graph(), AbilitySettings.of(null, null, null, null, null, SCALING_COST_REF, ""));
        int handle = f.system.grantAbility(costly, 5);
        float before = f.system.attribute(AttributeSets.STAMINA);

        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));

        assertEq(
                helper,
                "⚠️ and the curve was read at level 5, not level 1",
                5f,
                before - f.system.attribute(AttributeSets.STAMINA),
                EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>Being interrupted by an effect is a CANCELLATION, and the graph is told so.</b>
     *
     * <p>{@code EffectTarget.cancelAbilities} called {@code endAbility(handle)} — the one-argument
     * form, i.e. {@code cancelled = false} — while its sibling {@code cancelAbilitiesWithTags}
     * correctly passed {@code true}. Its own local variable is called {@code cancelled}.
     *
     * <p>⚠️ What that costs is the whole point of the distinction: a stun lands on a body that is
     * mid-cast, the cast's {@code On End Ability} fires with {@code wasCancelled = false}, and the
     * graph plays the follow-through — releases the projectile it was charging, applies the hit it
     * was winding up — exactly as though the cast had finished. The interrupt is visible to the
     * player and invisible to the ability.
     *
     * <p>⚠️⚠️ Writing this test found the bigger half: the loop matched the ability's <b>id read as
     * a tag</b>, and a tag segment is {@code [a-z0-9_-]+} — a colon is illegal, so
     * {@code tryOf("estest:swing")} is null for every namespaced id, which is every real one. The
     * component had never matched anything. It matches <b>asset tags</b> now, like the sibling
     * method that was already right.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectThatCancelsAnAbilityTellsItItWasCancelled(GameTestHelper helper) {
        Fixture f = fixture(helper, false); // one that does NOT end itself
        ticks(f.pig, 2);
        // the ability declares what it IS, which is what a cancel set matches
        AbilityDef tagged = new AbilityDef(
                SWING_REF,
                f.ability.graph(),
                AbilitySettings.of(GameplayTagContainer.parse(CANCELLABLE_TAG), null, null, null, null, "", ""));
        int handle = f.system.grantAbility(tagged, 1);
        assertTrue(helper, "it is running", f.system.tryActivateAbility(handle));
        assertEq(helper, "and nothing has ended yet", 0f, ends(f), EPS);

        f.system.applyEffectToSelf(EffectDef.builder("estest:stun")
                .component(new EffectComponents.CancelAbilityTags(GameplayTagContainer.parse(CANCELLABLE_TAG)))
                .build());

        assertEq(helper, "the stun ended it", 1f, ends(f), EPS);
        assertEq(
                helper,
                "⚠️ and as a CANCELLATION, so the graph does not play its follow-through",
                1f,
                cancellations(f),
                EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>An ability whose graph has ended does not run its own events.</b>
     *
     * <p>The companion to {@code JavaAbilityGameTest.anEndedAbilityRefusesItsOwnEvents}, and it
     * exists for the same reason: a mutation that deleted the gate survived, because <b>no test in
     * this project had ever called a custom event on an ability graph at all</b>.
     *
     * <p>⚠️ Note what the two answers are. The call still returns <b>true</b> — the graph owns an
     * event by that name, and the caller is entitled to know that it exists — while nothing runs.
     * The Java route returns false in the same situation, because {@code onCustomScriptEvent} is its only
     * lookup. That asymmetry is documented on {@code AbilityBody#onCustomScriptEvent} and asserted on both
     * sides so it cannot drift into being an accident.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEndedGraphRefusesItsOwnEvents(GameTestHelper helper) {
        Fixture f = fixture(helper, false);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "it activated", f.system.tryActivateAbility(handle));
        var run = f.system.activation(handle);
        assertTrue(helper, "and is still running", run != null && !run.hasEnded());

        assertTrue(helper, "the graph owns the event", run.callCustomScriptEvent(EVENT_NAME, null));
        assertEq(helper, "and ran it", 1f, f.system.attribute(MARK_EVENTS), EPS);

        run.end(true);

        assertTrue(helper, "it still says it owns the event", run.callCustomScriptEvent(EVENT_NAME, null));
        assertEq(helper, "but did not run it a second time", 1f, f.system.attribute(MARK_EVENTS), EPS);
        assertTrue(helper, "and an event it never had is still no", !run.callCustomScriptEvent("NoSuchEvent", null));
        helper.succeed();
    }

    /**
     * An ability graph's Call Custom Script Event with nothing wired to its target calls the ability's own event — as a
     * Blueprint ability calls a custom event on itself (doc 52 §4.6 ②) — not the body's scripts, which do not declare it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anUnaimedCallRunsTheAbilitysOwnEvent(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel event = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 400));
        setOption(event, "name", EVENT_NAME);
        NodeModel eventMark = addApplyEffectToSelf(model, new Vector2f(300, 400));
        setInputConstant(eventMark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, event, "next", eventMark, "trigger");
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel call = addNode(model, EsLatentNodes.CallCustomScriptEvent.class, new Vector2f(200, 0));
        setOption(call, EsLatentNodes.CallCustomScriptEvent.EVENT_OPTION, EVENT_NAME);
        wire(model, activate, "next", call, "trigger");
        Fixture f = fixtureWith(helper, model.serializeNBT(Platform.getFrozenRegistry()));
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "it activated", f.system.tryActivateAbility(handle));
        assertEq(helper, "its own event ran, once", 1f, f.system.attribute(MARK_EVENTS), EPS);
        helper.succeed();
    }

    /**
     * <b>Granted, activated, the graph ran, and something changed because of it.</b>
     *
     * <p>⚠️ The last two assertions are the ones the old shape could not make: the ability's
     * <b>own</b> {@code On End Ability} ran, and it ran as a completion rather than a cancellation.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityRunsItsOwnGraphAndItsGraphChangesTheWorld(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        assertEq(helper, "nothing has swung yet", 20f, health(f), EPS);
        assertTrue(helper, "the activation is accepted", f.system.tryActivateAbility(handle));

        assertEq(helper, "and the graph took exactly one health", 19f, health(f), EPS);
        assertEq(helper, "its On End ran once", 1f, ends(f), EPS);
        assertEq(helper, "and not as a cancellation", 0f, cancellations(f), EPS);
        assertTrue(
                helper,
                "leaving the grant ready again",
                !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>Every node an ability graph was authored with survives the round trip.</b>
     *
     * <p>LDLib2 resolves a saved node by fully-qualified class name against the graph type's support
     * list and <b>silently drops</b> anything missing — so an ability graph whose type forgot to
     * include the script library would load as its entry node and nothing else, activate happily,
     * and do nothing. That failure is indistinguishable from every other "nothing happened" in this
     * layer, and it is one assertion away.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityGraphSurvivesBeingSavedAndLoaded(GameTestHelper helper) {
        CompoundTag saved = abilityGraph(0.5f, true);
        var runner = com.lowdragmc.entitystudio.runtime.script.EsScriptRunner.of(saved, EsAbilityGraph::new);
        assertTrue(helper, "it loaded", runner != null);
        // OnActivate, Commit, Branch, Delay, ApplyEffect, EndSelf,
        // CustomScriptEvent, ApplyEffect,
        // OnEnd, ApplyEffect, Branch, ApplyEffect
        assertEq(
                helper,
                "with every node it was authored with",
                12,
                runner.graph().graphModel.getNodeModels().size());
        assertEq(
                helper,
                "including its entry",
                1,
                runner.graph().entriesOf(EsAbilityGraphNodes.OnActivate.class).size());
        assertEq(
                helper,
                "and the wait, which is a script function in an ability graph",
                1,
                runner.graph().entriesOf(MemberNodes.CallLatent.class).size());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>The ability waits, and while it waits it is running and has done nothing.</b>
     *
     * <p>This is the assertion that separates an ability from a function call, and the one the first
     * cut of this layer structurally could not make: the wait is a node inside the ability's own
     * graph, resumed through the activation. The middle reading — running, no damage — is the whole
     * point; without it a cast time would be indistinguishable from an instant hit.
     */
    /**
     * <b>A wait started after the ability ended is let go as it starts</b> — {@code End Ability} then a {@code Delay}:
     * the end swept the waits already, and one kept after it would be held by nothing, counting on a dead activation.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitStartedAfterTheAbilityEndedIsLetGo(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(200, 0));
        wire(model, activate, "next", end, "trigger");
        NodeModel wait = addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(400, 0));
        setInputConstant(wait, "duration", 1f);
        wire(model, end, "next", wait, "trigger");
        Fixture f = fixtureWith(helper, model.serializeNBT(Platform.getFrozenRegistry()));
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertTrue(helper, "and has ended itself", !f.system.ability(handle).isActive());
        assertEq(
                helper,
                "the Delay after its end left no timer counting",
                0,
                f.system.owner().tree().timers().size());
        helper.succeed();
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityWaitsInsideItsOwnGraph(GameTestHelper helper) {
        Fixture f = perActorFixture(helper, 0.5f, true);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        assertTrue(
                helper,
                "and is still running, because it is winding up",
                f.system.ability(handle).isActive());
        // ⚠️ "Active" alone would also be true of an ability whose graph stopped at a dead end. The
        // pending wait is what says the wind-up is a wind-up.
        var running = f.system.activation(handle);
        assertTrue(helper, "there is an activation on the body", running != null);
        assertTrue(helper, "which is waiting on something", running.isWaiting());
        assertEq(
                helper,
                "the wait is a timer on the body's tree",
                1,
                f.system.owner().tree().timers().size());
        // ⚠️⚠️ And that tree is the one the entity ticks. This is not a tautology and it is here
        // because it was false: the fixture used to adopt the body into a SECOND PrefabInstance to
        // give it a library, and nothing advances a detached tree's timers — so the wind-up above
        // waited for ever while every other assertion in the file stayed green.
        assertTrue(
                helper,
                "which is the tree the entity ticks",
                f.system.owner().tree()
                        == com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime.instance(
                                f.pig, MoverPrefabs.MOUNT));
        assertEq(helper, "with nothing hurt yet", 20f, health(f), EPS);
        assertEq(helper, "and no end yet", 0f, ends(f), EPS);
        // ⚠️ A press during the wind-up is refused — a Per Actor ability's rule, the same as a mashed key's, and the
        // reason "it is still running" has to be true for a wait rather than only for a stuck ability.
        assertTrue(helper, "a second press during the wind-up is refused", !f.system.tryActivateAbility(handle));

        ticks(f.pig, 14); // 0.5 s is ten ticks; a few more for the resume to land
        // ⚠️ Before the damage: "the wait finished" and "the chain after it ran" are two claims,
        // and only asserting the second cannot tell a stopped clock from a broken wire.
        assertTrue(helper, "the wind-up finished", !running.isWaiting());
        assertEq(helper, "then it lands", 19f, health(f), EPS);
        assertEq(helper, "exactly once", 1f, ends(f), EPS);
        assertTrue(helper, "and it is ready again", !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>Cancelling an ability mid-wind-up takes the wind-up with it</b> — Unreal's
     * {@code bStopWhenAbilityEnds}, and the thing an ability's waits have to belong to an activation
     * <i>for</i>.
     *
     * <p>The reading that matters is the one taken after the wait would have finished: no damage,
     * ever. A timer owned by the character rather than by the activation delivers the payoff of a
     * cancelled cast a moment later, which is a bug that looks like a balance complaint.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void cancellingAnAbilityTakesItsPendingWaitWithIt(GameTestHelper helper) {
        Fixture f = fixture(helper, 0.5f, true);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        f.system.tryActivateAbility(handle);
        ticks(f.pig, 2);

        assertTrue(helper, "it is winding up", f.system.ability(handle).isActive());
        var running = f.system.activation(handle);
        assertTrue(helper, "with an activation waiting", running != null && running.isWaiting());
        assertTrue(helper, "and cancelling it succeeds", f.system.endAbility(handle, true));
        assertEq(helper, "its On End ran", 1f, ends(f), EPS);
        assertEq(helper, "as a cancellation", 1f, cancellations(f), EPS);

        // ⚠️⚠️ Two separate claims, and a mutation survived because only the second was asserted:
        // the pending timer is CLEARED (it does not sit in the tree's timer list for ever, firing
        // into nothing), and a resume that does arrive is REFUSED. Either one alone stops the cast
        // landing, which is why "the cast never landed" passes with either one broken.
        assertEq(
                helper,
                "the wait was taken off the tree's clock",
                0,
                f.system.owner().tree().timers().size());
        assertTrue(helper, "and the activation says it is no longer waiting", !running.isWaiting());

        ticks(f.pig, 20); // well past when the wind-up would have finished
        assertEq(helper, "and the cast never landed", 20f, health(f), EPS);
        assertEq(helper, "nor did the end run twice", 1f, ends(f), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A body that stops takes its running abilities with it</b> — Unreal's {@code DestroyActiveState}: what a
     * run put in the world (a target actor, a reticle, a pushed mapping context) is not on the tree and would outlive
     * it, and its {@code On End} is where the graph takes it back.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilitySystemThatStopsCancelsWhatIsRunning(GameTestHelper helper) {
        Fixture f = fixture(helper, 0.5f, true);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        f.system.tryActivateAbility(handle);
        ticks(f.pig, 2);
        var running = f.system.activation(handle);
        assertTrue(
                helper,
                "it is winding up",
                running != null && f.system.ability(handle).isActive());

        f.system.setEnabled(false);
        assertTrue(
                helper,
                "switching the system off ended it",
                running.hasEnded() && !f.system.ability(handle).isActive());
        assertEq(helper, "its On End ran", 1f, ends(f), EPS);
        assertEq(helper, "as a cancellation", 1f, cancellations(f), EPS);
        assertEq(
                helper,
                "and its wait went with it",
                0,
                f.system.owner().tree().timers().size());
        helper.succeed();
    }

    /**
     * ⚠️ <b>A Per Actor ability that is already running is refused</b> — Unreal's rule for one instance per grant
     * ({@code AbilitySystemComponent_Abilities.cpp:1831-1852}), and the reason a mashed key does not restart a swing.
     * This is the assertion a re-entrancy bug fails.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityThatIsStillRunningRefusesToStartAgain(GameTestHelper helper) {
        Fixture f = perActorFixture(helper, 0f, false); // ⚠️ its graph does NOT end it
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "the first activation starts it", f.system.tryActivateAbility(handle));
        assertTrue(
                helper,
                "and it is still running, because its graph never ended it",
                f.system.ability(handle).isActive());

        assertTrue(helper, "so the second is refused", !f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        // ⚠️ 19 and not 18: the graph ran once. A re-entrancy bug lands the damage twice, and this
        // is the reading that says so.
        assertEq(helper, "and the graph did not run a second time", 19f, health(f), EPS);
        assertEq(helper, "with no end at all, because nothing ended it", 0f, ends(f), EPS);
        helper.succeed();
    }

    /** And once its graph ends it, it may run again — the other half of the assertion above. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void endingAnAbilityLetsItRunAgain(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        f.system.tryActivateAbility(handle);
        assertTrue(helper, "its own graph ended it", !f.system.ability(handle).isActive());
        assertEq(helper, "having taken one health", 19f, health(f), EPS);

        assertTrue(helper, "so it runs again", f.system.tryActivateAbility(handle));
        assertEq(helper, "and takes a second", 18f, health(f), EPS);
        assertEq(helper, "with two ends behind it", 2f, ends(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>Two grants of the same ability are two things.</b> A weapon and a trinket may both grant
     * it; revoking one must not take the other away. Same rule as removing a modifier by source.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoGrantsOfOneAbilityAreIndependent(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        int fromWeapon = f.system.grantAbility(f.ability, 1);
        int fromTrinket = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "the handles differ", fromWeapon != fromTrinket);
        assertEq(helper, "and the body has two grants", 2, f.system.abilities().size());

        assertTrue(helper, "dropping the weapon's takes one", f.system.revokeAbility(fromWeapon));
        assertEq(helper, "leaving the other", 1, f.system.abilities().size());
        assertTrue(helper, "which still runs", f.system.tryActivateAbility(fromTrinket));
        assertEq(helper, "once", 19f, health(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>Revoking a running ability ends it</b>, so that nothing it had claimed is left held by a grant nothing
     * can reach any more — and <b>not</b> as a cancellation: Unreal's {@code OnRemoveAbility} ends every running
     * instance with {@code bWasCancelled = false} ({@code AbilitySystemComponent_Abilities.cpp:645-650}). Every run of
     * it, the two a Per Execution grant has going here.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void revokingARunningAbilityEndsEveryRunOfIt(GameTestHelper helper) {
        Fixture f = fixture(helper, false); // never ends itself
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        f.system.tryActivateAbility(handle);
        f.system.tryActivateAbility(handle);

        AbilitySpec spec = f.system.ability(handle);
        assertEq(helper, "two runs of it are going", 2, spec.activeCount());
        assertTrue(helper, "and revoking it succeeds", f.system.revokeAbility(handle));
        assertTrue(helper, "having ended them on the way out", !spec.isActive());
        assertEq(helper, "which their On End saw, each", 2f, ends(f), EPS);
        assertEq(helper, "⚠️ not as cancellations", 0f, cancellations(f), EPS);
        assertTrue(helper, "and it is gone", f.system.ability(handle) == null);
        assertTrue(
                helper,
                "with nothing of it running",
                f.system.activations(handle).isEmpty());
        helper.succeed();
    }

    // ---- instancing (doc 33 §35.1): what an ability runs on ------------------------------------

    /**
     * ⭐ <b>A Per Execution ability runs again beside itself</b> — Unreal's default ({@code GameplayAbility.cpp:102}):
     * a new instance for every activation, and nothing refuses a second while the first runs — only a Per Actor one is
     * asked whether it is already active ({@code AbilitySystemComponent_Abilities.cpp:1831}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPerExecutionAbilityRunsAgainBesideItself(GameTestHelper helper) {
        Fixture f = fixture(helper, false); // never ends itself
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "the first press starts it", f.system.tryActivateAbility(handle));
        var first = f.system.activation(handle);
        assertTrue(helper, "⭐ the second starts another", f.system.tryActivateAbility(handle));
        var second = f.system.activation(handle);
        assertTrue(helper, "on a second instance", first != null && second != null && first != second);
        assertEq(helper, "both running", 2, f.system.activations(handle).size());
        assertEq(helper, "the grant counts them", 2, f.system.ability(handle).activeCount());
        assertEq(helper, "each graph ran", 18f, health(f), EPS);
        assertTrue(helper, "and no instance is kept for the grant", f.system.primaryInstance(handle) == null);

        assertTrue(helper, "one ends", first.end(false));
        assertTrue(helper, "the other goes on", f.system.activations(handle).equals(java.util.List.of(second)));
        assertTrue(
                helper,
                "so the grant is still running",
                f.system.ability(handle).isActive());
        assertTrue(helper, "and ending the grant ends the rest", f.system.endAbility(handle));
        assertEq(helper, "two ends in all", 2f, ends(f), EPS);
        assertTrue(
                helper,
                "nothing left of it",
                !f.system.ability(handle).isActive()
                        && f.system.activations(handle).isEmpty());
        helper.succeed();
    }

    /**
     * And each run holds its own {@code ActivationOwnedTags} — Unreal adds them per instance in {@code PreActivate}
     * ({@code GameplayAbility.cpp:990}) and takes them off per instance in {@code EndAbility} ({@code :870}): the tag
     * stays while either run does.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void eachRunOfAPerExecutionAbilityHoldsItsOwnTags(GameTestHelper helper) {
        Fixture f = fixtureWith(
                helper,
                abilityGraph(0f, false),
                AbilitySettings.of(null, null, GameplayTagContainer.parse(CASTING), null, null, "", ""));
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        GameplayTag casting = GameplayTag.of(CASTING);
        f.system.tryActivateAbility(handle);
        f.system.tryActivateAbility(handle);
        assertEq(helper, "two runs, two counts of the tag", 2, f.system.tagCount(casting));

        f.system.activations(handle).get(0).end(false);
        assertEq(helper, "one ended: the other still holds it", 1, f.system.tagCount(casting));
        f.system.activations(handle).get(0).end(true);
        assertEq(helper, "both ended: gone", 0, f.system.tagCount(casting));
        helper.succeed();
    }

    /** Whether a run before this one happened on the same instance — false until a run sets it. */
    private static final String SEEN_VAR = "seen";

    /**
     * <b>An ability that remembers</b> — a mark when a run finds what a run before it left.
     *
     * <pre>
     *   [Activate] → Branch(seen) ─true→ Apply Effect(eventMark) ─┐
     *                             └false─────────────────────────┴→ seen = true → End Ability
     * </pre>
     */
    private static CompoundTag remembersGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        VariableDeclarationModelBase seen =
                (VariableDeclarationModelBase) model.createVariable(SEEN_VAR, Boolean.class, false, VariableKind.LOCAL);
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel branch = addNode(model, BranchNode.class, new Vector2f(240, 0));
        wire(model, activate, "next", branch, "in");
        model.createWire(
                port(branch, "cond", true),
                model.createVariableNode(seen, new Vector2f(0, 160), null, null).getOutputPort());
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(480, -160));
        setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, branch, "trueExec", mark, "trigger");
        // ⚠️ true written as Not(false) — the graph's way of writing a bool literal into a variable's own type
        NodeModel literal = addNode(model, NotNode.class, new Vector2f(720, 160));
        setInputConstant(literal, "in", false);
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(720, 0));
        setOption(set, "varName", SEEN_VAR);
        wire(model, literal, "out", set, "value");
        wire(model, mark, "next", set, "trigger");
        wire(model, branch, "falseExec", set, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(960, 0));
        wire(model, set, "next", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐ <b>A Per Actor ability is one instance, made as it is granted, and keeps what its graph holds</b> —
     * Unreal's "State is saved between activations" ({@code GameplayAbilityTypes.h:48-49}): its instance is made by
     * {@code GiveAbility} ({@code AbilitySystemComponent_Abilities.cpp:550-556}) and every activation runs it again.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPerActorAbilityKeepsItsGraphsVariablesBetweenRuns(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, remembersGraph(), PER_ACTOR);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        var kept = f.system.primaryInstance(handle);
        assertTrue(helper, "its instance is made as it is granted", kept != null);
        assertTrue(
                helper,
                "and waits, not running",
                kept.hasEnded() && !f.system.ability(handle).isActive());

        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertEq(helper, "the first run found nothing left", 0f, resumes(f), EPS);
        assertTrue(helper, "and runs again", f.system.tryActivateAbility(handle));
        assertEq(helper, "⭐ the second found what the first left", 1f, resumes(f), EPS);
        assertTrue(helper, "on the same instance", f.system.primaryInstance(handle) == kept);
        assertTrue(
                helper,
                "which waits again",
                kept.hasEnded() && !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /** And a Per Execution one starts every run from its defaults — Unreal's "no state is saved between execution". */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPerExecutionAbilityStartsEveryRunFromItsDefaults(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, remembersGraph());
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "nothing is kept for the grant", f.system.primaryInstance(handle) == null);

        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertTrue(helper, "and runs again", f.system.tryActivateAbility(handle));
        assertEq(helper, "neither run found anything left", 0f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * <b>A Per Actor ability that retriggers ends its run and runs its one instance again</b> — Unreal's "Ending %s
     * prematurely to retrigger": an end, replicated, not a cancel ({@code AbilitySystemComponent_Abilities.cpp:1835-1844}).
     * A Per Execution ability does not read the switch: it simply runs again beside the first.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPerActorAbilityRetriggersOnItsOneInstance(GameTestHelper helper) {
        Fixture f = fixtureWith(
                helper,
                abilityGraph(0f, false),
                AbilitySettings.NONE.withNet(PER_ACTOR.net().withRetriggerInstancedAbility(true)));
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        var kept = f.system.primaryInstance(handle);

        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertTrue(helper, "and, pressed again, starts over", f.system.tryActivateAbility(handle));
        assertEq(helper, "the first run ended", 1f, ends(f), EPS);
        assertEq(helper, "⚠️ not cancelled", 0f, cancellations(f), EPS);
        assertEq(helper, "both graphs ran", 18f, health(f), EPS);
        assertTrue(
                helper, "on its one instance, running again", f.system.activation(handle) == kept && !kept.hasEnded());
        assertEq(helper, "one run at a time", 1, f.system.ability(handle).activeCount());
        helper.succeed();
    }

    /**
     * <b>A run of a graph that is no longer wanted does not run</b> — what keeps a chain one run of a Per Actor
     * instance asked for, still queued behind the run under way, from going on in the run after it
     * ({@code ScriptContext.whileLive}, which an ability's every context carries for its own run).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunNoLongerWantedDoesNotRun(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, remembersGraph(), PER_ACTOR);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        var runner = f.system.primaryInstance(handle).runner();
        var entries = runner.graph().entriesOf(EsAbilityGraphNodes.OnActivate.class);

        runner.execute(
                com.lowdragmc.entitystudio.runtime.script.ScriptContext.standalone(null, 0f)
                        .whileLive(() -> false),
                entries);
        assertTrue(helper, "a run nobody wants any more did nothing", !Boolean.TRUE.equals(runner.variable(SEEN_VAR)));
        runner.execute(com.lowdragmc.entitystudio.runtime.script.ScriptContext.standalone(null, 0f), entries);
        assertTrue(helper, "the same run, wanted, did", Boolean.TRUE.equals(runner.variable(SEEN_VAR)));
        helper.succeed();
    }

    /**
     * What a test graph can call to do what no author would draw — fixtures, as {@code ScriptMembersGameTest}'s are,
     * left out of what is shipped and translated.
     */
    public static final class Probes {

        private Probes() {}

        /**
         * Calls the ability's own {@code Ping} — which runs there and then, inside the run under way — then ends the run
         * and starts the ability again.
         */
        @ScriptCallable
        public static void pingEndAndRestart(com.lowdragmc.entitystudio.runtime.script.ScriptContext context) {
            if (context.latent() instanceof AbilityActivation run) {
                run.callCustomScriptEvent(EVENT_NAME, null);
                run.end(false);
                run.system().tryActivateAbility(run.spec().handle());
            }
        }

        /**
         * A wait that finishes as it starts — its {@code Completed} comes back queued behind the run under way, as a
         * latent action's does on a tick of its own in Unreal — then ends the run and starts the ability again: a chain
         * the first run asked for is still waiting when the second one begins.
         */
        @ScriptCallable
        public static void waitEndAndRestart(com.lowdragmc.entitystudio.runtime.script.LatentInfo latent) {
            com.lowdragmc.entitystudio.runtime.script.LatentAction done = () -> {};
            latent.start(done);
            latent.finish(done);
            if (latent.host() instanceof AbilityActivation run) {
                run.end(false);
                run.system().tryActivateAbility(run.spec().handle());
            }
        }

        /** Ends the run, starts the ability again, and ends that run — if it is still going — once its start returns. */
        @ScriptCallable
        public static void restartAndEndAtOnce(com.lowdragmc.entitystudio.runtime.script.ScriptContext context) {
            if (context.latent() instanceof AbilityActivation run) {
                run.end(false);
                run.system().tryActivateAbility(run.spec().handle());
                run.end(false); // the one instance, in the run just begun
            }
        }

        /** Ends the run and starts the ability again. */
        @ScriptCallable
        public static void endAndRestart(com.lowdragmc.entitystudio.runtime.script.ScriptContext context) {
            if (context.latent() instanceof AbilityActivation run) {
                run.end(false);
                run.system().tryActivateAbility(run.spec().handle());
            }
        }

        /** Puts {@link #FIRED_INSIDE} on the run's body — told to whatever listens, from inside the run under way. */
        @ScriptCallable
        public static void holdTag(com.lowdragmc.entitystudio.runtime.script.ScriptContext context) {
            if (context.latent() instanceof AbilityActivation run) {
                run.system().addLooseTag(GameplayTag.of(FIRED_INSIDE));
            }
        }

        /** Waits for nothing — its wait finishes as it starts, so its {@code Completed} comes back queued behind the run. */
        @ScriptCallable
        public static void waitForNothing(com.lowdragmc.entitystudio.runtime.script.LatentInfo latent) {
            com.lowdragmc.entitystudio.runtime.script.LatentAction done = () -> {};
            latent.start(done);
            latent.finish(done);
        }
    }

    /**
     * <pre>
     *   [Activate] → Sequence ─1→ {@code first} ─(Completed, for a wait)→ Apply Effect(eventMark)
     *                         └2→ {@code then}: End Ability, or a broken node
     *   [Ping]     → Apply Effect(eventMark)
     *   [On End]   → Apply Effect(endMark)
     * </pre>
     */
    private static CompoundTag twoStepGraph(String first, boolean thenBreak) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel both =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.SequenceNode.class, new Vector2f(240, 0));
        wire(model, activate, "next", both, "in");
        NodeModel step = addFunction(model, Probes.class, first, new Vector2f(480, -120));
        wire(model, both, com.lowdragmc.kilagraph.graph.core.PortIds.out(1), step, MemberNodes.TRIGGER);
        if ("waitForNothing".equals(first)) {
            NodeModel mark = addApplyEffectToSelf(model, new Vector2f(720, -120));
            setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
            wire(model, step, MemberNodes.COMPLETED, mark, "trigger");
        }
        if (thenBreak) {
            wire(model, both, com.lowdragmc.kilagraph.graph.core.PortIds.out(2), brokenBranch(model, 720, 120), "in");
        } else {
            NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(480, 120));
            wire(model, both, com.lowdragmc.kilagraph.graph.core.PortIds.out(2), end, "trigger");
        }
        NodeModel ping = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 400));
        setOption(ping, "name", EVENT_NAME);
        NodeModel pinged = addApplyEffectToSelf(model, new Vector2f(300, 400));
        setInputConstant(pinged, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, ping, "next", pinged, "trigger");
        NodeModel ended = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 600));
        NodeModel endMark = addApplyEffectToSelf(model, new Vector2f(300, 600));
        setInputConstant(endMark, EFFECT_CLASS_PIN, END_MARK_REF);
        wire(model, ended, "next", endMark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐ <b>A wait that comes back after its run ended is dropped</b> — its wait finished inside the run and came back
     * queued behind it, and the rest of that run ended the ability first. Unreal removes an ability's latent actions as
     * it ends ({@code GameplayAbility.cpp:828-836}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aWaitThatComesBackAfterItsRunEndedIsDropped(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, twoStepGraph("waitForNothing", false), PER_ACTOR);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertEq(helper, "and ended itself", 1f, ends(f), EPS);
        assertEq(helper, "⭐ the wait that came back after the end went on to nothing", 0f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * <pre>
     *   [Activate] → Bind Event(On Tag Changed, tag = test.fired_inside) ─Then→ holdTag ─→ End Ability, or nothing
     *                  └On Fired→ Apply Effect(eventMark)
     *   [On End]   → Apply Effect(endMark)
     * </pre>
     */
    private static CompoundTag firedInsideGraph(boolean thenEnd) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel bind = addNode(model, EsDelegateNodes.BindEvent.class, new Vector2f(240, 0));
        setOption(bind, EsDelegateNodes.EVENT_OPTION, AbilitySystemComponent.ON_TAG_CHANGED.id());
        setFilter(bind, "tag", FIRED_INSIDE);
        wire(model, activate, "next", bind, "trigger");
        NodeModel hold = addFunction(model, Probes.class, "holdTag", new Vector2f(480, 0));
        wire(model, bind, "next", hold, MemberNodes.TRIGGER);
        if (thenEnd) {
            NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(720, 0));
            wire(model, hold, MemberNodes.NEXT, end, "trigger");
        }
        NodeModel fired = addApplyEffectToSelf(model, new Vector2f(480, 200));
        setInputConstant(fired, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, bind, EsDelegateNodes.ON_FIRED, fired, "trigger");
        NodeModel ended = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 400));
        NodeModel endMark = addApplyEffectToSelf(model, new Vector2f(300, 400));
        setInputConstant(endMark, EFFECT_CLASS_PIN, END_MARK_REF);
        wire(model, ended, "next", endMark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐ <b>A firing set off inside its run runs there and then</b> — a {@code Bind Event}'s {@code On Fired} told by a tag
     * the run's own flow adds runs inside that broadcast ({@link AbilityActivation#resumeNow}), as Unreal's VM runs a
     * delegate's bound event, so before the {@code End Ability} the flow goes on to (doc 33 §35.6): it arrives whether
     * the flow then ends the ability or not.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFiringSetOffInsideItsRunRunsThereAndThen(GameTestHelper helper) {
        Fixture going = fixtureWith(helper, firedInsideGraph(false));
        ticks(going.pig, 2);
        int handle = going.system.grantAbility(going.ability, 1);
        assertTrue(helper, "it runs", going.system.tryActivateAbility(handle));
        assertEq(helper, "with the run still going, the firing set off inside it arrived", 1f, resumes(going), EPS);
        going.pig.discard();

        Fixture ending = fixtureWith(helper, firedInsideGraph(true));
        ticks(ending.pig, 2);
        handle = ending.system.grantAbility(ending.ability, 1);
        assertTrue(helper, "it runs", ending.system.tryActivateAbility(handle));
        assertEq(helper, "and ends itself", 1f, ends(ending), EPS);
        assertEq(helper, "⭐ the firing ran before the End Ability after it", 1f, resumes(ending), EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>A custom event the run calls on itself runs there and then</b>, as Unreal's call of a custom event runs its
     * chain before it returns: the first run of a Per Actor instance calls its own {@code Ping}, ends and starts again —
     * the Ping has run by then, so it is the first run's; queued behind the flow, it would have gone with that run.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCustomEventTheRunCallsOnItselfRunsThereAndThen(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, secondRunGraph("pingEndAndRestart"), PER_ACTOR);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertEq(helper, "both runs ended — the first by the probe, the second by itself", 2f, ends(f), EPS);
        assertEq(
                helper,
                "⭐ the first run's Ping ran before it ended, and the second run's mark after",
                2f,
                resumes(f),
                EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A flow that breaks loses only itself</b>: what it queued behind it still runs — the wait it set off, which
     * finished at once and came back queued. A runner that retired at the first throw cleared the queue with it.
     * (Unreal's Blueprint VM loses less still: it goes on past a runtime error in the same flow, which a KilaGraph node
     * that throws cannot.)
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFlowThatBreaksLosesOnlyItself(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, twoStepGraph("waitForNothing", true), PER_ACTOR);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertTrue(
                helper,
                "and its flow broke, so nothing ended it",
                f.system.ability(handle).isActive());
        assertEq(helper, "nothing got past the broken node", 0f, pastBroken(f), EPS);
        assertEq(helper, "⭐ the wait it set off before breaking still came back", 1f, resumes(f), EPS);
        assertTrue(helper, "it is ended from outside", f.system.endAbility(handle));
        assertEq(helper, "with its On End", 1f, ends(f), EPS);
        helper.succeed();
    }

    /**
     * <pre>
     *   [Activate]       → Commit Ability → End Ability
     *   [Commit Execute] → {@code commitStep}: Branch(Is Ability Ending) ─false→ Apply Effect(eventMark), or a broken node
     *   [On End]         → Apply Effect(endMark)
     * </pre>
     */
    private static CompoundTag commitThenEndGraph(boolean commitBreaks) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel commit = addFunction(model, AbilityActivation.class, "commitAbility", new Vector2f(240, 0));
        wire(model, activate, "next", commit, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(480, 0));
        wire(model, commit, "next", end, "trigger");
        NodeModel executed = addNode(model, EsAbilityGraphNodes.OnCommitExecute.class, new Vector2f(0, 300));
        if (commitBreaks) {
            wire(model, executed, "next", brokenBranch(model, 480, 300), "in");
        } else {
            NodeModel ending = addFunction(model, AbilityActivation.class, "isAbilityEnding", new Vector2f(240, 460));
            NodeModel which = addNode(model, BranchNode.class, new Vector2f(240, 300));
            wire(model, executed, "next", which, "in");
            wire(model, ending, MemberNodes.RESULT, which, "cond");
            NodeModel mark = addApplyEffectToSelf(model, new Vector2f(480, 300));
            setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
            wire(model, which, "falseExec", mark, "trigger");
        }
        NodeModel ended = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 600));
        NodeModel endMark = addApplyEffectToSelf(model, new Vector2f(300, 600));
        setInputConstant(endMark, EFFECT_CLASS_PIN, END_MARK_REF);
        wire(model, ended, "next", endMark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>On Commit Execute runs inside the commit</b> — Unreal calls {@code K2_CommitExecute} from inside
     * {@code CommitAbility} ({@code GameplayAbility.cpp:600-606}), before the flow that committed goes on to end it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void commitExecuteRunsInsideTheCommit(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, commitThenEndGraph(false), PER_ACTOR);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertEq(helper, "and ended", 1f, ends(f), EPS);
        assertEq(helper, "⭐ its Commit Execute ran while it was not yet ending", 1f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A Commit Execute that breaks does not cost the run its On End</b> — it runs nested inside the flow that
     * committed, and a runner that retired at its throw skipped the end that flow then reached.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBrokenCommitExecuteDoesNotCostTheEnd(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, commitThenEndGraph(true), PER_ACTOR);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertEq(helper, "its On Commit Execute broke: nothing got past the broken node", 0f, pastBroken(f), EPS);
        assertEq(helper, "⭐ its On End still ran", 1f, ends(f), EPS);
        assertTrue(helper, "and it is over", !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * <b>A node that throws</b>, as one an author left broken does — a {@code Branch} on the first of an empty list,
     * which a script function's throw would not be: a function that throws is dropped and the flow goes on, while a
     * node of the graph's own that throws stops the flow it is in (an ability's runner goes on with its other flows).
     * Both its ways out mark that the flow got past it ({@link #pastBroken}), which it does not if it broke.
     *
     * @return the branch, to wire an exec pin into
     */
    private static NodeModel brokenBranch(CustomGraphModelImpl model, float x, float y) {
        NodeModel first = addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.list.ListGetNode.class, new Vector2f(x - 240, y + 160));
        setOption(
                first, "type", com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandles.BOOL.getIdentification());
        NodeModel branch = addNode(model, BranchNode.class, new Vector2f(x, y));
        wire(model, first, "value", branch, "cond");
        NodeModel past = addApplyEffectToSelf(model, new Vector2f(x + 240, y));
        setInputConstant(past, EFFECT_CLASS_PIN, PAST_BROKEN_MARK_REF);
        wire(model, branch, "trueExec", past, "trigger");
        wire(model, branch, "falseExec", past, "trigger");
        return branch;
    }

    /** How many flows got past a {@link #brokenBranch}. */
    private static float pastBroken(Fixture f) {
        return f.system.attribute(MARK_PAST_BROKEN);
    }

    /**
     * <pre>
     *   [Activate] → Branch(seen) ─false→ seen = true → {@code then}, or a broken node when it is empty
     *                             └true──→ Apply Effect(eventMark) → End Ability
     *   [Ping]     → Apply Effect(eventMark)
     *   [On End]   → Apply Effect(endMark)
     * </pre>
     *
     * @param then the probe the first run calls; empty for one that throws
     */
    private static CompoundTag secondRunGraph(String then) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        VariableDeclarationModelBase seen =
                (VariableDeclarationModelBase) model.createVariable(SEEN_VAR, Boolean.class, false, VariableKind.LOCAL);
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel branch = addNode(model, BranchNode.class, new Vector2f(240, 0));
        wire(model, activate, "next", branch, "in");
        model.createWire(
                port(branch, "cond", true),
                model.createVariableNode(seen, new Vector2f(0, 160), null, null).getOutputPort());
        NodeModel literal = addNode(model, NotNode.class, new Vector2f(480, 160));
        setInputConstant(literal, "in", false);
        NodeModel set = addNode(model, SetVarNode.class, new Vector2f(480, 0));
        setOption(set, "varName", SEEN_VAR);
        wire(model, literal, "out", set, "value");
        wire(model, branch, "falseExec", set, "trigger");
        NodeModel probe = then.isEmpty()
                ? brokenBranch(model, 720, 0)
                : addFunction(model, Probes.class, then, new Vector2f(720, 0));
        wire(model, set, "next", probe, then.isEmpty() ? "in" : "trigger");
        if (then.startsWith("wait")) {
            // what its wait comes back to
            NodeModel back = addApplyEffectToSelf(model, new Vector2f(960, 0));
            setInputConstant(back, EFFECT_CLASS_PIN, EVENT_MARK_REF);
            wire(model, probe, MemberNodes.COMPLETED, back, "trigger");
        }
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(480, -200));
        setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, branch, "trueExec", mark, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(720, -200));
        wire(model, mark, "next", end, "trigger");

        NodeModel ping = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 400));
        setOption(ping, "name", EVENT_NAME);
        NodeModel pinged = addApplyEffectToSelf(model, new Vector2f(300, 400));
        setInputConstant(pinged, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, ping, "next", pinged, "trigger");

        NodeModel ended = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 600));
        NodeModel endMark = addApplyEffectToSelf(model, new Vector2f(300, 600));
        setInputConstant(endMark, EFFECT_CLASS_PIN, END_MARK_REF);
        wire(model, ended, "next", endMark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐ <b>A chain one run of a Per Actor instance asked for does not go on in the next run</b> — the first run's wait
     * finishes as it starts (its {@code Completed} queued behind the flow it is in), and the run ends and starts again;
     * when the queue drains the instance is in its second run, and the first run's {@code Completed} is not run as the
     * second's.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aChainTheLastRunAskedForDoesNotGoOnInTheNext(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, secondRunGraph("waitEndAndRestart"), PER_ACTOR);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertEq(helper, "both runs ended — the first by the probe, the second by itself", 2f, ends(f), EPS);
        assertEq(
                helper,
                "⭐ the second run found the first's mark, and the first run's wait went with its run",
                1f,
                resumes(f),
                EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>A run started from inside its own instance's flow starts there and then</b> — Unreal's
     * {@code CallActivateAbility} is {@code PreActivate} and then {@code ActivateAbility}, before it returns
     * ({@code GameplayAbility.cpp:1020-1024}): the new run's start runs whole before the flow that started it goes on —
     * here, to end it, which finds it already over.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunStartedFromInsideItsOwnFlowStartsThereAndThen(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, secondRunGraph("restartAndEndAtOnce"), PER_ACTOR);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertEq(helper, "both runs ended", 2f, ends(f), EPS);
        assertEq(helper, "⭐ and the second started — found the first's mark, and ended itself", 1f, resumes(f), EPS);
        assertTrue(helper, "nothing is left running", !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * <pre>
     *   [Should Respond To Event] → Branch(magnitude &lt; 1) ─true→ a broken node
     *                                                      └false→ Return(true)
     *   [Activate]                → Apply Effect(eventMark) → End Ability
     * </pre>
     */
    private static CompoundTag carefulGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel asked = addNode(model, EsAbilityGraphNodes.ShouldRespondToEvent.class, new Vector2f(0, 400));
        NodeModel event = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addBreak(
                model, GameplayEventData.class, new Vector2f(0, 560));
        wire(model, asked, "payload", event, MemberNodes.STRUCT);
        NodeModel small = addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.compare.LessThanNode.class, new Vector2f(240, 560));
        wire(model, event, "eventMagnitude", small, "a");
        setInputConstant(small, "b", 1f);
        NodeModel which = addNode(model, BranchNode.class, new Vector2f(240, 400));
        wire(model, asked, "next", which, "in");
        wire(model, small, "out", which, "cond");
        wire(model, which, "trueExec", brokenBranch(model, 720, 300), "in");
        NodeModel yes = addNode(model, EsAbilityGraphNodes.ReturnNode.class, new Vector2f(480, 480));
        setInputConstant(yes, "returnValue", true);
        wire(model, which, "falseExec", yes, "trigger");
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(240, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, activate, "next", mark, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(480, 0));
        wire(model, mark, "next", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⚠️⚠️ <b>A question that throws once does not refuse every event after it</b>. A Per Actor grant is asked on its
     * one instance, and a node that throws used to make that graph's runner give up — which refused every later event
     * for as long as the grant lasted. An ability's runner keeps a failure in its flow.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aQuestionThatThrowsOnceRefusesOnlyThatEvent(GameTestHelper helper) {
        Fixture f = fixtureWith(
                helper,
                carefulGraph(),
                AbilitySettings.triggeredBy(AbilityTrigger.onEvent(EVENT_TAG)).withNet(PER_ACTOR.net()));
        ticks(f.pig, 2);
        f.system.grantAbility(f.ability, 1);
        GameplayTag tag = GameplayTag.of(EVENT_TAG);

        assertEq(
                helper,
                "a small event: the question threw, and it is refused",
                0f,
                f.system.handleGameplayEvent(GameplayEventData.of(tag, null, null, 0f)),
                EPS);
        assertEq(helper, "nothing got past the broken node", 0f, pastBroken(f), EPS);
        assertEq(
                helper,
                "⭐ a big one is asked again, answered, and runs",
                1f,
                f.system.handleGameplayEvent(GameplayEventData.of(tag, null, null, 2f)),
                EPS);
        assertEq(helper, "once", 1f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A Per Actor run whose graph threw still runs its On End, and the next run starts clean</b> — the throw
     * lost the flow it was in, not the runner.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRunThatThrewStillEndsAndTheNextRunsClean(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, secondRunGraph(""), PER_ACTOR);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "it runs", f.system.tryActivateAbility(handle));
        assertTrue(
                helper,
                "and its flow broke off, leaving it running",
                f.system.ability(handle).isActive());
        assertEq(helper, "because a node of its graph threw: nothing got past it", 0f, pastBroken(f), EPS);
        assertTrue(
                helper,
                "said on this side, for this definition of it",
                com.lowdragmc.entitystudio.core.util.WarnOnce.saidAny("graph-flow-threw-server-" + f.ability.id() + "#"
                        + Integer.toHexString(
                                System.identityHashCode(f.system.ability(handle).def())) + "-"));
        // which lost only that flow, not the runner: what follows runs on it
        assertTrue(helper, "it is ended from outside", f.system.endAbility(handle));
        assertEq(helper, "⭐ its On End still ran", 1f, ends(f), EPS);
        assertTrue(helper, "it runs again", f.system.tryActivateAbility(handle));
        assertEq(helper, "⭐ the second run ran whole: it found the first's mark and ended", 1f, resumes(f), EPS);
        assertEq(helper, "two ends", 2f, ends(f), EPS);
        helper.succeed();
    }

    /**
     * <b>A cancel set spares only the run that is starting</b> — Unreal's {@code RequestingAbility} is one instance
     * ({@code AbilitySystemComponent_Abilities.cpp:1350-1365}): another run of the same Per Execution grant whose asset
     * tags the set names is cancelled like any other.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCancelSetSparesOnlyTheRunStarting(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, abilityGraph(0f, false), gates("", "", "", "", "", SWING_TAG, ""));
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        f.system.tryActivateAbility(handle);
        var first = f.system.activation(handle);
        f.system.tryActivateAbility(handle);
        assertTrue(helper, "the first run was cancelled", first.hasEnded() && first.wasCancelled());
        assertEq(helper, "its On End said so", 1f, cancellations(f), EPS);
        assertTrue(
                helper,
                "⭐ the second, which named it, runs on",
                f.system.activations(handle).size() == 1
                        && f.system.activation(handle) != first
                        && !f.system.activation(handle).hasEnded());
        helper.succeed();
    }

    /**
     * <b>Remove After Activation waits for the last run</b> — Unreal takes the grant away only once nothing of it is
     * active ({@code AbilitySystemComponent_Abilities.cpp:1285-1291}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void removeAfterActivationWaitsForTheLastRun(GameTestHelper helper) {
        Fixture f = fixture(helper, false);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        f.system.tryActivateAbility(handle);
        f.system.tryActivateAbility(handle);
        f.system.setRemoveAbilityOnEnd(handle);

        f.system.activations(handle).get(0).end(false);
        assertTrue(helper, "one run ended: the grant stays while the other runs", f.system.ability(handle) != null);
        f.system.activations(handle).get(0).end(false);
        assertTrue(helper, "⭐ the last ended: it goes", f.system.ability(handle) == null);
        helper.succeed();
    }

    /** <b>Ending a grant ends every run of it</b>, not only the newest. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void endingAGrantEndsEveryRunOfIt(GameTestHelper helper) {
        Fixture f = fixture(helper, false);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        f.system.tryActivateAbility(handle);
        f.system.tryActivateAbility(handle);

        assertTrue(
                helper,
                "both are running when it is ended",
                f.system.activations(handle).size() == 2 && f.system.endAbility(handle));
        assertEq(helper, "⭐ two ends", 2f, ends(f), EPS);
        assertTrue(helper, "nothing left", !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A Per Actor ability that its own owned tag triggers does not start over itself as it starts</b>. Its tag
     * goes on before its body runs and starts it again from inside its own start — a retriggering one would end the
     * run being set up and run the instance a second time on top of it. Unreal finds the grant inactive there
     * ({@code ActiveCount++} comes last) and does run it twice; here it is refused.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityItsOwnTagTriggersDoesNotStartOverItself(GameTestHelper helper) {
        String self = "state.self_triggered";
        AbilitySettings settings = AbilitySettings.of(
                        GameplayTagContainer.parse(SWING_TAG),
                        null,
                        GameplayTagContainer.parse(self),
                        null,
                        null,
                        "",
                        "")
                .withTriggers(java.util.List.of(AbilityTrigger.onTagAdded(self)))
                .withNet(PER_ACTOR.net().withRetriggerInstancedAbility(true));
        Fixture f = fixtureWith(helper, abilityGraph(0f, false), settings);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        assertEq(helper, "⭐ nothing ended — the run being set up was not ended under itself", 0f, ends(f), EPS);
        assertEq(helper, "one run", 1, f.system.ability(handle).activeCount());
        assertEq(helper, "its graph ran once", 19f, health(f), EPS);
        assertEq(helper, "and the tag is held once", 1, f.system.tagCount(GameplayTag.of(self)));
        helper.succeed();
    }

    /** <b>The instancing policy is saved</b>, by name; one left at the default writes nothing. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theInstancingPolicyIsSaved(GameTestHelper helper) {
        CompoundTag written = com.lowdragmc.entitystudio.runtime.asset.AbilityCodec.writeSettings(PER_ACTOR);
        AbilitySettings back = com.lowdragmc.entitystudio.runtime.asset.AbilityCodec.readSettings(written);
        assertTrue(helper, "⭐ it came back", back.net().instancedPerActor() && back.equals(PER_ACTOR));
        assertEq(
                helper,
                "by name",
                "INSTANCED_PER_ACTOR",
                written.getCompound("net").getString("instancing"));
        CompoundTag bare = com.lowdragmc.entitystudio.runtime.asset.AbilityCodec.writeSettings(AbilitySettings.NONE);
        assertTrue(helper, "the default writes nothing", !bare.contains("net"));
        assertTrue(
                helper,
                "and reads back as Unreal's default, Per Execution",
                com.lowdragmc.entitystudio.runtime.asset.AbilityCodec.readSettings(bare)
                                .net()
                                .instancingPolicy()
                        == com.lowdragmc.entitystudio.core.ability.InstancingPolicy.INSTANCED_PER_EXECUTION);
        helper.succeed();
    }

    /**
     * <b>The editor keeps a requirement's query it does not draw</b> — an ability opened and saved in the ability
     * editor, whose requirements carry a query written in Java, starts where it was refused before once the query
     * is lost.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theAbilityEditorKeepsARequirementsQuery(GameTestHelper helper) {
        GameplayTagQuery activation =
                GameplayTagQuery.matchingAny(GameplayTagContainer.of(GameplayTag.of("estest.editor.a")));
        GameplayTagQuery source =
                GameplayTagQuery.matchingAll(GameplayTagContainer.of(GameplayTag.of("estest.editor.b")));
        GameplayTagQuery target =
                GameplayTagQuery.matchingNone(GameplayTagContainer.of(GameplayTag.of("estest.editor.c")));
        AbilitySettings authored = AbilitySettings.of(
                        null,
                        new GameplayTagRequirements(GameplayTagContainer.EMPTY, GameplayTagContainer.EMPTY, activation),
                        null,
                        null,
                        null,
                        "",
                        "")
                .withSourceRequirements(
                        new GameplayTagRequirements(GameplayTagContainer.EMPTY, GameplayTagContainer.EMPTY, source))
                .withTargetRequirements(
                        new GameplayTagRequirements(GameplayTagContainer.EMPTY, GameplayTagContainer.EMPTY, target));
        var document = new com.lowdragmc.entitystudio.gui.editor.ability.AbilityDocument();
        document.setSettings(authored);
        AbilitySettings saved = document.toSettings();
        assertTrue(
                helper,
                "⭐ the activation query came back",
                saved.activationRequirements().query().equals(activation));
        assertTrue(
                helper,
                "the source query came back",
                saved.sourceRequirements().query().equals(source));
        assertTrue(
                helper,
                "the target query came back",
                saved.targetRequirements().query().equals(target));
        helper.succeed();
    }

    /** And the switch on a Per Execution ability changes nothing: the second press runs beside the first. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aPerExecutionAbilityDoesNotReadTheRetriggerSwitch(GameTestHelper helper) {
        Fixture f = fixtureWith(
                helper,
                abilityGraph(0f, false),
                AbilitySettings.NONE.withNet(
                        com.lowdragmc.entitystudio.core.ability.AbilityNetSettings.DEFAULT
                                .withRetriggerInstancedAbility(true)));
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        f.system.tryActivateAbility(handle);
        f.system.tryActivateAbility(handle);
        assertEq(helper, "nothing ended", 0f, ends(f), EPS);
        assertEq(helper, "two run", 2, f.system.ability(handle).activeCount());
        helper.succeed();
    }

    // ---- the gates (doc 33 §4.4): tags, cost, cooldown -----------------------------------------

    private static final String COST_REF = "estest:ability_cost";
    private static final String COOLDOWN_REF = "estest:ability_cooldown";
    /** A second kind of cost, on an attribute the stamina cost does not touch. */
    private static final String ARMOUR_COST_REF = "estest:ability_cost_armour";

    private static final String CASTING = "state.casting";
    private static final String ON_COOLDOWN = "cooldown.swing";
    private static final String SWING_TAG = "ability.swing";

    /** Five stamina a swing, so a body with twenty can afford four and not a fifth. */
    private static EffectDef costFive() {
        return EffectDef.instant(COST_REF, EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, -5f));
    }

    /** A cooldown is an effect that lasts and grants a tag; being on cooldown is holding that tag. */
    private static EffectDef cooldown() {
        return EffectDef.builder(COOLDOWN_REF)
                .lasting(2f)
                .component(new com.lowdragmc.entitystudio.core.effects.EffectComponents.GrantTagsToTarget(
                        com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.parse(ON_COOLDOWN)))
                .build();
    }

    private static AbilityDef gated(AbilitySettings settings) {
        return gated(0f, settings);
    }

    private static AbilityDef gated(float castSeconds, AbilitySettings settings) {
        return AbilityDef.of(SWING_REF, abilityGraph(castSeconds, true), settings);
    }

    private static AbilitySettings gates(
            String cost, String cooldown, String require, String ignore, String owned, String cancel, String block) {
        return AbilitySettings.of(
                com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.parse(SWING_TAG),
                new com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements(
                        com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.parse(require),
                        com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.parse(ignore),
                        null),
                com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.parse(owned),
                com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.parse(cancel),
                com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.parse(block),
                cost,
                cooldown);
    }

    /**
     * ⚠️⚠️ <b>A cost is checked before the graph runs and spent by {@code Commit Ability} inside
     * it</b> — Unreal's split, and the one thing about ability cost that surprises people.
     *
     * <p>Four swings at five stamina is twenty, and the fifth is refused <b>before anything
     * happens</b>: no health lost, no end, no stamina. The last reading is the one that separates
     * "refused" from "ran and failed to pay".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityIsRefusedWhenItsCostCannotBePaid(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(gated(gates(COST_REF, "", "", "", "", "", "")), 1);

        for (int i = 1; i <= 4; i++) {
            assertTrue(helper, "swing " + i + " is affordable", f.system.tryActivateAbility(handle));
        }
        assertEq(helper, "four swings spent all twenty stamina", 0f, f.system.attribute(AttributeSets.STAMINA), EPS);
        assertEq(helper, "and took four health", 16f, health(f), EPS);

        assertTrue(helper, "the fifth is refused", !f.system.tryActivateAbility(handle));
        assertEq(helper, "with no health lost to it", 16f, health(f), EPS);
        assertTrue(
                helper,
                "and the grant left ready, not stuck",
                !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>An ability can cost more than one thing, and all of them are checked and all of them
     * are paid.</b>
     *
     * <p>Unreal ships a single {@code CostGameplayEffectClass}; every project that uses it grows a
     * second kind of cost (an item, a charge, a durability point), and each of those is an effect
     * too. So the extras are not a special case — they join the same two loops.
     *
     * <p>The assertion that matters is the <b>refusal</b>: the body can afford the stamina and
     * cannot afford the armour, and an implementation that only looked at the first cost would let
     * it through and then apply both, going negative on one of them.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyCostIsCheckedAndEveryCostIsPaid(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        AbilitySettings twoCosts = new AbilitySettings(
                com.lowdragmc.entitystudio.core.tags.GameplayTagContainer.parse(SWING_TAG),
                null,
                null,
                null,
                null,
                COST_REF,
                "",
                java.util.List.of(ARMOUR_COST_REF),
                null);
        int handle = f.system.grantAbility(gated(twoCosts), 1);

        // armour starts at 0, and the extra cost takes one — so nothing can afford it
        assertEq(helper, "no armour to spend", 0f, f.system.attribute(AttributeSets.ARMOR), EPS);
        assertTrue(
                helper,
                "so the ability is refused, even though the stamina is there",
                !f.system.tryActivateAbility(handle));
        assertEq(
                helper,
                "and the stamina it COULD pay was not taken",
                20f,
                f.system.attribute(AttributeSets.STAMINA),
                EPS);
        assertEq(helper, "nor did it do its job", 20f, health(f), EPS);

        f.system.attributes().setBase(AttributeSets.ARMOR, 3f);
        assertTrue(helper, "with armour to spend it goes", f.system.tryActivateAbility(handle));
        assertEq(helper, "and paid the stamina", 15f, f.system.attribute(AttributeSets.STAMINA), EPS);
        assertEq(helper, "and the armour", 2f, f.system.attribute(AttributeSets.ARMOR), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>The commit can fail even though the activation check passed</b>, and the graph has to
     * act on the pin rather than assume.
     *
     * <p>This is the case the split exists for: the ability is checked, begins, <b>waits</b> — and
     * during the wait the body spends what it was going to pay with. Unreal's answer is that
     * {@code CommitAbility} applies <b>nothing</b> and returns false, and the ability ends down that
     * branch. An ability that ignored the pin would do its whole job for free.
     *
     * <p>⚠️ It is also the only shape in which the false branch is reachable at all, which is why
     * the world table has no entry for it: in the example nothing happens between the check and the
     * commit, so the commit there can never fail.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityThatCannotPayWhenItCommitsDoesNotDoItsJob(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        // ⚠️ Commits AFTER its wind-up, not before — a spell that charges on confirm
        int handle = f.system.grantAbility(
                AbilityDef.of(SWING_REF, commitAfterWaitGraph(), gates(COST_REF, "", "", "", "", "", "")), 1);

        assertTrue(helper, "it starts, because twenty stamina is enough", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        assertTrue(helper, "and is winding up", f.system.ability(handle).isActive());

        // something else drains the body while it charges
        f.system.attributes().setBase(AttributeSets.STAMINA, 1f);
        ticks(f.pig, 14);

        assertEq(helper, "the commit failed, so nothing was applied", 20f, health(f), EPS);
        assertEq(helper, "and nothing was paid", 1f, f.system.attribute(AttributeSets.STAMINA), EPS);
        assertTrue(
                helper,
                "and it ended itself down the unpaid branch",
                !f.system.ability(handle).isActive());
        assertEq(helper, "which its On End saw", 1f, ends(f), EPS);
        helper.succeed();
    }

    /** {@code [Activate] → Wait → Commit → Branch → (paid) Apply → End; (unpaid) End}. */
    private static CompoundTag commitAfterWaitGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(200, 0));
        setInputConstant(wait, "duration", 0.5f);
        wire(model, activate, "next", wait, "trigger");
        NodeModel commit = addFunction(model, AbilityActivation.class, "commitAbility", new Vector2f(400, 0));
        wire(model, wait, "completed", commit, "trigger");
        NodeModel paid =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new Vector2f(600, 0));
        wire(model, commit, MemberNodes.RESULT, paid, "cond");
        wire(model, commit, "next", paid, "in");
        NodeModel hurt = addApplyEffectToSelf(model, new Vector2f(800, 0));
        setInputConstant(hurt, EFFECT_CLASS_PIN, DAMAGE_REF);
        wire(model, paid, "trueExec", hurt, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(1000, 0));
        wire(model, hurt, "next", end, "trigger");
        wire(model, paid, "falseExec", end, "trigger");

        NodeModel ended = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 300));
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(300, 300));
        setInputConstant(mark, EFFECT_CLASS_PIN, END_MARK_REF);
        wire(model, ended, "next", mark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⚠️⚠️ <b>A cooldown is an effect, and being on cooldown is holding a tag that effect grants.</b>
     *
     * <p>Which is what lets two abilities share one cooldown by naming the same effect, and what
     * lets anything that removes the tag clear it. The assertion that matters is the one after the
     * effect expires: it comes back by itself, with nothing having been told to un-set it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityOnCooldownIsRefusedUntilTheEffectExpires(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(gated(gates("", COOLDOWN_REF, "", "", "", "", "")), 1);

        assertTrue(helper, "the first swing goes", f.system.tryActivateAbility(handle));
        assertEq(helper, "and took a health", 19f, health(f), EPS);
        assertTrue(
                helper,
                "the cooldown effect is on the body",
                f.system.hasTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(ON_COOLDOWN)));
        assertTrue(helper, "so the second is refused", !f.system.tryActivateAbility(handle));
        assertEq(helper, "with nothing lost to it", 19f, health(f), EPS);

        ticks(f.pig, 45); // the 2 s cooldown effect runs out
        assertTrue(
                helper,
                "the tag went with the effect",
                !f.system.hasTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(ON_COOLDOWN)));
        assertTrue(helper, "and it swings again", f.system.tryActivateAbility(handle));
        assertEq(helper, "for a second health", 18f, health(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>The tag gates, both ways round</b> — Unreal checks <b>blocked before required</b>
     * ({@code GameplayAbility.cpp:406}) because "you are stunned" is a better answer than "you are
     * not holding a sword".
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theTagGatesDecideWhetherItMayStart(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(gated(gates("", "", "equipped.sword", CASTING, "", "", "")), 1);

        assertTrue(helper, "without the sword it is refused", !f.system.tryActivateAbility(handle));
        f.system.addLooseTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of("equipped.sword"));
        assertTrue(helper, "with it, it goes", f.system.tryActivateAbility(handle));
        assertEq(helper, "taking a health", 19f, health(f), EPS);

        f.system.addLooseTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(CASTING));
        assertTrue(helper, "and a blocked tag stops it even with the sword", !f.system.tryActivateAbility(handle));
        assertEq(helper, "with nothing lost to it", 19f, health(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>What an ability holds while it runs, and what that holds off.</b>
     *
     * <p>The interlock two abilities have without naming each other: one holds a tag while it runs,
     * the other refuses to start alongside that tag. The assertion that matters is the <b>last</b>
     * one — the tag comes off when the ability ends, so the interlock is not permanent. An owned tag
     * that is never given back is a character that can never act again, and it looks exactly like a
     * key that stopped working.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityHoldsItsOwnedTagsOnlyWhileItRuns(GameTestHelper helper) {
        Fixture f = fixture(helper, 0.5f, true); // winds up, so it is running long enough to see
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(gated(0.5f, gates("", "", "", "", CASTING, "", "")), 1);

        var casting = com.lowdragmc.entitystudio.core.tags.GameplayTag.of(CASTING);
        assertTrue(helper, "nothing is casting yet", !f.system.hasTag(casting));
        f.system.tryActivateAbility(handle);
        ticks(f.pig, 2);
        assertTrue(helper, "it holds the tag while it winds up", f.system.hasTag(casting));

        ticks(f.pig, 14);
        assertEq(helper, "it landed", 19f, health(f), EPS);
        assertTrue(helper, "and gave the tag back when it ended", !f.system.hasTag(casting));
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>An ability that ends itself runs {@code On End} while it is still whole</b> — Unreal calls
     * {@code K2_OnEndAbility} there and then, nested in the {@code End Ability} that asked for it
     * ({@code GameplayAbility.cpp:819}), before its {@code ActivationOwnedTags} come off ({@code :870}); and the node
     * after the {@code End Ability} goes on with the ability gone.
     *
     * <pre>
     *   [Activate] → End Ability → Branch(has casting) →(true) Apply(afterMark)   ← the tag is gone: not applied
     *   [On End]   → Branch(has casting) →(true) Apply(endMark)                   ← the tag is still on: applied
     * </pre>
     *
     * <p>It used to queue {@code On End} behind the run, so {@code On End}, running last, never saw the tag — the first
     * reading is the one that tells. The node after {@code End Ability} is the control: the ability has let go of the
     * tag by then either way, and a fix that held it on longer would show there.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityEndingItselfRunsOnEndWhileItIsStillWhole(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(
                AbilityDef.of(SWING_REF, endsItselfAndLooksGraph(), gates("", "", "", "", CASTING, "", "")), 1);

        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        assertTrue(
                helper,
                "and has ended by the time the call returns",
                !f.system.ability(handle).isActive());
        assertEq(helper, "On End ran once, and saw the tag the ability held", 1f, ends(f), EPS);
        assertEq(
                helper,
                "and the node after End Ability, the control, did not: by then the ability had let go of it",
                0f,
                f.system.attribute(MARK_AFTER_END),
                EPS);
        assertTrue(
                helper,
                "and nothing is left holding it",
                !f.system.hasTag(com.lowdragmc.entitystudio.core.tags.GameplayTag.of(CASTING)));
        helper.succeed();
    }

    /** See {@link #anAbilityEndingItselfRunsOnEndWhileItIsStillWhole}. */
    private static CompoundTag endsItselfAndLooksGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(200, 0));
        wire(model, activate, "next", end, "trigger");
        NodeModel stillCasting =
                addFunction(model, AbilitySystemComponent.class, "hasMatchingGameplayTag", new Vector2f(200, 150));
        setInputConstant(stillCasting, "tagToCheck", CASTING);
        NodeModel after =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new Vector2f(400, 0));
        wire(model, end, "next", after, "in");
        wire(model, stillCasting, MemberNodes.RESULT, after, "cond");
        NodeModel afterMark = addApplyEffectToSelf(model, new Vector2f(600, 0));
        setInputConstant(afterMark, EFFECT_CLASS_PIN, AFTER_END_MARK_REF);
        wire(model, after, "trueExec", afterMark, "trigger");

        NodeModel ended = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 400));
        NodeModel casting =
                addFunction(model, AbilitySystemComponent.class, "hasMatchingGameplayTag", new Vector2f(200, 550));
        setInputConstant(casting, "tagToCheck", CASTING);
        NodeModel during =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new Vector2f(400, 400));
        wire(model, ended, "next", during, "in");
        wire(model, casting, MemberNodes.RESULT, during, "cond");
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(600, 400));
        setInputConstant(mark, EFFECT_CLASS_PIN, END_MARK_REF);
        wire(model, during, "trueExec", mark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⚠️⚠️ <b>Cancel is about the past, block is about the future</b>, and an ability usually wants
     * both: it interrupts what is already running and stops it restarting while it runs.
     *
     * <p>⚠️ The cancel set spares the run that is starting — Unreal passes it as {@code RequestingAbility}
     * ({@code GameplayAbility.cpp:999}) — otherwise a set that matches its own asset tags cancels the ability that is
     * starting. The second assertion is that one: the interrupter names {@code ability.swing}, which is its own tag
     * too, and it survives.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityCancelsAndBlocksTheOnesItNames(GameTestHelper helper) {
        Fixture f = fixture(helper, 0.5f, true);
        ticks(f.pig, 2);
        int held = f.system.grantAbility(gated(0.5f, gates("", "", "", "", "", "", "")), 1);
        // the interrupter: cancels and blocks everything tagged ability.swing — including itself,
        // which is exactly the case the ordering above exists for
        // ⚠️ It ends itself, so the block it holds can be shown to LIFT — a block asserted only
        // while its owner runs is a block that could be permanent and still pass.
        int interrupter = f.system.grantAbility(
                AbilityDef.of(
                        "estest:interrupt", abilityGraph(0.5f, true), gates("", "", "", "", "", SWING_TAG, SWING_TAG)),
                1);

        assertTrue(helper, "the first starts winding up", f.system.tryActivateAbility(held));
        ticks(f.pig, 2);
        assertTrue(helper, "and is running", f.system.ability(held).isActive());

        assertTrue(helper, "the interrupter starts", f.system.tryActivateAbility(interrupter));
        assertTrue(
                helper,
                "and did not cancel itself",
                f.system.ability(interrupter).isActive());
        assertTrue(helper, "but did cancel the first", !f.system.ability(held).isActive());
        assertEq(helper, "whose On End saw a cancellation", 1f, cancellations(f), EPS);

        assertTrue(helper, "and the first cannot restart while it is blocked", !f.system.tryActivateAbility(held));
        ticks(f.pig, 20);
        assertEq(helper, "the cancelled wind-up never landed, only the interrupter's", 19f, health(f), EPS);

        // ⚠️⚠️ And the block LIFTS. Only asserting that it blocks passes for a block that is
        // permanent — which is a character who can never swing again, and reads from outside as a
        // key that stopped working. A mutation survived on exactly this missing half.
        assertTrue(
                helper,
                "the interrupter is finished",
                !f.system.ability(interrupter).isActive());
        assertTrue(helper, "so the first may run again", f.system.tryActivateAbility(held));
        ticks(f.pig, 20);
        assertEq(helper, "and lands this time", 18f, health(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>{@code Play Montage} is {@code PlayMontageAndWait} inside an ability</b> — the task
     * Unreal's abilities are mostly made of, and the one an author reaches for first.
     *
     * <p>The node already had the callback pins; what it did not have was a way to deliver them to a
     * graph that is <b>not</b> a script component's. It looked the tracker up on the run's component
     * and an ability's run is started by the ability system, so every one of those pins was a wire
     * that appeared connected and never fired. Nothing would have said so: the montage plays, the
     * ability sits waiting, and the key stops working.
     *
     * <p>Here the ability plays a montage, waits on its {@code ended} pin, and applies its effect
     * from there — so the damage landing at all is the proof that the pin fired, and the reading
     * while it plays is the proof that it waited rather than falling through.
     */
    private static final String MONTAGE_REF = "file(./ldlib2/assets/entitystudio/montages/swing.es_montage.nbt)";

    /**
     * A body with a <b>resolved</b> blueprint, so a montage really plays and really ends.
     *
     * <p>⚠️ And a {@code ScriptComponent} with no script on it, which is not a mistake: the montage
     * <i>listener</i> lives on that component whoever asked for the play, and an ability that plays
     * a montage on a body with no script component has nothing watching it. The node says so out
     * loud rather than waiting for ever.
     */
    private static Fixture montageFixture(GameTestHelper helper) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var montage = ESGameTestHelpers.montageOf(
                "swing",
                "swing",
                1f,
                java.util.List.of(new com.lowdragmc.entitystudio.core.montage.MontageSection("A", 0f)),
                new com.lowdragmc.entitystudio.core.montage.MontageBlend(
                        0.1f, com.lowdragmc.entitystudio.core.blend.AlphaBlendOption.LINEAR, ""),
                true);
        var assets = withAbilities(
                withEffects(
                        clipLibrary(
                                ref -> "swing".equals(ref)
                                        ? constX("swing", "spine", 7f, 1f, false)
                                        : constX("idle", "spine", 1f, 1f, true),
                                ref -> null,
                                ref -> MONTAGE_REF.equals(ref) ? montage : null),
                        AbilityGameTest::effect),
                ref -> null);
        var component = giveBlueprint(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(java.util.List.of(AttributeSets.VITALS, AttributeSets.COMBAT, MARK_SET));
            root.addComponent(system);
            root.addComponent(new ScriptComponent());
        });
        component.setUpdateRateOptimization(false);
        var root = component.owner();
        return new Fixture(
                pig, root.getComponent(ScriptComponent.class), root.getComponent(AbilitySystemComponent.class), null);
    }

    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityWaitsOnAMontageItPlayed(GameTestHelper helper) {
        Fixture f = montageFixture(helper);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(AbilityDef.of("estest:montage_swing", montageAbilityGraph()), 1);

        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        assertTrue(
                helper,
                "and is still running, waiting on the montage",
                f.system.ability(handle).isActive());
        assertEq(helper, "with nothing applied yet", 20f, health(f), EPS);

        // the fixture's montage is a second long; a server entity advances it a tick at a time
        ticks(f.pig, 30);
        assertEq(helper, "the ended pin fired and the effect landed", 19f, health(f), EPS);
        assertTrue(
                helper,
                "and the ability ended itself",
                !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>A montage callback that arrives after the ability was cancelled is refused.</b>
     *
     * <p>This is the half of {@code bStopWhenAbilityEnds} that clearing timers does <b>not</b> cover,
     * and it took a surviving mutation to notice: a cancelled cast's pending <i>timer</i> is swept
     * up, but a montage goes on playing on the body and its {@code onCompleted} still fires at the
     * player's listener. Only the activation refusing the resume stops the effect landing a second
     * later — on an ability the player has already been told is over.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageThatFinishesAfterItsAbilityWasCancelledDoesNothing(GameTestHelper helper) {
        Fixture f = montageFixture(helper);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(AbilityDef.of("estest:montage_swing", montageAbilityGraph()), 1);

        f.system.tryActivateAbility(handle);
        ticks(f.pig, 2);
        assertTrue(
                helper, "it is waiting on the montage", f.system.ability(handle).isActive());

        assertTrue(helper, "cancel it mid-montage", f.system.endAbility(handle, true));
        // ⚠️ The montage is NOT stopped — it goes on playing and will complete. That is the point:
        // the event still arrives, and the activation is what has to turn it away.
        ticks(f.pig, 30);
        assertEq(helper, "the montage finished and its effect did not land", 20f, health(f), EPS);
        assertTrue(
                helper,
                "and the grant is ready, not re-ended",
                !f.system.ability(handle).isActive());
        helper.succeed();
    }

    /** {@code [Activate] → Play Montage → (onCompleted) → Apply Effect → End Ability}. */
    private static CompoundTag montageAbilityGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel play = playMontage(model, 300, 0);
        setInputConstant(play, "montageToPlay", MONTAGE_REF);
        wire(model, activate, "next", play, "trigger");
        NodeModel hurt = addApplyEffectToSelf(model, new Vector2f(600, 0));
        setInputConstant(hurt, EFFECT_CLASS_PIN, DAMAGE_REF);
        // ⚠️ From `onCompleted`, not from `next`: `next` fires the instant the montage is asked to
        // play, which is what an ability that did NOT wait would look like.
        wire(model, play, "onCompleted", hurt, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(900, 0));
        wire(model, hurt, "next", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * {@code On Activate → Play Montage and Wait(swing) → Apply Effect(damage) → End Ability}, the
     * ability task version of {@link #montageAbilityGraph()}.
     */
    private static CompoundTag montageTaskGraph(boolean stopWhenAbilityEnds) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel play = addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.ability.tasks.PlayMontageAndWaitTask.class,
                "playMontageAndWait",
                new Vector2f(300, 0));
        setInputConstant(play, "montageToPlay", MONTAGE_REF);
        setInputConstant(play, "stopWhenAbilityEnds", stopWhenAbilityEnds);
        wire(model, activate, "next", play, "trigger");
        NodeModel hurt = addApplyEffectToSelf(model, new Vector2f(600, 0));
        setInputConstant(hurt, EFFECT_CLASS_PIN, DAMAGE_REF);
        wire(model, play, "onCompleted", hurt, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(900, 0));
        wire(model, hurt, "next", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** Whether anything is playing on the body's montage player. */
    private static boolean playing(Fixture f) {
        var blueprint = f.system.owner() == null
                ? null
                : f.system
                        .owner()
                        .getComponentInChildren(
                                com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent.class);
        return blueprint != null && !blueprint.montages().instances().isEmpty();
    }

    /**
     * <b>Play Montage and Wait waits, exactly as the hand-wired node does.</b> The same claim as
     * {@link #anAbilityWaitsOnAMontageItPlayed}, through the task — so that what the task adds can
     * be measured against a version that is known to work.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void thePlayMontageTaskWaitsForTheMontageToFinish(GameTestHelper helper) {
        Fixture f = montageFixture(helper);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(AbilityDef.of("estest:montage_task", montageTaskGraph(true)), 1);

        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        assertTrue(
                helper,
                "and is still running, waiting on the montage",
                f.system.ability(handle).isActive());
        assertEq(helper, "with nothing applied yet", 20f, health(f), EPS);

        ticks(f.pig, 30);
        assertEq(helper, "the montage finishing resumed the graph", 19f, health(f), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>{@code stopWhenAbilityEnds}</b> — Unreal's {@code bStopWhenAbilityEnds}, and the whole
     * reason this task exists beside the plain node.
     *
     * <p>The montage belongs to the cast. Interrupt the cast and the animation has to go with it;
     * the alternative is a character finishing a swing it was staggered out of, which reads as an
     * animation fault and is a missing line in a script.
     *
     * <p>⚠️ The assertion is that the montage is <b>no longer playing</b>, not that the graph stopped:
     * the graph stops either way, because a resume onto an ended activation is refused. Only the
     * body still swinging tells the two apart.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void endingTheAbilityStopsTheMontageItWasWaitingOn(GameTestHelper helper) {
        Fixture f = montageFixture(helper);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(AbilityDef.of("estest:montage_task", montageTaskGraph(true)), 1);
        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        ticks(f.pig, 3);
        assertTrue(helper, "the montage is playing", playing(f));

        f.system.endAbility(handle, true);
        ticks(f.pig, 2);

        assertTrue(helper, "⚠️ and ending the ability took the montage with it", !playing(f));
        assertEq(helper, "without the graph having run on", 20f, health(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ And the switch is a switch: turned off, the montage outlives the ability — which is a thing
     * an author legitimately asks for (a finisher whose animation plays out after control returns)
     * and the reason Unreal makes it a parameter rather than a rule.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageMayBeLeftPlayingWhenTheAbilityEnds(GameTestHelper helper) {
        Fixture f = montageFixture(helper);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(AbilityDef.of("estest:montage_task", montageTaskGraph(false)), 1);
        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        ticks(f.pig, 3);
        assertTrue(helper, "the montage is playing", playing(f));

        f.system.endAbility(handle, false);
        ticks(f.pig, 2);

        assertTrue(helper, "and it is still playing, because this one said so", playing(f));
        helper.succeed();
    }

    /**
     * ⭐ <b>Nothing to play says On Cancelled</b> — Unreal's {@code Activate} ({@code AbilityTask_PlayMontageAndWait.cpp:177-184}):
     * a montage the library has not got is not a wait that hangs for ever.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aMontageTaskWithNothingToPlaySaysCancelled(GameTestHelper helper) {
        Fixture f = montageFixture(helper);
        ticks(f.pig, 2);
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel play = addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.ability.tasks.PlayMontageAndWaitTask.class,
                "playMontageAndWait",
                new Vector2f(300, 0));
        setInputConstant(play, "montageToPlay", "file(./ldlib2/assets/entitystudio/montages/nowhere.es_montage.nbt)");
        wire(model, activate, "next", play, "trigger");
        NodeModel hurt = addApplyEffectToSelf(model, new Vector2f(600, 0));
        setInputConstant(hurt, EFFECT_CLASS_PIN, DAMAGE_REF);
        wire(model, play, "onCancelled", hurt, "trigger");
        int handle = f.system.grantAbility(
                AbilityDef.of("estest:montage_task_nowhere", model.serializeNBT(Platform.getFrozenRegistry())), 1);
        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        assertEq(helper, "⭐ On Cancelled fired, at once", 19f, health(f), EPS);
        assertTrue(helper, "and nothing plays", !playing(f));
        helper.succeed();
    }

    /**
     * ⭐ <b>A cancel stops it whatever {@code stopWhenAbilityEnds} says</b> — Unreal's {@code OnGameplayAbilityCancelled}
     * ({@code AbilityTask_PlayMontageAndWait.cpp:67-83}): the flag is about an ability that ends; one taken away stops
     * its montage and says {@code On Interrupted}.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aCancelledAbilityStopsItsMontageWhateverItSaid(GameTestHelper helper) {
        Fixture f = montageFixture(helper);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(AbilityDef.of("estest:montage_task", montageTaskGraph(false)), 1);
        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        ticks(f.pig, 3);
        assertTrue(helper, "the montage is playing", playing(f));

        f.system.endAbility(handle, true);
        ticks(f.pig, 2);

        assertTrue(helper, "⭐ cancelled, it stopped", !playing(f));
        helper.succeed();
    }

    /**
     * ⚠️ <b>Activating an ability the body has not got does nothing and says so.</b> "Exists" and
     * "granted" are different questions, and the failure looks exactly like an activation that was
     * never reached.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityThatWasNeverGrantedCannotRun(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);

        assertTrue(helper, "there is no such grant", f.system.abilityNamed(SWING_REF) == null);
        assertTrue(helper, "and a handle nobody was given is refused", !f.system.tryActivateAbility(7));
        ticks(f.pig, 2);
        assertEq(helper, "nothing was hurt", 20f, health(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>An ability whose graph has no {@code Activate Ability} entry is refused, not
     * "activated".</b>
     *
     * <p>The worst of the available answers is the one the first cut gave: report success, mark the
     * grant as running, and run nothing — which leaves the ability permanently busy and looks
     * exactly like an effect that failed to apply.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityWithNoEntryIsRefusedRatherThanLeftRunning(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        // a graph with nodes in it, but no way in
        EsAbilityGraph empty = new EsAbilityGraph();
        addApplyEffectToSelf(empty.graphModel, new Vector2f(0, 0));
        int handle = f.system.grantAbility(
                AbilityDef.of("estest:no_entry", empty.graphModel.serializeNBT(Platform.getFrozenRegistry())), 1);

        assertTrue(helper, "it is refused", !f.system.tryActivateAbility(handle));
        assertTrue(
                helper,
                "and left ready rather than stuck running",
                !f.system.ability(handle).isActive());
        assertEq(helper, "having changed nothing", 20f, health(f), EPS);
        helper.succeed();
    }

    // ---- target data (doc 33 §28): an area attack -------------------------------------------

    /**
     * ⭐⭐⭐ <b>One effect, a crowd</b> — Unreal's target data applying a gameplay effect spec, which
     * is what an area attack is made of.
     *
     * <p>⚠️ The assertions are the three things a hand-written {@code For Each} around
     * {@code Apply Effect} gets wrong, and every one of them is a real bug rather than a style
     * point: <b>everything</b> in the list is hit (not just the first), the <b>caster is not</b>,
     * and a body with <b>no ability system</b> takes it too — which is almost everything a
     * character fights in Minecraft.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void oneEffectReachesEveryBodyTheAimNames(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        var crowd = new java.util.ArrayList<net.minecraft.world.entity.Entity>();
        for (int i = 0; i < 3; i++) {
            crowd.add(withPlayerHealth(pig(helper, new BlockPos(3 + i, 2, 3))));
        }
        ticks(f.pig, 2);
        float[] before = new float[crowd.size()];
        for (int i = 0; i < crowd.size(); i++) {
            before[i] = ((net.minecraft.world.entity.LivingEntity) crowd.get(i)).getHealth();
        }
        float casterBefore = health(f);

        // ⚠️ The caster is IN the list, and Unreal applies to whatever the list names — leaving yourself
        // out is Filter Target Data with No Self (GameplayAbilityTargetDataFilter.h:34–61)
        var aimed = new java.util.ArrayList<>(crowd);
        aimed.add(f.pig);
        var handle = com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle.fromActors(aimed, false)
                .filter(com.lowdragmc.entitystudio.runtime.ability.TargetDataFilter.noSelf(f.pig));
        int applied = f.system.applyEffectToTargets(handle, effect(DAMAGE_REF), 1);
        ticks(f.pig, 2);

        assertEq(helper, "three bodies took it, and not the caster", 3f, applied, EPS);
        for (int i = 0; i < crowd.size(); i++) {
            assertTrue(
                    helper,
                    "body " + i + " took damage: "
                            + ((net.minecraft.world.entity.LivingEntity) crowd.get(i)).getHealth() + " was "
                            + before[i],
                    ((net.minecraft.world.entity.LivingEntity) crowd.get(i)).getHealth() < before[i] - 0.01f);
        }
        assertEq(helper, "⚠️ and the caster is untouched — filtered out", casterBefore, health(f), EPS);

        // and unfiltered it is not skipped, as Unreal's ApplyGameplayEffectSpec does not skip it
        int self = f.system.applyEffectToTargets(
                com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle.fromActor(f.pig), effect(DAMAGE_REF), 1);
        ticks(f.pig, 2);
        assertEq(helper, "a caster in the list on purpose takes it", 1f, self, EPS);
        assertTrue(helper, "and loses health: " + health(f), health(f) < casterBefore - 0.01f);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>One spec per target, not one shared between them.</b> A spec carries the magnitudes it
     * was captured with, so a shared one hands every victim the <i>first</i> victim's numbers — an
     * effect that reads the target's armour would take the same amount off a naked body and an
     * armoured one, and look exactly like armour not working.
     *
     * <p>Measured through the context rather than through a formula: each spec's context names its
     * own target, so a shared spec would make every applied effect claim the same one.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void everyTargetGetsItsOwnSpec(GameTestHelper helper) {
        Fixture f = fixture(helper, true);
        ticks(f.pig, 2);
        // two bodies of our own, so each has attributes to read, at DIFFERENT health
        Fixture weak = fixture(helper, true);
        Fixture tough = fixture(helper, true);
        ticks(f.pig, 2);
        weak.system.applyEffectToSelf(effect(DAMAGE_REF));
        ticks(f.pig, 2);
        float weakHealth = weak.system.attribute(AttributeSets.HEALTH);
        float toughHealth = tough.system.attribute(AttributeSets.HEALTH);
        assertTrue(
                helper,
                "the two differ to begin with: " + weakHealth + " and " + toughHealth,
                Math.abs(weakHealth - toughHealth) > 0.5f);

        // ⚠️ A magnitude that reads the TARGET's own health. One spec shared between the two would
        // capture the first target's and take the same amount off both.
        EffectDef proportional = EffectDef.instant(
                "estest:proportional",
                EffectModifier.of(
                        AttributeSets.HEALTH,
                        ModOp.ADD_BASE,
                        EffectMagnitude.fromAttribute(
                                -0.5f,
                                new com.lowdragmc.entitystudio.core.effects.AttributeCapture(
                                        com.lowdragmc.entitystudio.core.attributes.AttributeRef.of(
                                                AttributeSets.HEALTH),
                                        com.lowdragmc.entitystudio.core.effects.AttributeCapture.Side.TARGET,
                                        com.lowdragmc.entitystudio.core.effects.AttributeCapture.Calculation.MAGNITUDE,
                                        true),
                                0f,
                                0f)));
        f.system.applyEffectToTargets(
                com.lowdragmc.entitystudio.runtime.ability.TargetDataHandle.fromActors(
                        java.util.List.of(weak.pig, tough.pig), false),
                proportional,
                1);
        ticks(f.pig, 2);

        float weakLost = weakHealth - weak.system.attribute(AttributeSets.HEALTH);
        float toughLost = toughHealth - tough.system.attribute(AttributeSets.HEALTH);
        assertTrue(
                helper,
                "both took something: " + weakLost + " and " + toughLost,
                weakLost > 0.01f && toughLost > 0.01f);
        // ⚠️⚠️ THE assertion. Written first as "both lost health", which a shared spec produces too —
        // it was a strict subset of the test above it and could not fail for its own claim.
        assertTrue(
                helper,
                "each was scaled by ITS OWN health, not the first target's: " + weakLost + " against " + toughLost,
                toughLost > weakLost + 0.2f);
        helper.succeed();
    }

    // ---- gameplay events and triggers (doc 33 §27) -------------------------------------------

    private static final String EVENT_TAG = "event.blocked";

    /** {@code On Activate → Apply Effect(event mark)} — an ability that only records that it ran. */
    private static CompoundTag markingGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(300, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, activate, "next", mark, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(600, 0));
        wire(model, mark, "next", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <pre>
     *   [Activate] → Sequence ─1→ Wait Gameplay Event(tag) ─Event Received→ Apply Effect(eventMark)
     *                         └2→ Wait Gameplay Event(tag) ─Event Received→ endAndRestart
     * </pre>
     */
    private static CompoundTag twoWaitsGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel both =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.SequenceNode.class, new Vector2f(200, 0));
        wire(model, activate, "next", both, "in");
        NodeModel first = addFunction(model, WaitGameplayEventTask.class, "waitGameplayEvent", new Vector2f(400, -120));
        setInputConstant(first, "eventTag", EVENT_TAG);
        wire(model, both, com.lowdragmc.kilagraph.graph.core.PortIds.out(1), first, "trigger");
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(600, -120));
        setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, first, "eventReceived", mark, "trigger");
        NodeModel second = addFunction(model, WaitGameplayEventTask.class, "waitGameplayEvent", new Vector2f(400, 120));
        setInputConstant(second, "eventTag", EVENT_TAG);
        wire(model, both, com.lowdragmc.kilagraph.graph.core.PortIds.out(2), second, "trigger");
        NodeModel restart = addFunction(model, Probes.class, "endAndRestart", new Vector2f(600, 120));
        wire(model, second, "eventReceived", restart, MemberNodes.TRIGGER);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⚠️⚠️ <b>A task let go of runs nothing of its chain, even when a broadcast under way as it went still calls it</b> —
     * the second wait is told first, the last added first as Unreal's broadcast goes, and its chain ends the run and
     * starts it again; the first wait, swept with the first run, is still in the event's list as it was when the event
     * began, and its chain would have run in the second run. Unreal unbinds a task's delegates as it ends, and a
     * broadcast skips what was unbound.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTaskLetGoOfRunsNothingOfItsChain(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, twoWaitsGraph(), PER_ACTOR);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "it runs, waiting twice", f.system.tryActivateAbility(handle));
        var first = f.system.primaryInstance(handle);
        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(EVENT_TAG), null, null, 1f));
        assertTrue(
                helper,
                "the second wait's chain started it again",
                f.system.ability(handle).isActive() && !first.hasEnded());
        assertEq(helper, "⭐ the first wait, let go of with the first run, ran nothing", 0f, resumes(f), EPS);
        helper.succeed();
    }

    /** The delegate {@link #PULSE} is raised on, one for each body — broadcast from outside any run. */
    private static final java.util.Map<
                    AbilitySystemComponent, com.lowdragmc.entitystudio.core.util.MulticastDelegate<Object>>
            PULSE_ON = new java.util.WeakHashMap<>();

    /** An event on a delegate of the test's own, heard on the body's ability system. Its text is Tag Changed's. */
    private static final com.lowdragmc.entitystudio.runtime.event.ESEvent<AbilitySystemComponent, Object> PULSE =
            com.lowdragmc.entitystudio.runtime.event.ESEvent.builder(
                            "estest:ability_pulse",
                            AbilitySystemComponent.ON_TAG_CHANGED.label(),
                            AbilitySystemComponent.class,
                            Object.class)
                    .docs(AbilitySystemComponent.ON_TAG_CHANGED.docs())
                    .category(AbilitySystemComponent.ON_TAG_CHANGED.category())
                    .providedBy(AbilitySystemComponent.ON_TAG_CHANGED.providedBy())
                    .delegate(system -> PULSE_ON.computeIfAbsent(
                            system, s -> new com.lowdragmc.entitystudio.core.util.MulticastDelegate<>()))
                    .locator(AbilitySystemComponent.ON_TAG_CHANGED.locator())
                    .build();

    /**
     * <pre>
     *   [Activate] → Bind Event(Pulse) ─Then→ Bind Event(Pulse)
     *                  └On Fired→ endAndRestart      └On Fired→ Apply Effect(event mark)
     * </pre>
     * The one that restarts is bound first: a delegate tells the first added first.
     */
    private static CompoundTag twoBindingsGraph() {
        return twoBindingsGraph(false);
    }

    /** The same, the first binding's On Fired unbinding every binding to the event before it ends and restarts. */
    private static CompoundTag twoBindingsGraph(boolean unbindFirst) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel restarts = addNode(model, EsDelegateNodes.BindEvent.class, new Vector2f(240, 0));
        setOption(restarts, EsDelegateNodes.EVENT_OPTION, PULSE.id());
        wire(model, activate, "next", restarts, "trigger");
        NodeModel marks = addNode(model, EsDelegateNodes.BindEvent.class, new Vector2f(480, 0));
        setOption(marks, EsDelegateNodes.EVENT_OPTION, PULSE.id());
        wire(model, restarts, "next", marks, "trigger");
        NodeModel restart = addFunction(model, Probes.class, "endAndRestart", new Vector2f(720, 200));
        if (unbindFirst) {
            NodeModel unbindAll = addFunction(
                    model,
                    com.lowdragmc.entitystudio.runtime.script.BoundEvents.class,
                    "unbindAllEvents",
                    new Vector2f(480, 200));
            setInputConstant(unbindAll, "event", PULSE.id());
            wire(model, restarts, EsDelegateNodes.ON_FIRED, unbindAll, MemberNodes.TRIGGER);
            wire(model, unbindAll, MemberNodes.NEXT, restart, MemberNodes.TRIGGER);
        } else {
            wire(model, restarts, EsDelegateNodes.ON_FIRED, restart, MemberNodes.TRIGGER);
        }
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(720, 200));
        setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, marks, EsDelegateNodes.ON_FIRED, mark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⚠️⚠️ <b>A Bind Event let go of with its run runs nothing of its On Fired, even when a broadcast under way as it went
     * still calls it</b> — as a task does ({@link #aTaskLetGoOfRunsNothingOfItsChain}): the first binding's On Fired ends
     * the run and starts it again; the second, swept with the first run, is still in the delegate's list as it was when
     * the broadcast began, and its On Fired would have run in the second run. A run's end is not an Unbind Event: what it
     * let go of runs nothing, as Unreal's ended task is garbage ({@code GameplayTask.cpp:220}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBindingLetGoOfWithItsRunRunsNothingOfItsOnFired(GameTestHelper helper) {
        com.lowdragmc.entitystudio.runtime.event.ESEvents.register(PULSE);
        Fixture f = fixtureWith(helper, twoBindingsGraph(), PER_ACTOR);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "it runs, bound twice", f.system.tryActivateAbility(handle));
        var first = f.system.primaryInstance(handle);
        var pulse = PULSE_ON.get(f.system);
        assertTrue(helper, "both bound", pulse != null && pulse.size() == 2);
        pulse.broadcast("pulse");
        assertTrue(
                helper,
                "the first binding's On Fired started it again",
                f.system.ability(handle).isActive() && !first.hasEnded());
        assertEq(helper, "⭐ the second, let go of with the first run, ran nothing", 0f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>The same when the run unbound it cleanly first</b> — the first binding's On Fired unbinds every binding to
     * the event, then ends the run and starts it again: the second, unbound cleanly and so still told a broadcast under
     * way within its run, is the first run's, and runs nothing in the second. (Unreal's Bind Event goes with the instance,
     * which for a Per Actor ability outlives the run — ours goes with the run: doc 33 §35.26.)
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aBindingUnboundAndLetGoOfWithItsRunRunsNothingOfItsOnFired(GameTestHelper helper) {
        com.lowdragmc.entitystudio.runtime.event.ESEvents.register(PULSE);
        Fixture f = fixtureWith(helper, twoBindingsGraph(true), PER_ACTOR);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "it runs, bound twice", f.system.tryActivateAbility(handle));
        var first = f.system.primaryInstance(handle);
        var pulse = PULSE_ON.get(f.system);
        assertTrue(helper, "both bound", pulse != null && pulse.size() == 2);
        pulse.broadcast("pulse");
        assertTrue(
                helper,
                "the first binding's On Fired started it again",
                f.system.ability(handle).isActive() && !first.hasEnded());
        assertEq(
                helper,
                "⭐ the second, unbound and then let go of with the first run, ran nothing",
                0f,
                resumes(f),
                EPS);
        helper.succeed();
    }

    /** {@code On Activate → Wait Gameplay Event(tag) → Apply Effect(event mark)}. */
    private static CompoundTag waitEventGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = addFunction(model, WaitGameplayEventTask.class, "waitGameplayEvent", new Vector2f(200, 0));
        setInputConstant(wait, "eventTag", EVENT_TAG);
        wire(model, activate, "next", wait, "trigger");
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(400, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, wait, "eventReceived", mark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * {@code On Activate → Apply Effect(event mark)} and {@code On End → Apply Effect(end mark)},
     * and it <b>does not end itself</b> — so that whether it is still running is a reading.
     */
    private static CompoundTag triggeredStateGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(300, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, activate, "next", mark, "trigger");
        NodeModel ended = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 400));
        NodeModel endMark = addApplyEffectToSelf(model, new Vector2f(300, 400));
        setInputConstant(endMark, EFFECT_CLASS_PIN, END_MARK_REF);
        wire(model, ended, "next", endMark, "trigger");
        // ⚠️ The wasCancelled branch, as abilityGraph has it — without it `cancellations()` reads 0
        // whatever the ability was told, and an assertion about being cancelled could not fail.
        NodeModel branch =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new Vector2f(600, 400));
        wire(model, ended, "wasCancelled", branch, "cond");
        wire(model, endMark, "next", branch, "in");
        NodeModel cancelled = addApplyEffectToSelf(model, new Vector2f(900, 400));
        setInputConstant(cancelled, EFFECT_CLASS_PIN, CANCEL_MARK_REF);
        wire(model, branch, "trueExec", cancelled, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static int grantTriggered(Fixture f, AbilityTrigger trigger) {
        return f.system.grantAbility(
                new AbilityDef(SWING_REF, f.ability.graph(), AbilitySettings.triggeredBy(trigger)), 1);
    }

    /**
     * ⭐⭐ <b>{@code OWNED_TAG_ADDED}: the tag arriving starts it, and the tag leaving does NOT stop
     * it.</b> Unreal's {@code MonitoredTagChanged} cancels only for the other kind.
     *
     * <p>"When I am set on fire, scream" is a thing that happens once and finishes on its own — an
     * ability cancelled the moment the fire went out would be cut off mid-scream.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagAddedTriggerStartsAnAbilityAndDoesNotEndIt(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, triggeredStateGraph());
        ticks(f.pig, 2);
        int handle = grantTriggered(f, AbilityTrigger.onTagAdded(WAITED_TAG));

        f.system.addLooseTag(GameplayTag.of(WAITED_TAG));
        ticks(f.pig, 2);
        assertEq(helper, "the tag started it", 1f, resumes(f), EPS);
        assertTrue(helper, "and it is running", f.system.ability(handle).isActive());

        f.system.removeLooseTag(GameplayTag.of(WAITED_TAG));
        ticks(f.pig, 2);
        assertTrue(
                helper,
                "⚠️ the tag leaving did not end it",
                f.system.ability(handle).isActive());
        assertEq(helper, "so On End has not run", 0f, ends(f), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>{@code OWNED_TAG_PRESENT}: the same start, and the tag leaving ends it.</b> For an
     * ability that is a state rather than an act — while stunned, stand there.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagPresentTriggerEndsTheAbilityWhenTheTagGoes(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, triggeredStateGraph());
        ticks(f.pig, 2);
        int handle = grantTriggered(f, AbilityTrigger.whileTagPresent(WAITED_TAG));

        f.system.addLooseTag(GameplayTag.of(WAITED_TAG));
        ticks(f.pig, 2);
        assertEq(helper, "the tag started it", 1f, resumes(f), EPS);
        assertTrue(helper, "and it is running", f.system.ability(handle).isActive());

        f.system.removeLooseTag(GameplayTag.of(WAITED_TAG));
        ticks(f.pig, 2);
        assertTrue(
                helper,
                "⚠️ and the tag leaving ended it",
                !f.system.ability(handle).isActive());
        assertEq(helper, "through On End, as a cancel", 1f, ends(f), EPS);
        assertEq(helper, "which it was told about", 1f, cancellations(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>A second stack is not the body becoming stunned again.</b> The trigger answers a
     * crossing of zero, so refreshing a stacking effect does not restart the ability — which would
     * show as an animation that starts over every time the stun is re-applied.
     *
     * <p>⚠️⚠️⚠️ <b>The ability here ENDS ITSELF, and that is the whole test.</b> Written with one
     * that stays running, the second trigger is refused by "it is already active" and the assertion
     * passes whether or not anything checks for a crossing of zero — measured, by widening the
     * check and watching the test stay green. An ability that has finished is the only state in
     * which the two answers differ.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void restackingTheTagDoesNotRetriggerTheAbility(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, markingGraph());
        ticks(f.pig, 2);
        grantTriggered(f, AbilityTrigger.onTagAdded(WAITED_TAG));

        f.system.addLooseTag(GameplayTag.of(WAITED_TAG));
        f.system.addLooseTag(GameplayTag.of(WAITED_TAG));
        ticks(f.pig, 2);

        assertEq(helper, "two of the same tag started it once", 1f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * {@code On Activate → Branch(Get Triggering Event.triggered) → Apply Effect(event mark)}.
     */
    private static CompoundTag readsItsEventGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel event = addFunction(model, AbilityActivation.class, "getTriggeringEventData", new Vector2f(0, 200));
        NodeModel triggered = addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.optional.NotNullNode.class, new Vector2f(150, 200));
        wire(model, event, MemberNodes.RESULT, triggered, "in");
        NodeModel branch =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new Vector2f(300, 0));
        wire(model, activate, "next", branch, "in");
        wire(model, triggered, "out", branch, "cond");
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(600, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, branch, "trueExec", mark, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(900, 0));
        wire(model, mark, "next", end, "trigger");
        wire(model, branch, "falseExec", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐ <b>A triggered ability can read the event that started it</b> — Unreal's
     * {@code CurrentEventData}, which its {@code ActivateAbilityFromEvent} entry hands the graph.
     *
     * <p>⚠️ Both halves: activated by an event, the graph sees one; activated by name, it does not.
     * Without the second the test would pass on a node that always answers true.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTriggeredAbilityReadsTheEventThatStartedIt(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, readsItsEventGraph());
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(
                new AbilityDef(
                        SWING_REF, f.ability.graph(), AbilitySettings.triggeredBy(AbilityTrigger.onEvent(EVENT_TAG))),
                1);

        assertTrue(helper, "activated by name, it sees no event", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        assertEq(helper, "so the branch went the other way", 0f, resumes(f), EPS);

        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(EVENT_TAG)));
        ticks(f.pig, 2);
        assertEq(helper, "and started by the event, it reads one", 1f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * {@code On Activate → Apply Effect(event mark) → End Ability}, asked about events by
     * {@code Should Ability Respond To Event → Return Node(Break(payload).eventMagnitude > 1)} — or, {@code answers}
     * off, by an entry whose flow reaches no {@code Return Node}.
     */
    private static CompoundTag respondingGraph(boolean answers) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(300, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, activate, "next", mark, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(600, 0));
        wire(model, mark, "next", end, "trigger");
        NodeModel asked = addNode(model, EsAbilityGraphNodes.ShouldRespondToEvent.class, new Vector2f(0, 300));
        if (answers) {
            NodeModel payload = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addBreak(
                    model, GameplayEventData.class, new Vector2f(200, 400));
            wire(model, asked, "payload", payload, MemberNodes.STRUCT);
            NodeModel big = addNode(
                    model,
                    com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterThanNode.class,
                    new Vector2f(400, 400));
            wire(model, payload, "eventMagnitude", big, "a");
            setInputConstant(big, "b", 1f);
            NodeModel answer = addNode(model, EsAbilityGraphNodes.ReturnNode.class, new Vector2f(600, 300));
            wire(model, asked, "next", answer, "trigger");
            wire(model, big, "out", answer, "returnValue");
        }
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐⭐ <b>A graph answers whether an event starts it</b> — Unreal's {@code K2_ShouldAbilityRespondToEvent}, a
     * Blueprint function override: {@code Should Ability Respond To Event} hands the graph the event, a
     * {@code Return Node} gives the answer. Activated by name, nothing is asked.
     */
    @GameTest(template = "empty", batch = "ability_event_gates")
    @PrefixGameTestTemplate(false)
    public static void aGraphAnswersWhetherAnEventStartsIt(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, respondingGraph(true));
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(
                new AbilityDef(
                        SWING_REF, f.ability.graph(), AbilitySettings.triggeredBy(AbilityTrigger.onEvent(EVENT_TAG))),
                1);
        GameplayTag tag = GameplayTag.of(EVENT_TAG);

        assertEq(
                helper,
                "too small: its Return Node said no",
                0f,
                f.system.handleGameplayEvent(GameplayEventData.of(tag, null, null, 0.5f)),
                EPS);
        ticks(f.pig, 2);
        assertEq(helper, "so it did not run", 0f, resumes(f), EPS);

        assertEq(
                helper,
                "⭐ big enough: yes",
                1f,
                f.system.handleGameplayEvent(GameplayEventData.of(tag, null, null, 2f)),
                EPS);
        ticks(f.pig, 2);
        assertEq(helper, "and it ran", 1f, resumes(f), EPS);

        assertTrue(helper, "by name it starts, unasked", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        assertEq(helper, "and ran again", 2f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>An entry whose flow reaches no {@code Return Node} refuses every event</b> — Unreal's function override
     * returns its result pin's default, false. By name it still starts.
     */
    @GameTest(template = "empty", batch = "ability_event_gates")
    @PrefixGameTestTemplate(false)
    public static void aGraphThatNeverAnswersRefusesEveryEvent(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, respondingGraph(false));
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(
                new AbilityDef(
                        SWING_REF, f.ability.graph(), AbilitySettings.triggeredBy(AbilityTrigger.onEvent(EVENT_TAG))),
                1);

        assertEq(
                helper,
                "refused",
                0f,
                f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(EVENT_TAG), null, null, 2f)),
                EPS);
        assertTrue(helper, "by name it starts", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        assertEq(helper, "and ran once", 1f, resumes(f), EPS);
        helper.succeed();
    }

    /** The source and target tags are saved with the ability — and an ability without them writes neither. */
    @GameTest(template = "empty", batch = "ability_event_gates")
    @PrefixGameTestTemplate(false)
    public static void theSourceAndTargetTagsAreSaved(GameTestHelper helper) {
        AbilitySettings settings = AbilitySettings.triggeredBy(AbilityTrigger.onEvent(EVENT_TAG))
                .withSourceRequirements(new com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements(
                        GameplayTagContainer.parse("team.red"), GameplayTagContainer.parse("state.disguised"), null))
                .withTargetRequirements(new com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements(
                        GameplayTagContainer.parse("state.exposed"), GameplayTagContainer.EMPTY, null));
        CompoundTag written = com.lowdragmc.entitystudio.runtime.asset.AbilityCodec.writeSettings(settings);
        AbilitySettings back = com.lowdragmc.entitystudio.runtime.asset.AbilityCodec.readSettings(written);
        assertTrue(helper, "⭐ they came back", back.equals(settings));
        assertTrue(
                helper,
                "with what each side requires and refuses",
                back.sourceRequirements().ignore().equals(GameplayTagContainer.parse("state.disguised"))
                        && back.targetRequirements().require().equals(GameplayTagContainer.parse("state.exposed")));
        CompoundTag bare = com.lowdragmc.entitystudio.runtime.asset.AbilityCodec.writeSettings(AbilitySettings.NONE);
        assertTrue(helper, "none written when there are none", !bare.contains("source") && !bare.contains("target"));
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>Two abilities waiting on the same attribute both hear it change.</b>
     *
     * <p>⚠️⚠️ {@code Wait Attribute Change} was the first listener in this repo to remove itself
     * from inside its own callback, and {@code AttributeContainer} was dispatching over the live
     * list by index — so the listener registered <i>after</i> the one that fired was stepped over
     * and its ability hung, with nothing logged. One waiter could never see it; two can.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void twoAbilitiesWaitingOnOneAttributeBothHearIt(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, waitAttributeGraph());
        ticks(f.pig, 2);
        int first = f.system.grantAbility(f.ability, 1);
        int second = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "the first runs", f.system.tryActivateAbility(first));
        assertTrue(helper, "and so does the second", f.system.tryActivateAbility(second));
        ticks(f.pig, 2);
        assertEq(helper, "both are waiting", 0f, resumes(f), EPS);

        assertTrue(helper, "the effect applied", f.system.applyEffectToSelf(effect(COST_REF)));
        ticks(f.pig, 2);

        assertEq(helper, "⚠️ BOTH resumed — not just the one that happened to be first", 2f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>An ability starts because something happened, not because anything called it.</b>
     *
     * <p>Unreal's {@code EGameplayAbilityTriggerSource::GameplayEvent}. The ability declares the tag
     * it answers to and is never named by the sender — which is what makes it an asset a designer
     * adds to a body rather than a thing the character's script has to be edited to know about.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityIsStartedByTheEventItDeclaresATriggerFor(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, markingGraph());
        ticks(f.pig, 2);
        AbilityDef triggered = new AbilityDef(
                SWING_REF, f.ability.graph(), AbilitySettings.triggeredBy(AbilityTrigger.onEvent(EVENT_TAG)));
        f.system.grantAbility(triggered, 1);
        assertEq(helper, "nothing has happened yet", 0f, resumes(f), EPS);

        int answered = f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(EVENT_TAG)));
        ticks(f.pig, 2);

        assertEq(helper, "the event started it", 1f, answered, EPS);
        assertEq(helper, "and its graph ran", 1f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>Hierarchically</b>, like everything else about tags here: an ability that answers
     * {@code event.blocked} is started by {@code event.blocked.perfect}. A sender that adds detail
     * to what it reports must not silently stop reaching whoever asked for the general case.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTriggerAnswersAMoreSpecificEventToo(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, markingGraph());
        ticks(f.pig, 2);
        f.system.grantAbility(
                new AbilityDef(
                        SWING_REF, f.ability.graph(), AbilitySettings.triggeredBy(AbilityTrigger.onEvent(EVENT_TAG))),
                1);

        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(EVENT_TAG + ".perfect")));
        ticks(f.pig, 2);
        assertEq(helper, "the more specific event reached the general trigger", 1f, resumes(f), EPS);

        // and the other way round is NOT a match: a wait on the specific one ignores the general
        Fixture g = fixtureWith(helper, markingGraph());
        ticks(g.pig, 2);
        g.system.grantAbility(
                new AbilityDef(
                        SWING_REF,
                        g.ability.graph(),
                        AbilitySettings.triggeredBy(AbilityTrigger.onEvent(EVENT_TAG + ".perfect"))),
                1);
        g.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(EVENT_TAG)));
        ticks(g.pig, 2);
        assertEq(helper, "and a general event does not start a specific trigger", 0f, resumes(g), EPS);
        helper.succeed();
    }

    /**
     * The other half: an ability already running <b>waits</b> for an event — Unreal's
     * {@code UAbilityTask_WaitGameplayEvent}, and the payload's magnitude comes with it.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityTaskWaitsForAGameplayEvent(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, waitEventGraph());
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "it activates", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        assertEq(helper, "and waits", 0f, resumes(f), EPS);
        int before = f.system.eventListenerCount();
        assertTrue(helper, "on a listener it took on", before > 0);

        f.system.handleGameplayEvent(GameplayEventData.of(GameplayTag.of(EVENT_TAG)));
        ticks(f.pig, 2);
        assertEq(helper, "the event resumed the graph", 1f, resumes(f), EPS);

        f.system.endAbility(handle, true);
        ticks(f.pig, 2);
        assertEq(helper, "⚠️ and the ability ending handed the listener back", 0f, f.system.eventListenerCount(), EPS);
        helper.succeed();
    }

    // ---- ability tasks (doc 33 §26): the waits that are subscriptions ------------------------

    /** A tag this body is not born with, for the tag tasks to wait on. */
    private static final String WAITED_TAG = "state.charged";

    /**
     * {@code On Activate → Wait Gameplay Tag Added/Removed(tag) → Apply Effect(event mark)}.
     *
     * <p>⚠️ It never ends itself: the point of every test below is what the <b>wait</b> does, and an
     * ability that ended would sweep the wait up before anything could be observed about it.
     */
    private static CompoundTag waitTagGraph(boolean added) {
        return waitTagGraph(added, false);
    }

    /** The same, told whether to stop after its first answer. */
    private static CompoundTag waitTagGraph(boolean added, boolean onlyOnce) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = added
                ? addFunction(model, WaitGameplayTagAddedTask.class, "waitGameplayTagAdd", new Vector2f(200, 0))
                : addFunction(model, WaitGameplayTagRemovedTask.class, "waitGameplayTagRemove", new Vector2f(200, 0));
        setInputConstant(wait, "tag", WAITED_TAG);
        if (onlyOnce) {
            setInputConstant(wait, "onlyTriggerOnce", true);
        }
        wire(model, activate, "next", wait, "trigger");
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(400, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, wait, added ? "added" : "removed", mark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code On Activate → Wait Attribute Change(armor) → Apply Effect(event mark)}. */
    private static CompoundTag waitAttributeGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait =
                addFunction(model, WaitAttributeChangeTask.class, "waitForAttributeChange", new Vector2f(200, 0));
        // ⚠️⚠️ Stamina, and NOT armour, which is what this was written with first: armour on this
        // body has base 0 and a floor of 0 (AttributeSets.COMBAT), so the effect that was supposed to
        // move it was clamped back to where it started and the value never changed at all. The task
        // was right and the test was asking it to notice nothing happening.
        setInputConstant(wait, "attribute", AttributeSets.STAMINA);
        wire(model, activate, "next", wait, "trigger");
        NodeModel mark = addApplyEffectToSelf(model, new Vector2f(400, 0));
        setInputConstant(mark, EFFECT_CLASS_PIN, EVENT_MARK_REF);
        wire(model, wait, "onChange", mark, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** How many times a waiting task has resumed — one per fire. */
    private static float resumes(Fixture f) {
        return f.system.attribute(MARK_EVENTS);
    }

    /**
     * ⭐⭐⭐ <b>An ability can wait on something that is not the clock.</b>
     *
     * <p>The first ability task — Unreal's {@code UAbilityTask_WaitGameplayTagAdded}. The graph
     * stops at the wait and goes no further until the tag arrives, which is the verb an ability
     * graph did not have: a {@code Delay} could wait for a number of seconds, and nothing could
     * wait for something to <i>happen</i>.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityTaskWaitsForATagAndResumesWhenItArrives(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, waitTagGraph(true));
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "it activates", f.system.tryActivateAbility(handle));
        ticks(f.pig, 3);
        assertEq(helper, "and stops at the wait — the tag is not on the body", 0f, resumes(f), EPS);

        f.system.addLooseTag(GameplayTag.of(WAITED_TAG));
        ticks(f.pig, 2);
        assertEq(helper, "the tag arriving resumes the graph", 1f, resumes(f), EPS);
        assertTrue(
                helper,
                "and the ability is still running — a task does not end it",
                f.system.ability(handle).isActive());
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>The other half of the pair</b> — Unreal's {@code UAbilityTask_WaitGameplayTagRemoved},
     * and the arm of {@link #waitTagGraph} that had no caller for a round: three tests passed
     * {@code true} and the {@code false} branch was a node nothing built.
     *
     * <p>⚠️ The body is put INTO the state first. "Wait until it is over" on a body that was never
     * in it is the already-satisfied case, which the test below covers for the other node — here
     * that would make the wait fire at once and prove nothing about the removal.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityTaskWaitsForATagToLeave(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, waitTagGraph(false));
        ticks(f.pig, 2);
        f.system.addLooseTag(GameplayTag.of(WAITED_TAG));
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "it activates", f.system.tryActivateAbility(handle));
        ticks(f.pig, 3);
        assertEq(helper, "and stops at the wait — the tag is still on the body", 0f, resumes(f), EPS);

        f.system.removeLooseTag(GameplayTag.of(WAITED_TAG));
        ticks(f.pig, 2);
        assertEq(helper, "the tag leaving resumes the graph", 1f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A body already in the state being waited for answers now, not never.</b>
     *
     * <p>Unreal's task does the same, and the alternative is the failure an author cannot see: "wait
     * until stunned" on a body that is already stunned would hang until it was stunned a
     * <i>second</i> time, and the graph past it would simply never run.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagTaskThatIsAlreadySatisfiedFiresAtOnce(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, waitTagGraph(true));
        ticks(f.pig, 2);
        f.system.addLooseTag(GameplayTag.of(WAITED_TAG));
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "it activates", f.system.tryActivateAbility(handle));
        assertEq(helper, "and went straight through the wait", 1f, resumes(f), EPS);

        // ⚠️ and is still listening, as Unreal's Activate stays after it broadcasts
        f.system.removeLooseTag(GameplayTag.of(WAITED_TAG));
        f.system.addLooseTag(GameplayTag.of(WAITED_TAG));
        ticks(f.pig, 2);
        assertEq(helper, "the tag arriving again answers again", 2f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐ <b>A tag task keeps answering until the ability ends</b> — Unreal's default
     * ({@code OnlyTriggerOnce = false}) — <b>and answers once when told to</b>.
     *
     * <p>On the removal half, so both nodes' reading of the pin is covered: the added half's default is
     * the test above.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTagTaskToldOnlyOnceAnswersOnce(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, waitTagGraph(false, true));
        ticks(f.pig, 2);
        f.system.addLooseTag(GameplayTag.of(WAITED_TAG));
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "it activates", f.system.tryActivateAbility(handle));
        int listening = f.system.tagListenerCount();

        f.system.removeLooseTag(GameplayTag.of(WAITED_TAG));
        ticks(f.pig, 2);
        assertEq(helper, "the tag leaving answers", 1f, resumes(f), EPS);
        assertEq(helper, "and the wait let its listener go", listening - 1f, f.system.tagListenerCount(), EPS);

        f.system.addLooseTag(GameplayTag.of(WAITED_TAG));
        f.system.removeLooseTag(GameplayTag.of(WAITED_TAG));
        ticks(f.pig, 2);
        assertEq(helper, "so leaving again answers nothing", 1f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * ⭐⭐⭐ <b>Ending the ability gives the subscription back</b> — Unreal's
     * {@code bStopWhenAbilityEnds}, and the whole reason {@code AbilityTask} exists rather than a
     * node registering a listener itself.
     *
     * <p>⚠️⚠️⚠️ <b>The listener COUNT is the assertion, and "the graph did not resume" is not.</b>
     * This test was written the second way first and it passed with the teardown deleted — because a
     * resume onto an ended activation is refused by a second guard, so the graph stays quiet whether
     * or not anybody removed the listener. The leak is invisible from the outside: nothing
     * misbehaves, the body simply goes on hearing about tags for ever. Checked by deleting the
     * teardown and watching this go red.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void endingTheAbilityTakesTheWaitingTasksListenerBack(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, waitTagGraph(true));
        ticks(f.pig, 2);
        int before = f.system.tagListenerCount();
        int handle = f.system.grantAbility(f.ability, 1);
        assertTrue(helper, "it activates", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        assertEq(helper, "it is waiting", 0f, resumes(f), EPS);
        assertEq(helper, "on a listener it took on", before + 1f, f.system.tagListenerCount(), EPS);

        f.system.endAbility(handle, true);
        ticks(f.pig, 2);

        assertEq(
                helper,
                "⚠️ and the ability ending handed that listener back",
                (float) before,
                f.system.tagListenerCount(),
                EPS);
        // and the belt beside the braces: a resume onto an ended activation is refused too
        f.system.addLooseTag(GameplayTag.of(WAITED_TAG));
        ticks(f.pig, 3);
        assertEq(helper, "the tag arriving after the cancel resumes nothing", 0f, resumes(f), EPS);
        helper.succeed();
    }

    /**
     * The same shape on an attribute — Unreal's {@code UAbilityTask_WaitAttributeChange}. The
     * <b>current</b> value, so a modifier that never touches the base still counts as a change.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityTaskWaitsForAnAttributeToMove(GameTestHelper helper) {
        Fixture f = fixtureWith(helper, waitAttributeGraph());
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "it activates", f.system.tryActivateAbility(handle));
        ticks(f.pig, 3);
        assertEq(helper, "and waits — nothing has touched stamina", 0f, resumes(f), EPS);

        assertTrue(helper, "the effect applied", f.system.applyEffectToSelf(effect(COST_REF)));
        ticks(f.pig, 2);
        assertEq(helper, "stamina moving resumes the graph", 1f, resumes(f), EPS);
        helper.succeed();
    }
}
