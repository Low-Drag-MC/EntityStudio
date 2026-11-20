package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writePrefab;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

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
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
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
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

/**
 * The same gameplay layer, written entirely in Java (doc 33 §25).
 *
 * <p>{@link GasExample} is the sixty minutes as a designer builds it, every noun an asset drawn in the editor. This
 * is the other route, end to end, because "can I do all of this from Java?" deserved an answer somebody can run.
 *
 * <p>Not one gameplay file is on disk (no {@code es_attribute_set}, {@code es_effect}, {@code es_ability} or
 * {@code es_calculation}); registered instead:
 *
 * <ul>
 *   <li>an attribute set: {@link AttributeSets#define}</li>
 *   <li>no tags: the two it uses are standard ones ({@code ability.attack}, {@code state.burning}), which the framework
 *       declares — a mod's own would be {@link GameplayTags#define}d here</li>
 *   <li>a damage formula: {@link Executions#define}</li>
 *   <li>three effects, by name: {@link GameplayEffects#define}</li>
 *   <li>an ability: {@link GameplayAbilities#define}, a {@link GameplayAbility} class below</li>
 * </ul>
 *
 * <p>The effect registry is what made this possible; it was added for this example. Everything else had two routes
 * already, and an effect had only the asset, which matters because almost everything in this layer names an effect by
 * reference (a cost, a cooldown, a conditional, an attack window's payload). Without it a Java project still had to
 * ship an {@code es_effect} file for each, which is not "Java is first-class" but "Java may do the parts nothing
 * refers to".
 *
 * <p>Still on disk, and a different layer: an input action, an input context and a two-block script. Those are the
 * input layer (doc 26): which key means what, and that a press on the client asks the server. They are files because
 * {@code BuiltinInputs} has no {@code define}: its actions and contexts are a closed, private set, so an add-on cannot
 * register one. The same gap the effect registry fixed, one layer over, written down rather than worked around.
 *
 * <p>The script is worth reading anyway: its {@code Try Activate Ability By Class} names an ability that only exists
 * in Java, and resolves registry-first, so a graph and a registration meet at the reference.
 */
public final class JavaGasExample {

    private JavaGasExample() {}

    /** K: not a key any other example binds, and not one Minecraft uses. */
    public static final String SWING_KEY = "key.keyboard.k";

    public static final String RPC_SWING = "JavaSwing";

    /** Everything this example registers is named under here, so a reader can grep one prefix. */
    private static final String NS = "esjava:";

    public static final String SET = NS + "vigour";
    /** An attribute nothing else in the game has: the proof that a set can be declared in Java. */
    public static final String VIGOUR = NS + "vigour";

    public static final String ABILITY = NS + "swing";
    public static final String DAMAGE_EFFECT = NS + "swing_damage";
    public static final String COST_EFFECT = NS + "swing_cost";
    public static final String BURN_EFFECT = NS + "burning";
    public static final String FORMULA = NS + "swing_formula";

    /** What the swing is — the standard {@code ability.attack}. */
    public static final String SWUNG_TAG = EsGameplayTags.ABILITY_ATTACK.name();

    public static final String BURNING_TAG = EsGameplayTags.STATE_BURNING.name();

    /** What one swing costs, and what {@code Commit Ability} spends. */
    public static final float COST = 2f;

    /**
     * The ability, as a project would write one.
     *
     * <p>Three lines that are the three nodes {@link GasExample}'s graph draws: commit, do the thing, end. The runtime
     * cannot tell them apart: the same gates were checked before this was entered, the same {@link AbilityActivation}
     * is handed in, the same {@code End Ability} semantics apply (reaching the end of this does not end it).
     */
    public static class Swing implements GameplayAbility {

        @Override
        public void onActivate(AbilityActivation run) {
            // Check and commit are separate, as in Unreal: the gates were checked before we were called, and this is
            // where they are paid. An ability may begin, look around, and decide not to happen without charging.
            if (!run.commitAbility()) {
                run.end(true);
                return;
            }
            // By name rather than holding the def. GameplayEffects.def reads the registry alone; a reference from
            // settings or a graph resolves the same name registry first, library second (GameplayAssets).
            run.system().applyEffectToSelf(GameplayEffects.def(DAMAGE_EFFECT));
            run.end(false);
        }

        @Override
        public void onEnd(AbilityActivation run, boolean cancelled) {
            // nothing to undo for an instant swing; declared so a reader sees where it would go
        }
    }

