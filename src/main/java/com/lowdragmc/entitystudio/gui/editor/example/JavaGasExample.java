package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.attributes.AttributeDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSetDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.ConditionalEffect;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDef;
import com.lowdragmc.entitystudio.core.effects.EffectModifier;
import com.lowdragmc.entitystudio.core.effects.ExecutionDef;
import com.lowdragmc.entitystudio.core.effects.Executions;
import com.lowdragmc.entitystudio.core.effects.GameplayEffects;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.core.tags.GameplayTags;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

import java.util.List;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writePrefab;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>The same gameplay layer, written entirely in Java</b> — doc 33 §25.
 *
 * <p>{@link GasExample} is the sixty minutes as a designer builds it: every noun is an asset drawn
 * in the editor. This is the other route, end to end, and it exists because the question "can I do
 * all of this from Java?" deserved an answer somebody can run rather than a paragraph.
 *
 * <h2>What is registered here, and what is on disk</h2>
 *
 * <p><b>Not one gameplay file.</b> No {@code es_attribute_set}, no {@code es_effect}, no
 * {@code es_ability}, no {@code es_calculation}:
 *
 * <ul>
 *   <li>an attribute set — {@link AttributeSets#define}</li>
 *   <li>two tags — {@link GameplayTags#define}</li>
 *   <li>a damage formula — {@link Executions#define}</li>
 *   <li>three effects, <b>by name</b> — {@link GameplayEffects#define}</li>
 *   <li>an ability — {@link GameplayAbilities#define}, a {@link GameplayAbility} class below</li>
 * </ul>
 *
 * <p>⚠️⚠️⚠️ <b>The effect registry is what made this possible, and it did not exist until this
 * example was written.</b> Everything else had two routes already; an effect had only the asset. It
 * sounds like a small gap and it is not, because <b>almost everything in this layer names an effect
 * by reference</b> — a cost, a cooldown, a conditional, an attack window's payload. Without a
 * registry a project written in Java still had to ship an {@code es_effect} file for every one of
 * them, which is not "Java is first-class", it is "Java may do the parts nothing refers to".
 *
 * <h2>⚠️ What is still on disk, and why that is a different layer</h2>
 *
 * <p>Three files: an input action, an input context, and a two-block script. Those are the
 * <b>input</b> layer (doc 26), not the gameplay layer — which key means what, and that a press on
 * the client asks the server. ⚠️ They are here because {@code BuiltinInputs} has <b>no</b>
 * {@code define}: its actions and contexts are a closed, private set, so an add-on cannot register
 * one. That is the same shape the effect registry just fixed, one layer over, and it is written
 * down rather than worked around.
 *
 * <p>⭐ The script is worth reading anyway: its {@code Try Activate Ability By Class} and the ability's own
 * {@code Apply Gameplay Effect To Self} name things that <b>only exist in Java</b>. Both resolve registry-first, so a
 * graph and a registration meet at the reference — which is the whole claim, seen from the side an
 * author is most likely to doubt it from.
 */
public final class JavaGasExample {

    private JavaGasExample() {
    }

    /** K: not a key any other example binds, and not one Minecraft uses. */
    public static final String SWING_KEY = "key.keyboard.k";
    public static final String RPC_SWING = "JavaSwing";

    /** Everything this example registers is named under here, so a reader can grep one prefix. */
    private static final String NS = "esjava:";

    public static final String SET = NS + "vigour";
    /** An attribute nothing else in the game has — the proof that a set can be declared in Java. */
    public static final String VIGOUR = NS + "vigour";

    public static final String ABILITY = NS + "swing";
    public static final String DAMAGE_EFFECT = NS + "swing_damage";
    public static final String COST_EFFECT = NS + "swing_cost";
    public static final String BURN_EFFECT = NS + "burning";
    public static final String FORMULA = NS + "swing_formula";

    public static final String SWUNG_TAG = "state.swung";
    public static final String BURNING_TAG = "state.burning";

    /** What one swing costs, and what {@code Commit Ability} spends. */
    public static final float COST = 2f;

    /**
     * <b>The ability, as a project would write one.</b>
     *
     * <p>⚠️ Three lines that are exactly the three nodes {@link GasExample}'s graph draws — commit,
     * do the thing, end. Nothing about the runtime can tell them apart: the same gates were checked
     * before this was entered, the same {@link AbilityActivation} is handed in, the same
     * {@code End Ability} semantics apply (reaching the end of this does <b>not</b> end it).
     */
    public static class Swing implements GameplayAbility {

        @Override
        public void onActivate(AbilityActivation run) {
            // ⚠️ Check and commit are separate, as in Unreal: the gates were CHECKED before we were
            // called, and this is where they are PAID. An ability may begin, look around, and
            // decide not to happen without charging for it.
            if (!run.system().commitAbility(run.spec().handle())) {
                run.end(true);
                return;
            }
            // ⚠️⚠️ By NAME, not by handing over a def. That is the point of the whole example: this
            // reference resolves through the same path an authored effect's would, and an author
            // could replace it with an es_effect file of the same name without touching this class.
            run.system().applyEffectToSelf(GameplayEffects.def(DAMAGE_EFFECT));
            run.end(false);
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            // nothing to undo — an instant swing. Declared so that a reader sees where it would go.
        }
    }

    /**
     * <b>Everything this example puts in a registry.</b> Idempotent, so running the command twice is
     * harmless — every {@code define} replaces any earlier registration of the same name.
     *
     * <p>⚠️ Separated from {@link #install} on purpose: a mod would call <b>this</b> from its own
     * initialisation and never call {@code install} at all, because the prefab is the example's
     * business and the registrations are the framework's.
     */
    public static void register() {
        GameplayTags.define(SWUNG_TAG);
        GameplayTags.define(BURNING_TAG);

        // ⭐ A set of the project's own — Unreal cannot do this without a C++ class and a recompile.
        AttributeSets.define(AttributeSetDef.of(SET,
                AttributeDef.of(VIGOUR, 10f, 0f, 10f)));

        // ⭐⭐ The formula: attack power against armour, plus a flat bonus while the body is burning.
        // The same shape es_calculation draws, in the language the engine's own four are written in.
        Executions.define(FORMULA, (context, output) -> {
            float power = context.captureSource(AttributeSets.ATTACK_POWER);
            float armour = context.captureTarget(AttributeSets.ARMOR);
            float bonus = context.targetTags().hasTag(
                    com.lowdragmc.entitystudio.core.tags.GameplayTag.of(BURNING_TAG)) ? 2f : 0f;
            output.add(AttributeSets.DAMAGE, Math.max(0f, power - armour) + bonus);
        });

        // ⚠️ A cost is an effect like any other, and this is the reference an ability's settings
        // names. Before GameplayEffects existed, THIS is the line that could not be written.
        GameplayEffects.define(EffectDef.instant(COST_EFFECT,
                EffectModifier.of(VIGOUR, ModOp.ADD_BASE, -COST)));

        GameplayEffects.define(EffectDef.builder(BURN_EFFECT).lasting(5f)
                .component(new EffectComponents.GrantTagsToTarget(
                        GameplayTagContainer.parse(BURNING_TAG)))
                .build());

        // ⚠️⚠️ An effect whose execution names a Java formula and whose conditional names a Java
        // effect — three registrations meeting at two references, none of them a file.
        GameplayEffects.define(EffectDef.builder(DAMAGE_EFFECT)
                .execution(new ExecutionDef(FORMULA, GameplayTagContainer.EMPTY, List.of(),
                        List.of(ConditionalEffect.of(BURN_EFFECT))))
                .build());

        // ⚠️ The settings are registered WITH the ability — Unreal's class defaults are set in the
        // C++ constructor, and an ability that needed a companion asset to say what it costs would
        // not really be written in Java.
        GameplayAbilities.define(ABILITY, AbilitySettings.of(
                        GameplayTagContainer.parse(SWUNG_TAG),   // what it IS
                        null, null, null, null, COST_EFFECT, ""),
                Swing::new);
    }

    /**
     * Writes the three input-layer files and the prefab, and returns what the scenario reads.
     *
     * @param name the prefab's name
     */
    public static Built install(String name) {
        register();

        String actionRef = writeAsset(InputActionResource.INSTANCE, name + "Swing",
                new InputActionDef().valueType(InputValueType.BOOL));
        InputContextDef context = new InputContextDef();
        context.bind(new InputBinding(KeySpec.raw(SWING_KEY), new InputMappingDef(actionRef)));
        String contextRef = writeAsset(InputContextResource.INSTANCE, name + "Keys", context);
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "Script", script(actionRef));

        ESObject root = new ESObject(name);
        AbilitySystemComponent system = new AbilitySystemComponent();
        // ⭐ The Java-declared set beside the built-in ones — a body is granted both kinds the same way.
        system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT,
                AttributeSets.VANILLA, SET));
        // ⭐⭐ Granted by REFERENCE, exactly as an authored one would be. Nothing here says "this one
        // is a Java ability"; AbilitySystemComponent asks the registry first and the library second.
        system.setAbilityRefs(List.of(ABILITY));
        root.addComponent(system);

        ScriptComponent scripted = new ScriptComponent();
        scripted.setScriptRef(scriptRef);
        root.addComponent(scripted);

        // ⚠️ Input is PULLED by the mover, so a prefab with no mover never asks and the key arrives
        // nowhere, silently — the lesson GasExample's scenario found the hard way.
        root.addComponent(new com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(contextRef);
        root.addComponent(controls);

        return new Built(writePrefab(name, root), actionRef, contextRef, scriptRef);
    }

    /** What {@link #install} made, for the command's message and the scenario's assertions. */
    public record Built(ResourceLocation prefab, String actionRef, String contextRef,
                        String scriptRef) {
    }

    /**
     * {@code [client] On Input Action(Swing).started → Call Server RPC} /
     * {@code [server] Server RPC entry → Try Activate Ability By Class(esjava:swing)}.
     *
     * <p>⚠️ The ability pin holds a reference to something that <b>only exists in Java</b>. A graph
     * naming a registration, resolving through the same lookup an asset would — which is the claim
     * of this whole file, in one pin.
     */
    private static CompoundTag script(String actionRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        // ⚠️ The entry first: a call node's argument pins ARE the entry's declaration.
        NodeModel entry = addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 320));
        setOption(entry, "name", RPC_SWING);

        NodeModel key = addNode(model, EsInputNodes.InputActionEvent.class, new Vector2f(0, 0));
        setOption(key, EsInputNodes.ACTION_OPTION, actionRef);
        NodeModel ask = addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(340, 0));
        setOption(ask, "name", RPC_SWING);
        wire(model, key, "started", ask, "trigger");

        NodeModel activate = GraphAuthoring.addFunction(model, AbilitySystemComponent.class,
                "tryActivateAbilityByClass", new Vector2f(340, 320));
        setInputConstant(activate, "abilityToActivate", ABILITY);
        wire(model, entry, "next", activate, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
