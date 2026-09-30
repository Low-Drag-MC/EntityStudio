package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectRemovalInfo;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagQuery;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectAppliedToSelfTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectBlockedImmunityTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectRemovedTask;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectStackChangeTask;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.member.Member;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.ScriptMembers;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

import java.util.List;
import java.util.function.Supplier;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

/**
 * <b>The effect tasks, placed as a script places them</b> (doc 33 §26) — Unreal's {@code WaitGameplayEffect*} ability
 * tasks, which are not hand-written nodes: each is a function of its task class, and the node the menu places for it
 * is the async one the script-member build gives every function returning a task with delegates
 * ({@code MemberNodes.CallTask}). So each test is also the framework's: the node starts the task, goes on by
 * {@code Then}, and fires a delegate's output with its payload's properties on the outputs.
 *
 * <p>Read off marks the graph applies to its own body, as {@link AbilityGameTest} reads them — an ability's variables
 * go when it ends, which is what most of these assert happened.
 */
@GameTestHolder(EntityStudio.MODID)
public class EffectTasksGameTest {

    private static final float EPS = 1e-4f;
    private static final String ABILITY = "estest:effect_task_ability";
    private static final String MARK_SET = "estest:effect_task_marks";
    private static final String HEARD = "estest:task_heard";
    private static final String OTHER = "estest:task_other";
    private static final String THEN = "estest:task_then";
    private static final String HEARD_REF = "estest:task_heard_mark";
    private static final String OTHER_REF = "estest:task_other_mark";
    private static final String THEN_REF = "estest:task_then_mark";
    private static final String BUFF_REF = "estest:task_buff";
    private static final String STACKING_REF = "estest:task_stacking";
    private static final String INSTANT_REF = "estest:task_instant";
    private static final GameplayTag MARKED = GameplayTag.of("buff.task.marked");
    private static final GameplayTag FIRE = GameplayTag.of("damage.task.fire");

    static {
        AttributeSets.define(AttributeSetDef.of(MARK_SET, AttributeDef.atLeast(HEARD, 0f, 0f),
                AttributeDef.atLeast(OTHER, 0f, 0f), AttributeDef.atLeast(THEN, 0f, 0f)));
    }

    private EffectTasksGameTest() {
    }

