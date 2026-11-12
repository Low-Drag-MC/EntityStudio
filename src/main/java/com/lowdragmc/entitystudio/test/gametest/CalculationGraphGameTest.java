package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.CalculationDef;
import com.lowdragmc.entitystudio.core.effects.CalculationSettings;
import com.lowdragmc.entitystudio.core.effects.ConditionalEffect;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.ExecutionContext;
import com.lowdragmc.entitystudio.core.effects.ExecutionDef;
import com.lowdragmc.entitystudio.core.effects.ExecutionOutput;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.asset.CalculationCodec;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationGraph;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector2f;

/**
 * <b>A damage formula an author wrote</b> — {@code es_calculation}, the graph face of
 * {@code UGameplayEffectExecutionCalculation} (doc 33 §4.3).
 *
 * <h2>⚠️ Why a world test</h2>
 *
 * <p>The graph is the easy half. What only a world shows is the <b>chain</b>: an effect asset names
 * a calculation by reference, the reference is looked up in the <i>applier's</i> library, the tag
 * that comes back is turned into a runner, the runner is entered with a context nothing else in the
 * project produces, what it writes to a meta attribute is consumed, and the number ends up on a
 * health bar. Seven links, and six of them fail as "the hit did nothing".
 */
@GameTestHolder(EntityStudio.MODID)
public class CalculationGraphGameTest {

    private static final float EPS = 1e-4f;
    private static final String SCRIPT_REF = "estest:calc_script";
    private static final String STRIKE_EVENT = "strike";
    /** The effect whose one execution row names an authored formula. */
    private static final String STRIKE_REF = "estest:authored_strike";
    /** ⚠️ Mixed case on purpose — an id is its reference case-folded, and that has bitten twice. */
    private static final String FORMULA_REF = "estest:MyFormula";
    /** A formula that decides the hit is worth nothing and says so. */
    private static final String BLOCKED_FORMULA_REF = "estest:blocked_formula";

    private static final String IGNITE_REF = "estest:ignite";
    private static final String BURNING_TAG = "state.burning";
    /** The same subtraction, but as a document that declares only ONE of the two captures. */
    private static final String HALF_DECLARED_REF = "estest:half_declared";
    /** One that reads the row's passed-in tags, and a document that asks for them. */
    private static final String PASSED_IN_REF = "estest:passed_in";

    private static final String PASSED_IN_MUTE_REF = "estest:passed_in_mute";
    private static final String PASSED_TAG = "hit.critical";

    /**
     * <b>{@code dealt = attack power (source) − armour (target)}</b>, as a graph.
     *
     * <pre>
     *   [Event Calculate] ───────────────────────────► [Add Output Modifier es:damage]
     *   [Capture SOURCE es:attack_power] ─┐                          ▲
     *   [Capture TARGET es:armor] ────────┴─► [Subtract a−b] ────────┘
     * </pre>
     *
     * <p>⚠️ The two captures are the point of the test: a formula that read both off one side is
     * right by accident on a single body, which is why this file hits a <b>second</b> pig.
     */
    private static CompoundTag formula() {
        EsCalculationGraph graph = new EsCalculationGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel entry = addNode(model, EsCalculationNodes.OnCalculate.class, new Vector2f(0, 0));
        NodeModel power = addFunction(model, ExecutionContext.class, "captureAttribute", new Vector2f(0, 220));
        setInputConstant(power, "attribute", AttributeSets.ATTACK_POWER);
        setInputConstant(power, "side", AttributeCapture.Side.SOURCE);
        NodeModel armour = addFunction(model, ExecutionContext.class, "captureAttribute", new Vector2f(0, 360));
        setInputConstant(armour, "attribute", AttributeSets.ARMOR);
        setInputConstant(armour, "side", AttributeCapture.Side.TARGET);

        NodeModel minus =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.math.SubtractNode.class, new Vector2f(300, 280));
        wire(model, power, MemberNodes.RESULT, minus, "a");
        wire(model, armour, MemberNodes.RESULT, minus, "b");

        NodeModel out = addFunction(model, ExecutionOutput.class, "addOutputModifier", new Vector2f(600, 0));
        setInputConstant(out, "attribute", AttributeSets.DAMAGE);
        setInputConstant(out, "op", ModOp.ADD_BASE);
        wire(model, entry, "next", out, "trigger");
        wire(model, minus, "out", out, "magnitude");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** A formula as the library holds it — a <b>document</b>: the graph and the class defaults beside it (doc 33 §24). */
    private static CompoundTag declaring(CompoundTag graph, CalculationSettings settings) {
        return CalculationCodec.write(new CalculationDef("", graph, settings));
    }

