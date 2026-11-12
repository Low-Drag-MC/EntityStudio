package com.lowdragmc.entitystudio.test.gametest;

import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.loaded;
import static com.lowdragmc.entitystudio.test.gametest.AbilityCopies.tell;
import static com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers.*;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectContext;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectMagnitude;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.EffectRemovalInfo;
import com.lowdragmc.entitystudio.core.effects.EffectSpec;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.test.gametest.AbilityCopies.Copy;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * <b>The ability system tells what happens to effects</b> (doc 33 §26) — Unreal's effect delegates on the component,
 * with the other body named: an effect applied to one body is told to it and to whoever applied it, a period on both,
 * and a script on the body hears the same through its entries.
 *
 * <p>⚠️ Two bodies, because a delegate that names the wrong one of them is right in every one-body test: the body that
 * applies an effect to itself is its own instigator.
 */
@GameTestHolder(EntityStudio.MODID)
public class EffectEventsGameTest {

    private static final float EPS = 1e-4f;
    private static final String SCRIPT_REF = "estest:effect_events_script";
    private static final GameplayTag HEARD = GameplayTag.of("buff.heard");
    private static final GameplayTag TOTEM = GameplayTag.of("buff.totem");
    private static final GameplayTag ENRAGED = GameplayTag.of("state.enraged");

    private EffectEventsGameTest() {}