    private static EffectDef effect(String ref) {
        return switch (ref) {
            case HEARD_REF -> EffectDef.instant(HEARD_REF, EffectModifier.of(HEARD, ModOp.ADD_BASE, 1f));
            case OTHER_REF -> EffectDef.instant(OTHER_REF, EffectModifier.of(OTHER, ModOp.ADD_BASE, 1f));
            case THEN_REF -> EffectDef.instant(THEN_REF, EffectModifier.of(THEN, ModOp.ADD_BASE, 1f));
            case BUFF_REF -> EffectDef.builder(BUFF_REF).lasting(30f).build();
            case STACKING_REF -> EffectDef.builder(STACKING_REF).lasting(30f)
                    .stacking(Stacking.Type.AGGREGATE_BY_TARGET, 5).build();
            case INSTANT_REF -> EffectDef.instant(INSTANT_REF, EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE,
                    -1f));
            default -> null;
        };
    }

    private record Fixture(LivingEntity pig, AbilitySystemComponent system, int ability) {
        float marks(String attribute) {
            return system.attribute(attribute);
        }

        boolean running() {
            return system.ability(ability).isActive();
        }
    }

    private static Fixture fixture(GameTestHelper helper, CompoundTag graph) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        AbilityDef def = AbilityDef.of(ABILITY, graph);
        var assets = withAbilities(withEffects(clipLibrary(ref -> null, ref -> null), EffectTasksGameTest::effect),
                ref -> ABILITY.equals(ref) ? def : null);
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            AbilitySystemComponent system = new AbilitySystemComponent();
            system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT, MARK_SET));
            root.addComponent(system);
        });
        AbilitySystemComponent system = component.owner().getComponent(AbilitySystemComponent.class);
        for (int i = 0; i < 2; i++) {
            frameThenTick(pig);
        }
        return new Fixture(pig, system, system.grantAbility(def, 1));
    }

    /** An Apply Gameplay Effect To Self of {@code ref}, placed at {@code x}. */
    private static NodeModel apply(CustomGraphModelImpl model, String ref, float x, float y) {
        NodeModel node = addApplyEffectToSelf(model, new Vector2f(x, y));
        setInputConstant(node, EFFECT_CLASS_PIN, ref);
        return node;
    }

    private static NodeModel end(CustomGraphModelImpl model, float x, float y) {
        return addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(x, y));
    }

    // ---- the node itself ----

    /**
     * ⭐ <b>A task function is placed as a task node, and only where a task can be held</b> — the menu offers the effect
     * tasks in an ability's graph and not a character script's, as Unreal offers its latent ability calls only in a
     * {@code GameplayAbility} Blueprint; the node has {@code Then}, an output per delegate and the payload's properties,
     * and no pin for the owning ability.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTaskFunctionIsATaskNodeOfferedWhereATaskCanBeHeld(GameTestHelper helper) {
        Supplier<List<String>> inAbility = () -> offered(EsAbilityGraph.class);
        assertTrue(helper, "an ability's graph offers Wait For Gameplay Effect Removed: " + inAbility.get(),
                inAbility.get().contains("waitForGameplayEffectRemoved"));
        assertTrue(helper, "a character script's does not", !offered(EsScriptGraph.class)
                .contains("waitForGameplayEffectRemoved"));

        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel wait = addFunction(model, WaitGameplayEffectRemovedTask.class, "waitForGameplayEffectRemoved",
                new Vector2f(0, 0));
        assertTrue(helper, "placed as a task node", ((com.lowdragmc.lowdraglib2.nodegraphtookit.model.node
                .ICustomNodeModel) wait).getNode() instanceof MemberNodes.CallTask);
        for (String output : List.of("next", "onRemoved", "invalidHandle", MemberNodes.RESULT, "prematureRemoval",
                "stackCount", "effectContext")) {
            assertTrue(helper, "it has " + output, wait.getOutputsById().containsKey(output));
        }
        assertTrue(helper, "and a pin for the handle", wait.getInputsById().containsKey("handle"));
        assertTrue(helper, "but none for the ability it waits in", !wait.getInputsById().containsKey("owningAbility"));

        MemberNodes.mirror(model);
        String saved = model.serializeNBT(Platform.getFrozenRegistry()).toString();
        assertTrue(helper, "a save writes its delegates' outputs down, so a task that goes missing keeps its wires",
                saved.contains("flow\tonRemoved") && saved.contains("flow\tinvalidHandle"));
        helper.succeed();
    }

    private static List<String> offered(Class<?> graphType) {
        return ScriptMembers.byCategory(graphType).values().stream().flatMap(List::stream).map(Member::name).toList();
    }

    // ---- Wait For Gameplay Effect Removed ----

    /**
     * <pre>
     *   [Activate] → Apply(buff) → Wait For Gameplay Effect Removed(handle) →Then→ Apply(then)
     *                                                                        →On Removed→ Branch(premature) → Apply(heard) → End
     * </pre>
     */
    private static CompoundTag waitsForRemoval() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel buff = apply(model, BUFF_REF, 200, 0);
        wire(model, activate, "next", buff, "trigger");
        NodeModel wait = addFunction(model, WaitGameplayEffectRemovedTask.class, "waitForGameplayEffectRemoved",
                new Vector2f(400, 0));
        wire(model, buff, "next", wait, "trigger");
        wire(model, buff, MemberNodes.RESULT, wait, "handle");
        NodeModel then = apply(model, THEN_REF, 600, -150);
        wire(model, wait, "next", then, "trigger");
        NodeModel premature = addNode(model, BranchNode.class, new Vector2f(600, 0));
        wire(model, wait, "onRemoved", premature, "in");
        wire(model, wait, "prematureRemoval", premature, "cond");
        NodeModel heard = apply(model, HEARD_REF, 800, 0);
        wire(model, premature, "trueExec", heard, "trigger");
        wire(model, heard, "next", end(model, 1000, 0), "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⭐ <b>Wait For Gameplay Effect Removed</b> — the ability goes on by {@code Then}, and when the effect comes off
     * {@code On Removed} fires with its removal info on the outputs; once, and the task is done.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityWaitsForItsEffectToComeOff(GameTestHelper helper) {
        Fixture f = fixture(helper, waitsForRemoval());
        assertTrue(helper, "it starts", f.system.tryActivateAbility(f.ability));
        assertEq(helper, "went on by Then", 1f, f.marks(THEN), EPS);
        assertTrue(helper, "and is waiting", f.running());
        assertEq(helper, "nothing heard yet", 0f, f.marks(HEARD), EPS);

        f.system.removeEffect(f.system.effectNamed(BUFF_REF).handle());
        assertEq(helper, "On Removed fired, and its info said premature", 1f, f.marks(HEARD), EPS);
        assertTrue(helper, "and the ability ended down it", !f.running());
        helper.succeed();
    }

    /** <pre>[Activate] → Apply(instant) → Wait For Gameplay Effect Removed →Invalid Handle→ Apply(other) → End</pre> */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aHandleThatNamesNothingIsAnsweredAtOnce(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel hit = apply(model, INSTANT_REF, 200, 0);
        wire(model, activate, "next", hit, "trigger");
        NodeModel wait = addFunction(model, WaitGameplayEffectRemovedTask.class, "waitForGameplayEffectRemoved",
                new Vector2f(400, 0));
        wire(model, hit, "next", wait, "trigger");
        wire(model, hit, MemberNodes.RESULT, wait, "handle");
        NodeModel invalid = apply(model, OTHER_REF, 600, 0);
        wire(model, wait, "invalidHandle", invalid, "trigger");
        wire(model, invalid, "next", end(model, 800, 0), "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));

        assertTrue(helper, "it starts", f.system.tryActivateAbility(f.ability));
        assertEq(helper, "an instant effect's handle names nothing: Invalid Handle", 1f, f.marks(OTHER), EPS);
        assertTrue(helper, "and it ended down it", !f.running());
        helper.succeed();
    }

    /** ⚠️ <b>A task goes with its ability</b>: ended before the effect comes off, nothing is fired into it. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aTaskGoesWithItsAbility(GameTestHelper helper) {
        Fixture f = fixture(helper, waitsForRemoval());
        f.system.tryActivateAbility(f.ability);
        f.system.endAbility(f.ability, true);
        f.system.removeEffect(f.system.effectNamed(BUFF_REF).handle());
        assertEq(helper, "the removal came after the ability ended, and fired nothing", 0f, f.marks(HEARD), EPS);
        helper.succeed();
    }

    // ---- Wait For Gameplay Effect Stack Change ----

    /**
     * <pre>
     *   [Activate] → Apply(stacking) → Wait For Gameplay Effect Stack Change(handle) →On Change→ Branch(new ≥ 3) →
     *                                                                                 true: Apply(heard) → End
     *                                                                                 false: Apply(other)
     * </pre>
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityHearsEachStackAnEffectGains(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel stack = apply(model, STACKING_REF, 200, 0);
        wire(model, activate, "next", stack, "trigger");
        NodeModel wait = addFunction(model, WaitGameplayEffectStackChangeTask.class, "waitForGameplayEffectStackChange",
                new Vector2f(400, 0));
        wire(model, stack, "next", wait, "trigger");
        wire(model, stack, MemberNodes.RESULT, wait, "handle");
        NodeModel three = addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.compare.GreaterEqualNode.class,
                new Vector2f(600, 100));
        wire(model, wait, "newStackCount", three, "a");
        setInputConstant(three, "b", 3f);
        NodeModel enough = addNode(model, BranchNode.class, new Vector2f(800, 0));
        wire(model, wait, "onChange", enough, "in");
        wire(model, three, "out", enough, "cond");
        NodeModel heard = apply(model, HEARD_REF, 1000, 0);
        wire(model, enough, "trueExec", heard, "trigger");
        wire(model, heard, "next", end(model, 1200, 0), "trigger");
        NodeModel other = apply(model, OTHER_REF, 1000, 150);
        wire(model, enough, "falseExec", other, "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));

        f.system.tryActivateAbility(f.ability);
        f.system.applyEffect(EffectSpec.of(effect(STACKING_REF)), 0);
        assertEq(helper, "the second stack was heard, and its count read two", 1f, f.marks(OTHER), EPS);
        assertTrue(helper, "and it waits on", f.running());
        f.system.applyEffect(EffectSpec.of(effect(STACKING_REF)), 0);
        assertEq(helper, "the third was heard with its count", 1f, f.marks(HEARD), EPS);
        assertTrue(helper, "and it ended down it", !f.running());
        helper.succeed();
    }

    // ---- Wait Gameplay Effect Applied To Self ----

    /**
     * <pre>
     *   [Activate] → Wait Gameplay Effect Applied To Self(assetTagRequirements = Make(require buff.task.marked),
     *                triggerOnce) →On Applied→ Apply(heard) → End
     * </pre>
     *
     * <p>⚠️ Its own mark is an application too — which is why the filter is there: without it the task hears the mark
     * it applies in answer, and a Trigger Once is what stops that being for ever.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityHearsTheEffectsItsFiltersLetThrough(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel requirements = addFunction(model, GameplayTagRequirements.class, "makeGameplayTagRequirements",
                new Vector2f(200, 200));
        setInputConstant(requirements, "requireTags", GameplayTagContainer.of(MARKED).write());
        NodeModel wait = addFunction(model, WaitGameplayEffectAppliedToSelfTask.class,
                "waitGameplayEffectAppliedToSelf", new Vector2f(400, 0));
        wire(model, activate, "next", wait, "trigger");
        wire(model, requirements, MemberNodes.RESULT, wait, "assetTagRequirements");
        setInputConstant(wait, "triggerOnce", true);
        NodeModel heard = apply(model, HEARD_REF, 600, 0);
        wire(model, wait, "onApplied", heard, "trigger");
        wire(model, heard, "next", end(model, 800, 0), "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));

        f.system.tryActivateAbility(f.ability);
        f.system.applyEffect(EffectSpec.of(effect(BUFF_REF)), 0);
        assertEq(helper, "an effect without the tag is let past", 0f, f.marks(HEARD), EPS);
        f.system.applyEffect(EffectSpec.of(effect(BUFF_REF)).addDynamicAssetTags(GameplayTagContainer.of(MARKED)), 0);
        assertEq(helper, "one carrying it is heard", 1f, f.marks(HEARD), EPS);
        assertTrue(helper, "and it ended down it", !f.running());
        helper.succeed();
    }

    // ---- Wait Gameplay Effect Blocked By Immunity ----

    /** <pre>[Activate] → Wait Gameplay Effect Blocked By Immunity →Blocked→ Apply(heard) → End</pre> */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAbilityHearsAnImmunityTurnAnEffectAway(GameTestHelper helper) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel wait = addFunction(model, WaitGameplayEffectBlockedImmunityTask.class,
                "waitGameplayEffectBlockedByImmunity", new Vector2f(200, 0));
        wire(model, activate, "next", wait, "trigger");
        NodeModel heard = apply(model, HEARD_REF, 400, 0);
        wire(model, wait, "blocked", heard, "trigger");
        wire(model, heard, "next", end(model, 600, 0), "trigger");
        Fixture f = fixture(helper, model.serializeNBT(Platform.getFrozenRegistry()));
        f.system.applyEffect(EffectSpec.of(EffectDef.builder("estest:task_ward").infinite()
                .component(new EffectComponents.Immunity(GameplayTagQuery.matchingAny(GameplayTagContainer.of(FIRE))))
                .build()), 0);

        f.system.tryActivateAbility(f.ability);
        int refused = f.system.applyEffect(EffectSpec.of(EffectDef.builder("estest:task_burn").lasting(3f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(FIRE))).build()), 0);
        assertEq(helper, "the burn was turned away", -1, refused);
        assertEq(helper, "and the ability heard it", 1f, f.marks(HEARD), EPS);
        assertTrue(helper, "and ended down it", !f.running());
        helper.succeed();
    }

    /** The removal info a task hands over is the one a Break takes apart — its struct is a table. */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aRemovalInfoIsAStructAScriptTakesApart(GameTestHelper helper) {
        assertTrue(helper, "Effect Removal Info has a Break",
                ScriptMembers.of(EffectRemovalInfo.class).struct() != null);
        helper.succeed();
    }
}