    /** {@code [Event Calculate] → Branch(HasTag PASSED_IN) → AddOutput es:damage 5}. */
    private static CompoundTag passedInTagFormula() {
        EsCalculationGraph graph = new EsCalculationGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel entry = addNode(model, EsCalculationNodes.OnCalculate.class, new Vector2f(0, 0));
        NodeModel has = addFunction(model, ExecutionContext.class, "hasCapturedTag", new Vector2f(0, 220));
        setInputConstant(has, "tag", PASSED_TAG);
        setInputConstant(has, "side", ExecutionContext.TagSet.PASSED_IN);
        NodeModel branch =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new Vector2f(300, 0));
        wire(model, entry, "next", branch, "in");
        wire(model, has, MemberNodes.RESULT, branch, "cond");
        NodeModel out = addFunction(model, ExecutionOutput.class, "addOutputModifier", new Vector2f(600, 0));
        setInputConstant(out, "attribute", AttributeSets.DAMAGE);
        setInputConstant(out, "op", ModOp.ADD_BASE);
        setInputConstant(out, "magnitude", 5f);
        wire(model, branch, "trueExec", out, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * One that writes nothing and turns the row's conditional effects off — what a formula does when
     * it decides the hit was stopped.
     */
    private static CompoundTag blockedFormula() {
        EsCalculationGraph graph = new EsCalculationGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel entry = addNode(model, EsCalculationNodes.OnCalculate.class, new Vector2f(0, 0));
        NodeModel off = addFunction(model, ExecutionOutput.class, "setTriggerConditionalEffects", new Vector2f(300, 0));
        setInputConstant(off, "shouldTrigger", false);
        wire(model, entry, "next", off, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code Custom Script Event("strike", victim) → Apply Effect} — the only shape that has two bodies. */
    private static CompoundTag strikeScript(String effectRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel event = addNode(model, EsLatentNodes.CustomScriptEvent.class, new Vector2f(0, 0));
        setOption(event, "name", STRIKE_EVENT);
        setOption(
                event,
                EventParams.OPTION,
                EventParams.write(List.of(new EventParams.Param(
                        "victim",
                        com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers.fromType(
                                net.minecraft.world.entity.Entity.class)))));

        NodeModel strike = addFunction(
                model,
                com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent.class,
                "applyGameplayEffectToTarget",
                new Vector2f(300, 0));
        setInputConstant(strike, EFFECT_CLASS_PIN, effectRef);
        wire(model, event, EventParams.portId(0), strike, "targetEntity");
        wire(model, event, "next", strike, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static EffectDef strikeEffect(String formulaRef, boolean withIgnite) {
        // ⚠️ The row always carries the tag. Whether the formula SEES it is the formula's own
        // declaration — which is the thing under test, so the effect side must not vary.
        return EffectDef.builder(STRIKE_REF)
                .execution(new ExecutionDef(
                        formulaRef,
                        GameplayTagContainer.parse(PASSED_TAG),
                        List.of(),
                        withIgnite ? List.of(ConditionalEffect.of(IGNITE_REF)) : List.of()))
                .build();
    }

    private static EffectDef ignite() {
        return EffectDef.builder(IGNITE_REF)
                .lasting(30f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(BURNING_TAG)))
                .build();
    }

    private record Fixture(
            net.minecraft.world.entity.Entity pig, ScriptComponent script, AbilitySystemComponent system) {}

    private static Fixture attacker(GameTestHelper helper, String formulaRef, boolean withIgnite) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withCalculations(
                withEffects(
                        clipLibrary(ref -> null, ref -> SCRIPT_REF.equals(ref) ? strikeScript(STRIKE_REF) : null),
                        ref -> switch (ref) {
                            case STRIKE_REF -> strikeEffect(formulaRef, withIgnite);
                            case IGNITE_REF -> ignite();
                            default -> null;
                        }),
                ref -> switch (ref) {
                    // ⚠️ Compared case-INSENSITIVELY on purpose: a reference reaches the resolver as
                    // the author typed it, and a library that only answered the folded form would
                    // work for every all-lowercase test asset and fail for every real one.
                    case String r
                    when r.equalsIgnoreCase(FORMULA_REF) -> declaring(formula(), CalculationSettings.NONE);
                    case String r
                    when r.equalsIgnoreCase(BLOCKED_FORMULA_REF) ->
                        declaring(blockedFormula(), CalculationSettings.NONE);
                    // ⚠️⚠️ And one deliberately squatting on a built-in's name — see
                    // anAssetCannotShadowABuiltInFormula.
                    case String r
                    when r.equalsIgnoreCase(com.lowdragmc.entitystudio.core.effects.DamageExecution.ID) ->
                        declaring(blockedFormula(), CalculationSettings.NONE);
                    // ⚠️ Declares the TARGET's armour and nothing else, so the source capture the
                    // very same graph performs is one it is not allowed to make.
                    case String r
                    when r.equalsIgnoreCase(HALF_DECLARED_REF) ->
                        declaring(
                                formula(),
                                new CalculationSettings(
                                        List.of(AttributeCapture.of(
                                                AttributeSets.ARMOR, AttributeCapture.Side.TARGET, false)),
                                        false,
                                        List.of(),
                                        GameplayTagContainer.EMPTY));
                    case String r
                    when r.equalsIgnoreCase(PASSED_IN_REF) ->
                        declaring(
                                passedInTagFormula(),
                                new CalculationSettings(List.of(), true, List.of(), GameplayTagContainer.EMPTY));
                    // the same graph, declaring nothing — so the tags must not reach it
                    case String r
                    when r.equalsIgnoreCase(PASSED_IN_MUTE_REF) ->
                        declaring(passedInTagFormula(), CalculationSettings.NONE);
                    default -> null;
                });
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            root.addComponent(new AbilitySystemComponent());
            ScriptComponent scripted = new ScriptComponent();
            scripted.setScriptRef(SCRIPT_REF);
            root.addComponent(scripted);
        });
        var root = component.owner();
        return new Fixture(
                pig, root.getComponent(ScriptComponent.class), root.getComponent(AbilitySystemComponent.class));
    }

