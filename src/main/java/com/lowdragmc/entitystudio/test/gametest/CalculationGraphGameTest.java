package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.AttributeCapture;
import com.lowdragmc.entitystudio.core.effects.ConditionalEffect;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.ExecutionDef;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationGraph;
import com.lowdragmc.entitystudio.runtime.script.EsCalculationNodes;
import com.lowdragmc.entitystudio.runtime.script.EsEffectNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EventParams;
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

import java.util.List;

import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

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
        NodeModel power = addNode(model, EsCalculationNodes.Capture.class, new Vector2f(0, 220));
        setOption(power, "attribute", AttributeSets.ATTACK_POWER);
        setOption(power, "side", AttributeCapture.Side.SOURCE.name());
        NodeModel armour = addNode(model, EsCalculationNodes.Capture.class, new Vector2f(0, 360));
        setOption(armour, "attribute", AttributeSets.ARMOR);
        setOption(armour, "side", AttributeCapture.Side.TARGET.name());

        NodeModel minus = addNode(model,
                com.lowdragmc.kilagraph.blueprint.nodes.math.SubtractNode.class, new Vector2f(300, 280));
        wire(model, power, "value", minus, "a");
        wire(model, armour, "value", minus, "b");

        NodeModel out = addNode(model, EsCalculationNodes.AddOutput.class, new Vector2f(600, 0));
        setOption(out, "attribute", AttributeSets.DAMAGE);
        setOption(out, "op", ModOp.ADD_BASE.name());
        wire(model, entry, "next", out, "trigger");
        wire(model, minus, "out", out, "magnitude");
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
        NodeModel off = addNode(model, EsCalculationNodes.SetTriggerConditionals.class, new Vector2f(300, 0));
        setInputConstant(off, "should", false);
        wire(model, entry, "next", off, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** {@code Custom Event("strike", victim) → Apply Effect} — the only shape that has two bodies. */
    private static CompoundTag strikeScript(String effectRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel event = addNode(model, EsLatentNodes.CustomEvent.class, new Vector2f(0, 0));
        setOption(event, "name", STRIKE_EVENT);
        setOption(event, EventParams.OPTION, EventParams.write(List.of(new EventParams.Param("victim",
                com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandleHelpers
                        .fromType(net.minecraft.world.entity.Entity.class)))));

        NodeModel strike = addNode(model, EsEffectNodes.ApplyEffect.class, new Vector2f(300, 0));
        setInputConstant(strike, EsEffectNodes.EFFECT_PIN, effectRef);
        wire(model, event, EventParams.portId(0), strike, "entity");
        wire(model, event, "next", strike, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static EffectDef strikeEffect(String formulaRef, boolean withIgnite) {
        return EffectDef.builder(STRIKE_REF)
                .execution(new ExecutionDef(formulaRef, GameplayTagContainer.EMPTY, List.of(),
                        withIgnite ? List.of(ConditionalEffect.of(IGNITE_REF)) : List.of()))
                .build();
    }

    private static EffectDef ignite() {
        return EffectDef.builder(IGNITE_REF).lasting(30f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(BURNING_TAG)))
                .build();
    }

    private record Fixture(net.minecraft.world.entity.Entity pig, ScriptComponent script,
                           AbilitySystemComponent system) {
    }

    private static Fixture attacker(GameTestHelper helper, String formulaRef, boolean withIgnite) {
        buildFloor(helper);
        var pig = withPlayerHealth(pig(helper, new BlockPos(1, 2, 1)));
        var assets = withCalculations(
                withEffects(clipLibrary(ref -> null, ref -> SCRIPT_REF.equals(ref)
                                ? strikeScript(STRIKE_REF) : null),
                        ref -> switch (ref) {
                            case STRIKE_REF -> strikeEffect(formulaRef, withIgnite);
                            case IGNITE_REF -> ignite();
                            default -> null;
                        }),
                ref -> switch (ref) {
                    // ⚠️ Compared case-INSENSITIVELY on purpose: a reference reaches the resolver as
                    // the author typed it, and a library that only answered the folded form would
                    // work for every all-lowercase test asset and fail for every real one.
                    case String r when r.equalsIgnoreCase(FORMULA_REF) -> formula();
                    case String r when r.equalsIgnoreCase(BLOCKED_FORMULA_REF) -> blockedFormula();
                    // ⚠️⚠️ And one deliberately squatting on a built-in's name — see
                    // anAssetCannotShadowABuiltInFormula.
                    case String r when r.equalsIgnoreCase(
                            com.lowdragmc.entitystudio.core.effects.DamageExecution.ID) -> blockedFormula();
                    default -> null;
                });
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            root.addComponent(new AbilitySystemComponent());
            ScriptComponent scripted = new ScriptComponent();
            scripted.setScriptRef(SCRIPT_REF);
            root.addComponent(scripted);
        });
        var root = component.owner();
        return new Fixture(pig, root.getComponent(ScriptComponent.class),
                root.getComponent(AbilitySystemComponent.class));
    }

    private static Fixture victim(GameTestHelper helper) {
        var pig = withPlayerHealth(pig(helper, new BlockPos(3, 2, 3)));
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"),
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
        attacker.system.attributes().setBase(AttributeSets.ARMOR, 99f);   // the attacker's is irrelevant
        victim.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        ticks(attacker.pig, 2);
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();

        assertTrue(helper, "the strike went through", attacker.script.callEvent(STRIKE_EVENT, victim.pig));

        assertEq(helper, "the graph's own subtraction reached the health bar", 5f,
                before - ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(), EPS);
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

        assertTrue(helper, "the strike went through", attacker.script.callEvent(STRIKE_EVENT, victim.pig));

        assertEq(helper, "power minus the VICTIM's armour", 3f,
                before - ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(), EPS);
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

        assertTrue(helper, "the strike went through", attacker.script.callEvent(STRIKE_EVENT, victim.pig));

        assertEq(helper, "nothing landed", before,
                ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(), EPS);
        assertTrue(helper, "and nothing caught fire",
                !victim.system.ownedTags().hasTag(GameplayTag.of(BURNING_TAG)));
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

        assertTrue(helper, "the strike went through", attacker.script.callEvent(STRIKE_EVENT, victim.pig));

        assertTrue(helper, "and it set them alight",
                victim.system.ownedTags().hasTag(GameplayTag.of(BURNING_TAG)));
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
        Fixture attacker = attacker(helper,
                com.lowdragmc.entitystudio.core.effects.DamageExecution.ID, false);
        Fixture victim = victim(helper);
        attacker.system.attributes().setBase(AttributeSets.ATTACK_POWER, 6f);
        victim.system.attributes().setBase(AttributeSets.ARMOR, 2f);
        ticks(attacker.pig, 2);
        float before = ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth();

        assertTrue(helper, "the strike went through", attacker.script.callEvent(STRIKE_EVENT, victim.pig));

        assertEq(helper, "the shipped formula ran, not the impostor", 4f,
                before - ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(), EPS);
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

        assertTrue(helper, "the strike went through", attacker.script.callEvent(STRIKE_EVENT, victim.pig));

        assertEq(helper, "nothing landed", before,
                ((net.minecraft.world.entity.LivingEntity) victim.pig).getHealth(), EPS);
        assertTrue(helper, "and nothing caught fire either",
                !victim.system.ownedTags().hasTag(GameplayTag.of(BURNING_TAG)));
        helper.succeed();
    }
}
