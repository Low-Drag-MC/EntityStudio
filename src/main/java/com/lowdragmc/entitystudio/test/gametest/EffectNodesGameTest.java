package com.lowdragmc.entitystudio.test.gametest;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.script.EsEffectNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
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
 * <b>An effect reaching a body from a graph</b> — {@code Apply Effect} and {@code Get Attribute}
 * on a real entity, resolving a real reference, through the component that runs scripts.
 *
 * <p>The layer beneath is unit-tested; what only a world can show is the wiring: that a reference
 * typed into a node finds the asset, that the node knows whose body to change, and that what it
 * changed is what {@code Get Attribute} then reads.
 */
@GameTestHolder(EntityStudio.MODID)
public class EffectNodesGameTest {

    private static final float EPS = 1e-4f;
    private static final String SCRIPT_REF = "estest:effect_script";
    private static final String DAMAGE_REF = "estest:damage_one";
    private static final String BUFF_REF = "estest:a_buff";
    /** Names nothing in the library — a typo, or an asset renamed under a graph that still points at it. */
    private static final String MISSING_REF = "estest:no_such_effect";

    /** The author's first effect: one health, gone. */
    private static EffectDef damageOne() {
        return EffectDef.instant(DAMAGE_REF,
                EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f));
    }

    /** One this build cannot apply yet, so that "refused" is a thing the graph can observe. */
    private static EffectDef lastingBuff() {
        return EffectDef.builder(BUFF_REF).lasting(5f)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 10f))
                .build();
    }

    /**
     * {@code Begin Play → Apply Effect(damage) → applied → Apply Effect(buff) → refused}, and a
     * {@code Tick} that reads health into a variable every frame.
     */
    private static CompoundTag script() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel begin = addNode(model, EsScriptNodes.BeginPlay.class, new Vector2f(0, 0));
        NodeModel hurt = addNode(model, EsEffectNodes.ApplyEffect.class, new Vector2f(200, 0));
        setInputConstant(hurt, "effect", DAMAGE_REF);
        wire(model, begin, "next", hurt, "trigger");
        NodeModel setApplied = setFrom(model, "applied", hurt, "applied", 400, 0);
        wire(model, hurt, "next", setApplied, "trigger");

        NodeModel buff = addNode(model, EsEffectNodes.ApplyEffect.class, new Vector2f(600, 0));
        setInputConstant(buff, "effect", BUFF_REF);
        wire(model, setApplied, "next", buff, "trigger");
        NodeModel setRefused = setFrom(model, "buffApplied", buff, "applied", 800, 0);
        wire(model, buff, "next", setRefused, "trigger");

        // ⚠️ And one naming an effect the library has not got — a typo, or an asset that was
        // renamed under a graph that still points at the old name
        NodeModel missing = addNode(model, EsEffectNodes.ApplyEffect.class, new Vector2f(1000, 0));
        setInputConstant(missing, "effect", MISSING_REF);
        wire(model, setRefused, "next", missing, "trigger");
        NodeModel setMissing = setFrom(model, "missingApplied", missing, "applied", 1200, 0);
        wire(model, missing, "next", setMissing, "trigger");

        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 300));
        NodeModel read = addNode(model, EsEffectNodes.GetAttribute.class, new Vector2f(200, 450));
        setInputConstant(read, "attribute", AttributeSets.HEALTH);
        NodeModel setHealth = setFrom(model, "health", read, "value", 400, 300);
        wire(model, tick, "next", setHealth, "trigger");

        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private record Fixture(net.minecraft.world.entity.Entity pig, ScriptComponent script,
                           AbilitySystemComponent system) {
    }

    private static Fixture fixture(GameTestHelper helper) {
        CompoundTag scriptTag = script();
        buildFloor(helper);
        var pig = pig(helper, new BlockPos(1, 2, 1));
        var assets = withEffects(
                clipLibrary(ref -> null, ref -> SCRIPT_REF.equals(ref) ? scriptTag : null),
                ref -> switch (ref) {
                    case DAMAGE_REF -> damageOne();
                    case BUFF_REF -> lastingBuff();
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

    private static void ticks(net.minecraft.world.entity.Entity pig, int times) {
        for (int i = 0; i < times; i++) {
            frameThenTick(pig);
        }
    }

    /**
     * <b>The reference finds the asset, and the node changes the right body.</b> A graph that names
     * an effect and does nothing is the failure this covers, and it looks identical to a graph that
     * was never run.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectNamedInAGraphReachesTheBodyTheGraphIsOn(GameTestHelper helper) {
        Fixture f = fixture(helper);
        ticks(f.pig, 4);

        assertTrue(helper, "Begin Play applied it",
                Boolean.TRUE.equals(f.script.runner().variable("applied")));
        assertEq(helper, "and the body lost a health", 19f,
                f.system.attribute(AttributeSets.HEALTH), EPS);
        assertEq(helper, "which Get Attribute reads back", 19f,
                ((Number) f.script.runner().variable("health")).floatValue(), EPS);
        helper.succeed();
    }

    /**
     * A <b>lasting</b> effect applies too, and holds its modifier rather than moving a base.
     *
     * <p>⚠️ The two halves are the whole difference between the durations: the instant one took a
     * health permanently, and this one raised a ceiling that will come back down when it expires —
     * without anything having to remember what the ceiling was.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aLastingEffectHoldsItsModifierRatherThanMovingABase(GameTestHelper helper) {
        Fixture f = fixture(helper);
        ticks(f.pig, 4);

        assertTrue(helper, "the instant one applied",
                Boolean.TRUE.equals(f.script.runner().variable("applied")));
        assertTrue(helper, "and so did the lasting one",
                Boolean.TRUE.equals(f.script.runner().variable("buffApplied")));
        assertEq(helper, "which raised the ceiling", 30f,
                f.system.attribute(AttributeSets.MAX_HEALTH), EPS);
        assertEq(helper, "without touching its base", 20f,
                f.system.attributes().base(AttributeSets.MAX_HEALTH), EPS);
        assertEq(helper, "and it is on the body, as one active effect", 1,
                f.system.effects().list().size());
        helper.succeed();
    }

    /**
     * ⚠️ <b>A reference that names nothing is refused, and the graph can see that too.</b> Reporting
     * it as applied is the worst of the three outcomes: the graph carries on as though the damage
     * landed, and the only evidence is a number that did not move.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectReferenceThatNamesNothingIsRefused(GameTestHelper helper) {
        Fixture f = fixture(helper);
        ticks(f.pig, 4);

        assertTrue(helper, "the real one applied",
                Boolean.TRUE.equals(f.script.runner().variable("applied")));
        assertTrue(helper, "and the missing one did not",
                Boolean.FALSE.equals(f.script.runner().variable("missingApplied")));
        assertEq(helper, "so only one health was lost in the whole graph", 19f,
                f.system.attribute(AttributeSets.HEALTH), EPS);
        helper.succeed();
    }
}