    private static Fixture victim(GameTestHelper helper) {
        var pig = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        var component = giveBlueprintUnresolved(
                pig,
                montageSlotBlueprint("idle"),
                clipLibrary(ref -> null, ref -> null),
                root -> root.addComponent(new AbilitySystemComponent()));
        var root = component.owner();
        return new Fixture(pig, null, root.getComponent(AbilitySystemComponent.class));
    }

    private static void ticks(net.minecraft.world.entity.Entity pig, int times) {
        for (int i = 0; i < times; i++) {
            frameThenTick(pig);
        }
    }

    /**
     * ⚠️⚠️⚠️ <b>A formula only reads what it declared</b> — Unreal's
     * {@code RelevantAttributesToCapture}, which is a <b>permission</b> and not a hint
     * ({@code AttemptCalculateCapturedAttributeMagnitude} returns false for anything else).
     *
     * <p>The graph is the identical one every other test here uses: attack power (source) minus
     * armour (target). The document declares the target's armour and nothing more, so the source
     * capture the same graph performs reads <b>0</b> — power 7, armour 2, and the answer is −2
     * rather than 5, which then does nothing to the health bar because a negative hit is not a heal.
     *
     * <p>⚠️ The reading is the damage, not a log line: a check that the warning was printed would
     * pass for an implementation that warned and then read the attribute anyway.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFormulaOnlyReadsWhatItDeclares(GameTestHelper helper) {
        Fixture attacker = attacker(helper, HALF_DECLARED_REF, false);
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 7f);
        victim.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        ticks(attacker.pig, 2);
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));

        assertEq(
                helper,
                "the undeclared capture read nothing, so nothing was dealt",
                0f,
                before - ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(),
                EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>The row's passed-in tags reach a formula that asked for them, and only that one.</b>
     * Unreal's {@code bRequiresPassedInTags}, and the default is off there too.
     *
     * <p>Two runs of the <b>same graph</b> against the <b>same effect row</b> — the only difference
     * is one word in the formula's Details — so nothing but the declaration can explain the two
     * answers.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void passedInTagsReachOnlyAFormulaThatAsked(GameTestHelper helper) {
        Fixture asking = attacker(helper, PASSED_IN_REF, false);
        Fixture victim = victim(helper);
        ticks(asking.pig, 2);
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();
        assertTrue(helper, "the strike went through", asking.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));
        assertEq(
                helper,
                "the formula that asked saw the row's tag",
                5f,
                before - ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(),
                EPS);

        Fixture mute = attacker(helper, PASSED_IN_MUTE_REF, false);
        Fixture second = victim(helper);
        ticks(mute.pig, 2);
        float was = ((net.minecraft.world.entity.LivingEntity) second.pig).getHealth();
        assertTrue(
                helper,
                "and the second strike went through",
                mute.script.callCustomScriptEvent(STRIKE_EVENT, second.pig));
        assertEq(
                helper,
                "the one that did not ask saw nothing, on the very same row",
                0f,
                was - ((net.minecraft.world.entity.LivingEntity) second.pig).getHealth(),
                EPS);
        helper.succeed();
    }

    /**
     * ⭐ <b>M3c's exit gate: a formula nobody wrote in Java decides what a hit is worth.</b>
     *
     * <p>Attack power 7 against armour 2 takes 5, and the only place that subtraction exists is in a
     * graph held in an asset.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAuthoredFormulaDecidesTheHit(GameTestHelper helper) {
        Fixture attacker = attacker(helper, FORMULA_REF, false);
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 7f);
        attacker.system.attributes().setBase(AttributeSets.ARMOR, 99f); // the attacker's is irrelevant
        victim.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        ticks(attacker.pig, 2);
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));

        assertEq(
                helper,
                "the graph's own subtraction reached the health bar",
                5f,
                before - ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(),
                EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️ <b>The captures are on the right sides.</b> The test above passes for a formula that read
     * armour off the attacker too, because the attacker's is 99 and the answer would be clamped —
     * so this one moves the numbers so the two readings cannot agree.
     *
     * <p>Attacker armour 0, victim armour 4, power 7 ⇒ ours says 3. A formula reading its own
     * armour would say 7.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void theCapturesComeOffTheSidesTheyName(GameTestHelper helper) {
        Fixture attacker = attacker(helper, FORMULA_REF, false);
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 7f);
        attacker.system.attributes().setBase(AttributeSets.ARMOR, 0f);
        victim.system.attributes().setBase(AttributeSets.ARMOR, 4f);
        ticks(attacker.pig, 2);
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));

        assertEq(
                helper,
                "power minus the VICTIM's armour",
                3f,
                before - ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(),
                EPS);
        helper.succeed();
    }

    /**
     * ⚠️ A formula can refuse the row's conditional effects, which is what a blocked hit does — "and
     * also set them on fire" firing off a hit that did nothing is the bug that makes players say the
     * armour is not working.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAuthoredFormulaCanRefuseTheConditionalEffects(GameTestHelper helper) {
        Fixture attacker = attacker(helper, BLOCKED_FORMULA_REF, true);
        Fixture victim = victim(helper);
        ticks(attacker.pig, 2);
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));

        assertEq(
                helper,
                "nothing landed",
                before,
                ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(),
                EPS);
        assertTrue(helper, "and nothing caught fire", !victim.system.ownedTags().hasTag(GameplayTag.of(BURNING_TAG)));
        helper.succeed();
    }

    /**
     * And the pair, so that "nothing caught fire" is not simply what this fixture always does: the
     * arithmetic formula lands a hit and the same conditional effect goes on.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLandedHitStillBringsItsConditionalEffect(GameTestHelper helper) {
        Fixture attacker = attacker(helper, FORMULA_REF, true);
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 5f);
        ticks(attacker.pig, 2);

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));

        assertTrue(helper, "and it set them alight", victim.system.ownedTags().hasTag(GameplayTag.of(BURNING_TAG)));
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>An asset cannot take a built-in formula's name.</b> The library above answers for
     * {@code es:damage_execution} with a formula that does nothing; the registry must win, so the
     * shipped one still runs and the hit still lands.
     *
     * <p>Without the ordering, dropping a file into a pack silently replaces the engine's own
     * arithmetic for every effect in the game that uses it — including other mods' — and the only
     * symptom is numbers being wrong.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anAssetCannotShadowABuiltInFormula(GameTestHelper helper) {
        Fixture attacker = attacker(helper, com.lowdragmc.entitystudio.core.effects.DamageExecution.ID, false);
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 6f);
        victim.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        ticks(attacker.pig, 2);
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));

        assertEq(
                helper,
                "the shipped formula ran, not the impostor",
                4f,
                before - ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(),
                EPS);
        helper.succeed();
    }

    /**
     * ⚠️⚠️⚠️ <b>A formula the library has not got does not become a free hit.</b> A missing
     * calculation leaves the row without an answer, and a row without an answer must not fire the
     * effects it would have gated — the same rule a missing built-in already follows.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aFormulaTheLibraryHasNotGotStopsTheRow(GameTestHelper helper) {
        Fixture attacker = attacker(helper, "estest:no_such_formula", true);
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 5f);
        ticks(attacker.pig, 2);
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();

        assertTrue(helper, "the strike went through", attacker.script.callCustomScriptEvent(STRIKE_EVENT, victim.pig));

        assertEq(
                helper,
                "nothing landed",
                before,
                ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(),
                EPS);
        assertTrue(
                helper,
                "and nothing caught fire either",
                !victim.system.ownedTags().hasTag(GameplayTag.of(BURNING_TAG)));
        helper.succeed();
    }
}