    private static EffectDef heard() {
        return EffectDef.builder("estest:heard")
                .lasting(20f)
                .component(new EffectComponents.AssetTags(GameplayTagContainer.of(HEARD)))
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 1f))
                .build();
    }

    private static EffectDef unheard() {
        return EffectDef.builder("estest:unheard")
                .lasting(20f)
                .modifier(EffectModifier.of(AttributeSets.MAX_HEALTH, ModOp.ADD_BASE, 1f))
                .build();
    }

    private static EffectDef poison() {
        return EffectDef.builder("estest:events_poison")
                .lasting(2.5f)
                .every(1f, false)
                .modifier(EffectModifier.of(AttributeSets.HEALTH, ModOp.ADD_BASE, -1f))
                .build();
    }

    /** +3 armour, counted only when the one who applied it was enraged when the spec was made. */
    private static EffectDef rage() {
        return EffectDef.builder("estest:rage")
                .lasting(20f)
                .modifier(new EffectModifier(
                        AttributeRef.of(AttributeSets.ARMOR),
                        ModOp.ADD_BASE,
                        EffectMagnitude.constant(3f),
                        GameplayTagContainer.of(ENRAGED),
                        GameplayTagContainer.EMPTY))
                .build();
    }

    private record Body(
            net.minecraft.world.entity.Entity pig, @Nullable ScriptComponent script, AbilitySystemComponent system) {}

    private static Body body(GameTestHelper helper, BlockPos at, @Nullable CompoundTag script) {
        var pig = withPlayerHealth(pig(helper, at));
        var assets = withEffects(
                clipLibrary(ref -> null, ref -> SCRIPT_REF.equals(ref) ? script : null), ref -> switch (ref) {
                    case "estest:heard" -> heard();
                    case "estest:unheard" -> unheard();
                    default -> null;
                });
        var component = giveBlueprintUnresolved(pig, montageSlotBlueprint("idle"), assets, root -> {
            root.addComponent(new AbilitySystemComponent());
            if (script != null) {
                ScriptComponent scripted = new ScriptComponent();
                scripted.setScriptRef(SCRIPT_REF);
                root.addComponent(scripted);
            }
        });
        var root = component.owner();
        return new Body(pig, root.getComponent(ScriptComponent.class), root.getComponent(AbilitySystemComponent.class));
    }

    private static void ticks(net.minecraft.world.entity.Entity pig, int times) {
        for (int i = 0; i < times; i++) {
            frameThenTick(pig);
        }
    }

    /** A spec {@code from} makes, naming its body as the instigator — what an ability's outgoing spec is. */
    private static EffectSpec from(Body from, EffectDef def) {
        return from.system.makeOutgoingSpec(def, 1, EffectContext.from(from.pig, from.pig));
    }

    /**
     * ⚠️⚠️ <b>An effect one body applies to another is told to both, each naming the other</b> — Unreal's
     * {@code OnGameplayEffectAppliedDelegateToSelf} on the receiver with the instigator's ability system, and then
     * {@code …ToTarget} on the instigator with the receiver's ({@code AbilitySystemComponent.cpp:1170-1176}); a period
     * the same way ({@code GameplayEffect.cpp:4788-4792}).
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anEffectOnAnotherBodyIsToldToBothOfThem(GameTestHelper helper) {
        buildFloor(helper);
        Body attacker = body(helper, new BlockPos(1, 2, 1), null);
        Body victim = body(helper, new BlockPos(3, 2, 3), null);
        ticks(attacker.pig, 2);
        ticks(victim.pig, 2);
        List<String> told = new ArrayList<>();
        victim.system
                .onGameplayEffectAppliedToSelf()
                .add(applied -> told.add("victim: applied by "
                        + (applied.abilitySystem() == attacker.system ? "the attacker" : applied.abilitySystem())));
        attacker.system
                .onGameplayEffectAppliedToTarget()
                .add(applied -> told.add("attacker: applied to "
                        + (applied.abilitySystem() == victim.system ? "the victim" : applied.abilitySystem())));
        victim.system
                .onPeriodicGameplayEffectExecuteOnSelf()
                .add(applied -> told.add("victim: period by "
                        + (applied.abilitySystem() == attacker.system ? "the attacker" : applied.abilitySystem())));
        attacker.system
                .onPeriodicGameplayEffectExecuteOnTarget()
                .add(applied -> told.add("attacker: period on "
                        + (applied.abilitySystem() == victim.system ? "the victim" : applied.abilitySystem())));

        int handle = victim.system.applyEffect(from(attacker, poison()), attacker.pig.getId());
        assertTrue(helper, "the poison went on", handle > 0);
        assertEq(
                helper,
                "told to both, the receiver first",
                List.of("victim: applied by the attacker", "attacker: applied to the victim"),
                told);

        told.clear();
        ticks(victim.pig, 45); // 2.25 s of a 2.5 s poison ticking each second: two periods
        assertEq(
                helper,
                "each period told to both",
                List.of(
                        "victim: period by the attacker",
                        "attacker: period on the victim",
                        "victim: period by the attacker",
                        "attacker: period on the victim"),
                told);
        helper.succeed();
    }

    /**
     * ⚠️ <b>A source requirement asks what the applier held when it made the spec</b> — captured into it, Unreal's
     * {@code CapturedSourceTags} — not what the receiver holds, which is what a spec with an applier used to be asked.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aSourceRequirementAsksWhatTheApplierHeld(GameTestHelper helper) {
        buildFloor(helper);
        Body attacker = body(helper, new BlockPos(1, 2, 1), null);
        Body victim = body(helper, new BlockPos(3, 2, 3), null);
        ticks(attacker.pig, 2);
        ticks(victim.pig, 2);
        victim.system.addLooseTag(ENRAGED);

        int calm = victim.system.applyEffect(from(attacker, rage()), attacker.pig.getId());
        assertEq(
                helper,
                "a calm attacker's rage does not count, however enraged the victim is",
                0f,
                victim.system.attribute(AttributeSets.ARMOR),
                EPS);
        victim.system.removeEffect(calm);

        attacker.system.addLooseTag(ENRAGED);
        EffectSpec made = from(attacker, rage());
        attacker.system.removeLooseTag(ENRAGED);
        victim.system.applyEffect(made, attacker.pig.getId());
        assertEq(
                helper,
                "an attacker enraged when the spec was made counts, though no longer enraged",
                3f,
                victim.system.attribute(AttributeSets.ARMOR),
                EPS);
        helper.succeed();
    }

    /**
     * <b>A script hears its body given and losing effects</b> — the entries over the same delegates, with the asset-tag
     * filter and the removal's info through its Break.
     *
     * <pre>
     *   [On Gameplay Effect Applied To Self (assetTag = buff.heard)] → appliedEffect = effect
     *   [On Gameplay Effect Removed]                                 → removedEffect = effect;
     *                                                                  premature = Break(removalInfo).prematureRemoval
     * </pre>
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void aScriptHearsItsBodyGivenAndLosingEffects(GameTestHelper helper) {
        buildFloor(helper);
        Body body = body(helper, new BlockPos(1, 2, 1), listeningScript());
        ticks(body.pig, 3);

        body.system.applyEffect(EffectSpec.of(unheard()), 0);
        assertTrue(
                helper,
                "an effect without the filter's tag is not heard",
                body.script.runner().variable("appliedEffect") == null);
        int handle = body.system.applyEffect(EffectSpec.of(heard()), 0);
        assertEq(helper, "one with it is", "estest:heard", body.script.runner().variable("appliedEffect"));

        body.system.removeEffect(handle);
        assertEq(
                helper,
                "its removal is heard",
                "estest:heard",
                body.script.runner().variable("removedEffect"));
        assertEq(
                helper,
                "and was premature: it was taken off",
                true,
                body.script.runner().variable("premature"));
        helper.succeed();
    }

    private static CompoundTag listeningScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel applied = GraphAuthoring.addEvent(
                model, AbilitySystemComponent.ON_GAMEPLAY_EFFECT_APPLIED_TO_SELF, new Vector2f(0, 0));
        GraphAuthoring.setFilter(applied, "assetTag", HEARD.name());
        wire(model, applied, "next", setFrom(model, "appliedEffect", applied, "effect", 300, 0), "trigger");

        NodeModel removed =
                GraphAuthoring.addEvent(model, AbilitySystemComponent.ON_GAMEPLAY_EFFECT_REMOVED, new Vector2f(0, 300));
        NodeModel setRemoved = setFrom(model, "removedEffect", removed, "effect", 300, 300);
        wire(model, removed, "next", setRemoved, "trigger");
        NodeModel info = GraphAuthoring.addBreak(model, EffectRemovalInfo.class, new Vector2f(300, 450));
        wire(model, removed, "removalInfo", info, "struct");
        NodeModel setPremature = setFrom(model, "premature", info, "prematureRemoval", 600, 300);
        wire(model, setRemoved, "next", setPremature, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * ⚠️ <b>The tags an application grants on top of its effect's reach a client's copy</b> — Unreal replicates
     * {@code DynamicGrantedTags} with the spec ({@code GameplayEffect.h:1238-1240}), and a copy holds them as it holds
     * the effect's own.
     */
    @GameTest(template = "empty")
    @PrefixGameTestTemplate(false)
    public static void anApplicationsOwnGrantedTagsReachAClientsCopy(GameTestHelper helper) {
        EffectDef buff = GameplayEffects.define(
                EffectDef.builder("estest:events_totem_buff").lasting(30f).build());
        AbilitySystemComponent server = loaded(new AbilitySystemComponent());
        Copy other = loaded(new Copy(false));
        int handle = server.applyEffect(EffectSpec.of(buff).addDynamicGrantedTags(GameplayTagContainer.of(TOTEM)), 0);
        assertTrue(helper, "the server holds the tag the application granted", server.hasTag(TOTEM));
        tell(server, other);
        assertTrue(helper, "and so does a client's copy", other.hasTag(TOTEM));

        server.removeEffect(handle);
        tell(server, other);
        assertTrue(helper, "which lets go of it with the effect", !other.hasTag(TOTEM) && !server.hasTag(TOTEM));
        helper.succeed();
    }
}
