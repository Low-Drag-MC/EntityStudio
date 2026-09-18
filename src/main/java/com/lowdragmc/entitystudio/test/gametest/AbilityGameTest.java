package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySpec;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsEffectNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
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

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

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
 * <p>An activation's runner goes away with the activation, so a variable it set cannot be read after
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

    private static EffectDef damageOne() {
        return EffectDef.instant(DAMAGE_REF,
                EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
    }

    private static EffectDef endMark() {
        return EffectDef.instant(END_MARK_REF,
                EffectModifier.of(AttributeSets.STAMINA, ModOp.ADD_BASE, -1f));
    }

    private static EffectDef cancelMark() {
        return EffectDef.instant(CANCEL_MARK_REF,
                EffectModifier.of(AttributeSets.ARMOR, ModOp.ADD_BASE, 1f));
    }

    private static EffectDef effect(String ref) {
        return switch (ref) {
            case DAMAGE_REF -> damageOne();
            case END_MARK_REF -> endMark();
            case CANCEL_MARK_REF -> cancelMark();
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
        NodeModel from = activate;
        String pin = "next";
        if (castSeconds > 0f) {
            NodeModel wait = addNode(model, EsLatentNodes.Delay.class, new Vector2f(300, 0));
            setInputConstant(wait, "duration", castSeconds);
            wire(model, activate, "next", wait, "trigger");
            from = wait;
            pin = "completed";
        }
        NodeModel hurt = addNode(model, EsEffectNodes.ApplyEffect.class, new Vector2f(600, 0));
        setInputConstant(hurt, EsEffectNodes.EFFECT_PIN, DAMAGE_REF);
        wire(model, from, pin, hurt, "trigger");
        if (endItself) {
            NodeModel end = addNode(model, EsAbilityGraphNodes.EndSelf.class, new Vector2f(900, 0));
            wire(model, hurt, "next", end, "trigger");
        }

        NodeModel ended = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 400));
        NodeModel mark = addNode(model, EsEffectNodes.ApplyEffect.class, new Vector2f(300, 400));
        setInputConstant(mark, EsEffectNodes.EFFECT_PIN, END_MARK_REF);
        wire(model, ended, "next", mark, "trigger");
        NodeModel branch = addNode(model,
                com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new Vector2f(600, 400));
        wire(model, ended, "wasCancelled", branch, "cond");
        wire(model, mark, "next", branch, "in");
        NodeModel cancelled = addNode(model, EsEffectNodes.ApplyEffect.class, new Vector2f(900, 400));
        setInputConstant(cancelled, EsEffectNodes.EFFECT_PIN, CANCEL_MARK_REF);
        wire(model, branch, "trueExec", cancelled, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static AbilityDef swing(float castSeconds, boolean endItself) {
        return AbilityDef.of(SWING_REF, abilityGraph(castSeconds, endItself));
    }

    private record Fixture(net.minecraft.world.entity.Entity pig, ScriptComponent script,
                           AbilitySystemComponent system, AbilityDef ability) {
    }

    private static Fixture fixture(GameTestHelper helper, boolean endItself) {
        return fixture(helper, 0f, endItself);
    }

    private static Fixture fixture(GameTestHelper helper, float castSeconds, boolean endItself) {
        AbilityDef ability = swing(castSeconds, endItself);
        buildFloor(helper);
        var pig = pig(helper, new BlockPos(1, 2, 1));
        var assets = withAbilities(withEffects(
                        clipLibrary(ref -> null, ref -> null),
                        AbilityGameTest::effect),
                ref -> SWING_REF.equals(ref) ? ability : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            root.addComponent(new AbilitySystemComponent());
            ScriptComponent scripted = new ScriptComponent();
            scripted.setScriptRef(SCRIPT_REF);
            root.addComponent(scripted);
        });
        var root = component.owner();
        return new Fixture(pig, root.getComponent(ScriptComponent.class),
                root.getComponent(AbilitySystemComponent.class), ability);
    }

    private static void ticks(net.minecraft.world.entity.Entity pig, int times) {
        for (int i = 0; i < times; i++) {
            frameThenTick(pig);
        }
    }

    private static float health(Fixture f) {
        return f.system.attribute(AttributeSets.HEALTH);
    }

    /** How many times {@code On End Ability} has run — stamina starts at 20 and goes down one per end. */
    private static float ends(Fixture f) {
        return 20f - f.system.attribute(AttributeSets.STAMINA);
    }

    /** How many of those ends were cancellations — armour goes up one per cancelled end. */
    private static float cancellations(Fixture f) {
        return f.system.attribute(AttributeSets.ARMOR);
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
        assertTrue(helper, "leaving the grant ready again", !f.system.ability(handle).isActive());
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
        // OnActivate, Delay, ApplyEffect, EndSelf, OnEnd, ApplyEffect, Branch, ApplyEffect
        assertEq(helper, "with every node it was authored with", 8,
                runner.graph().graphModel.getNodeModels().size());
        assertEq(helper, "including its entry", 1,
                runner.graph().entriesOf(EsAbilityGraphNodes.OnActivate.class).size());
        assertEq(helper, "and the wait, which is a script node in an ability graph", 1,
                runner.graph().entriesOf(EsLatentNodes.Delay.class).size());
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
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityWaitsInsideItsOwnGraph(GameTestHelper helper) {
        Fixture f = fixture(helper, 0.5f, true);
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "it starts", f.system.tryActivateAbility(handle));
        ticks(f.pig, 2);
        assertTrue(helper, "and is still running, because it is winding up",
                f.system.ability(handle).isActive());
        // ⚠️ "Active" alone would also be true of an ability whose graph stopped at a dead end. The
        // pending wait is what says the wind-up is a wind-up.
        var running = f.system.activation(handle);
        assertTrue(helper, "there is an activation on the body", running != null);
        assertTrue(helper, "whose graph has not thrown", !running.runner().hasFailed());
        assertTrue(helper, "and which is waiting on something", running.isWaiting());
        assertEq(helper, "the wait is a timer on the body's tree", 1,
                f.system.owner().tree().timers().size());
        // ⚠️⚠️ And that tree is the one the entity ticks. This is not a tautology and it is here
        // because it was false: the fixture used to adopt the body into a SECOND PrefabInstance to
        // give it a library, and nothing advances a detached tree's timers — so the wind-up above
        // waited for ever while every other assertion in the file stayed green.
        assertTrue(helper, "which is the tree the entity ticks",
                f.system.owner().tree() == com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime
                        .instance(f.pig, MoverPrefabs.MOUNT));
        assertEq(helper, "with nothing hurt yet", 20f, health(f), EPS);
        assertEq(helper, "and no end yet", 0f, ends(f), EPS);
        // ⚠️ A press during the wind-up is refused — the same rule as a mashed key, and the reason
        // "it is still running" has to be true for a wait rather than only for a stuck ability.
        assertTrue(helper, "a second press during the wind-up is refused",
                !f.system.tryActivateAbility(handle));

        ticks(f.pig, 14);   // 0.5 s is ten ticks; a few more for the resume to land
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
        assertTrue(helper, "and cancelling it succeeds", f.system.endAbility(handle, true));
        assertEq(helper, "its On End ran", 1f, ends(f), EPS);
        assertEq(helper, "as a cancellation", 1f, cancellations(f), EPS);

        ticks(f.pig, 20);   // well past when the wind-up would have finished
        assertEq(helper, "and the cast never landed", 20f, health(f), EPS);
        assertEq(helper, "nor did the end run twice", 1f, ends(f), EPS);
        helper.succeed();
    }

    /**
     * ⚠️ <b>An ability that is already running is refused</b> — Unreal's default, and the reason a
     * mashed key does not restart a swing. This is the assertion a re-entrancy bug fails.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityThatIsStillRunningRefusesToStartAgain(GameTestHelper helper) {
        Fixture f = fixture(helper, false);   // ⚠️ its graph does NOT end it
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);

        assertTrue(helper, "the first activation starts it", f.system.tryActivateAbility(handle));
        assertTrue(helper, "and it is still running, because its graph never ended it",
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
     * ⚠️⚠️ <b>Revoking a running ability ends it as a cancellation</b>, so that nothing it had
     * claimed is left held by a grant nothing can reach any more — and so that its {@code On End}
     * can tell it was taken away rather than finished.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void revokingARunningAbilityCancelsIt(GameTestHelper helper) {
        Fixture f = fixture(helper, false);   // never ends itself
        ticks(f.pig, 2);
        int handle = f.system.grantAbility(f.ability, 1);
        f.system.tryActivateAbility(handle);

        AbilitySpec spec = f.system.ability(handle);
        assertTrue(helper, "it is running", spec.isActive());
        assertTrue(helper, "and revoking it succeeds", f.system.revokeAbility(handle));
        assertTrue(helper, "having ended it on the way out", !spec.isActive());
        assertEq(helper, "which its On End saw", 1f, ends(f), EPS);
        assertEq(helper, "as a cancellation", 1f, cancellations(f), EPS);
        assertTrue(helper, "and it is gone", f.system.ability(handle) == null);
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
        addNode(empty.graphModel, EsEffectNodes.ApplyEffect.class, new Vector2f(0, 0));
        int handle = f.system.grantAbility(
                AbilityDef.of("estest:no_entry", empty.graphModel.serializeNBT(Platform.getFrozenRegistry())), 1);

        assertTrue(helper, "it is refused", !f.system.tryActivateAbility(handle));
        assertTrue(helper, "and left ready rather than stuck running",
                !f.system.ability(handle).isActive());
        assertEq(helper, "having changed nothing", 20f, health(f), EPS);
        helper.succeed();
    }
}