    /**
     * Everything this example puts in a registry. Idempotent, so running the command twice is harmless: every
     * {@code define} replaces any earlier registration of the same name.
     *
     * <p>Separate from {@link #install} on purpose: a mod would call this from its own initialisation and never call
     * {@code install}, because the prefab is the example's business and the registrations are the framework's.
     */
    public static void register() {
        // its two tags are standard ones, which the framework declares (EsGameplayTags): nothing to define

        // a set of the project's own, which Unreal cannot do without a C++ class and a recompile
        AttributeSets.define(AttributeSetDef.of(SET, AttributeDef.of(VIGOUR, 10f, 0f, 10f)));

        // The formula: attack power against armour, plus a flat bonus while the body is burning. The same shape
        // es_calculation draws, in the language the engine's own are written in.
        Executions.define(FORMULA, (context, output) -> {
            float power = context.captureSource(AttributeSets.ATTACK_POWER);
            float armour = context.captureTarget(AttributeSets.ARMOR);
            float bonus = context.targetTags().hasTag(GameplayTag.of(BURNING_TAG)) ? 2f : 0f;
            output.add(AttributeSets.DAMAGE, Math.max(0f, power - armour) + bonus);
        });

        // a cost is an effect like any other, and this is the reference an ability's settings name; before
        // GameplayEffects existed this line could not be written
        GameplayEffects.define(EffectDef.instant(COST_EFFECT, EffectModifier.of(VIGOUR, ModOp.ADD_BASE, -COST)));

        GameplayEffects.define(EffectDef.builder(BURN_EFFECT)
                .lasting(5f)
                .component(new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(BURNING_TAG)))
                .build());

        // an effect whose execution names a Java formula and whose conditional names a Java effect: three
        // registrations meeting at two references, none of them a file
        GameplayEffects.define(EffectDef.builder(DAMAGE_EFFECT)
                .execution(new ExecutionDef(
                        FORMULA, GameplayTagContainer.EMPTY, List.of(), List.of(ConditionalEffect.of(BURN_EFFECT))))
                .build());

        // the settings are registered with the ability, as Unreal's class defaults are set in the C++ constructor:
        // an ability that needed a companion asset to say what it costs would not really be written in Java
        GameplayAbilities.define(
                ABILITY,
                AbilitySettings.of(
                        GameplayTagContainer.parse(SWUNG_TAG), // what it is
                        null,
                        null,
                        null,
                        null,
                        COST_EFFECT,
                        ""),
                Swing::new);
    }

    /**
     * Writes the three input-layer files and the prefab, and returns the prefab.
     *
     * @param name the prefab's name
     */
    public static ResourceLocation install(String name) {
        register();

        String actionRef = writeAsset(
                InputActionResource.INSTANCE, name + "Swing", new InputActionDef().valueType(InputValueType.BOOL));
        InputContextDef context = new InputContextDef();
        context.bind(new InputBinding(KeySpec.raw(SWING_KEY), new InputMappingDef(actionRef)));
        String contextRef = writeAsset(InputContextResource.INSTANCE, name + "Keys", context);
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "Script", script(actionRef));

        ESObject root = new ESObject(name);
        AbilitySystemComponent system = new AbilitySystemComponent();
        // the Java-declared set beside the built-in ones: a body is granted both kinds the same way
        system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA, SET));
        // granted by reference, as an authored one would be; nothing says "a Java ability", the registry is asked
        // first and the library second
        system.setAbilityRefs(List.of(ABILITY));
        root.addComponent(system);

        ScriptComponent scripted = new ScriptComponent();
        scripted.setScriptRef(scriptRef);
        root.addComponent(scripted);

        // input is pulled by the mover, so a prefab with no mover never asks and the key silently arrives nowhere
        root.addComponent(new CharacterMovementComponent());
        root.addComponent(new PlayerInputComponent());
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(contextRef);
        root.addComponent(controls);

        return writePrefab(name, root);
    }

    /**
     * {@code [client] On Input Action(Swing).started → Call Server RPC} /
     * {@code [server] Server RPC entry → Try Activate Ability By Class(esjava:swing)}.
     *
     * <p>The ability pin holds a reference to something that only exists in Java: a graph naming a registration,
     * resolving through the same lookup an asset would.
     */
    private static CompoundTag script(String actionRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        // the entry first: a call node's argument pins are the entry's declaration
        NodeModel entry = addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 320));
        setOption(entry, "name", RPC_SWING);

        NodeModel key = addNode(model, EsInputNodes.InputActionEvent.class, new Vector2f(0, 0));
        setOption(key, EsInputNodes.ACTION_OPTION, actionRef);
        NodeModel ask = addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(340, 0));
        setOption(ask, "name", RPC_SWING);
        wire(model, key, "started", ask, "trigger");

        NodeModel activate = GraphAuthoring.addFunction(
                model, AbilitySystemComponent.class, "tryActivateAbilityByClass", new Vector2f(340, 320));
        setInputConstant(activate, "abilityToActivate", ABILITY);
        wire(model, entry, "next", activate, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
