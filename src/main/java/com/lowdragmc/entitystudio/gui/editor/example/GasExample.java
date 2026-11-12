package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writePrefab;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.ability.NetExecutionPolicy;
import com.lowdragmc.entitystudio.core.ability.NetSecurityPolicy;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.core.tags.GameplayTagRequirements;
import com.lowdragmc.entitystudio.gui.editor.attributes.AttributeSetDocument;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectComponentRow;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AttributeSetResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitGameplayEffectRemovedTask;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIComponent;
import com.lowdragmc.entitystudio.runtime.prefab.WorldUIFacing;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.FlowControlLibrary;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.convert.NumberFormatNode;
import com.lowdragmc.kilagraph.blueprint.nodes.mc.text.TextNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.ctx.UIContextNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.element.UIQueryNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.ui.element.UIValueNodes;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.editor.resource.UIResource;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

/**
 * <b>The sixty minutes, as a prefab you can wear</b> — doc 33 §6.1b, M1.
 *
 * <p>Epic's own onboarding for its ability system builds exactly this in an hour: a body with an
 * ability system, one attribute, one data-only effect that takes one of it, one ability that applies
 * that effect, and a key bound to the ability. Press the key three times and something with three
 * health is dead. This is that, with our nouns.
 *
 * <p>And then the second key, which is the part an hour does not reach: <b>H</b> applies a poison
 * that lasts five and a half seconds, bites once a second, holds {@value #POISONED_TAG} the whole
 * time, and stacks three deep. Everything M2 added — duration, period, stacking, components, tags — is visible
 * from those two keys, and the difference between them is the effect asset, not the graph.
 *
 * <p><b>J</b> casts a bolt with a cost and a cooldown, and <b>K</b> puts up a ward: an effect that glows, refuses G,
 * and grants a cleanse that answers the poison's tag by itself — press K, then H, and the poison never bites
 * ({@link #ward}).
 *
 * <p>⚠️ <b>No model, no animation, no montage.</b> Deliberately: every other example in this folder
 * is about how a character looks, and mixing this one in with them would make the smallest possible
 * demonstration of the gameplay layer into the largest file in the folder. What is here is the
 * funnel and nothing else — which is also what makes it useful as the thing a scenario drives.
 *
 * <p>⚠️ <b>It applies to the wearer, on purpose.</b> Targeting — a swept blade that decides who was
 * hit — exists (an {@code AttackNotify} names an effect and the hit <i>is</i> that effect, doc 33
 * §21), and the example that shows it is the <b>sword</b> one, which has a blade, a montage and
 * three stages to hang windows on. This example is the gameplay funnel with nothing else attached:
 * a key, an ability, an effect, a number that moves. Giving it a blade would make it a second sword
 * example and stop it being the small one.
 *
 * <p>⚠️⚠️ And its damage is a plain {@code es:health} modifier rather than the meta channel, which
 * is why a creative-mode player still takes it: a modifier goes out through {@code setHealth} and
 * only the damage channel goes through {@code hurt()} (doc 33 §17.2). That is the distinction the
 * effect layer draws, seen from the outside.
 */
public final class GasExample {

    /** G: not a key any other example in this folder binds, and not one Minecraft uses. */
    public static final String SWING_KEY = "key.keyboard.g";
    /** The script variable the client sets when the key fires — see {@link #script}. */
    public static final String PRESSED_VAR = "Pressed";
    /** The same reading for the second key. */
    public static final String POISONED_VAR = "Envenomed";
    /** How much health one press takes. */
    public static final float DAMAGE = 1f;

    /** H: the second key, which applies something that lasts. */
    public static final String POISON_KEY = "key.keyboard.h";
    /**
     * The poison ability's wind-up — a real wait, inside the ability's own graph.
     *
     * <p>⚠️ It is what makes an ability something other than a function call, and the reading every
     * assertion about M4 hangs on: for these seconds the ability is <b>running</b>, the effect has
     * <b>not</b> landed, and a second press is refused. Long enough that a scenario can see all
     * three between two polls, short enough that a person pressing H does not think it broke.
     */
    public static final float CAST_SECONDS = 0.75f;

    /** What the swing costs, and what {@code Commit Ability} spends. */
    public static final float STAMINA_PER_SWING = 1f;
    /**
     * Held by the poison ability for as long as it is winding up, and refused by the swing.
     *
     * <p>⚠️ The interlock is written on the two abilities, not between them: the poison says what it
     * holds, the swing says what it will not start alongside, and neither names the other.
     */
    public static final String CASTING_TAG = "state.casting";
    /** What each ability <b>is</b> — nothing gates on these; they are what a cancel would match. */
    public static final String SWING_TAG = "ability.swing";

    public static final String POISON_ABILITY_TAG = "ability.envenom";
    /** The tag the poison holds while it is on, so {@code /es attr} and any gate can see it. */
    public static final String POISONED_TAG = "state.poisoned";
    /**
     * Seconds the poison lasts, and how often it bites — so six bites: one on application and one a
     * second after that.
     *
     * <p>⚠️ <b>The half second is deliberate.</b> The tick clock and the duration clock are separate
     * countdowns (Unreal's are two timer handles, ours are two floats on {@code ActiveEffect}), and a
     * duration that is an exact multiple of the period asks them to cross zero on the same tick —
     * where float drift decides whether the last bite lands before the effect expires or not at all.
     * Half a second of daylight makes "six" a fact rather than a coin toss.
     */
    public static final float POISON_SECONDS = 5.5f;

    public static final float POISON_PERIOD = 1f;
    /** What one press of H costs in the end: the bite on application plus one a second for five. */
    public static final int POISON_BITES = 6;

    /**
     * J: the third key, an ability with a <b>cost and a cooldown</b> — what a player sees prediction for. The
     * mana goes and the cooldown starts on the press, on the player's own client; the server's answer
     * replaces them without spending twice, and a press while it cools down is refused right there.
     */
    public static final String ARCANE_KEY = "key.keyboard.j";

    public static final String ARCANE_VAR = "Channelled";
    /** The example's own attribute, in its own set — what the arcane bolt costs. */
    public static final String MANA = "demo:mana";

    public static final float MAX_MANA = 20f;
    public static final float MANA_PER_CAST = 5f;
    /** Long enough to press into it and see the refusal; short enough that a person does not wait long. */
    public static final float ARCANE_COOLDOWN_SECONDS = 6f;
    /** The bolt's wind-up, holding {@value #CHANNELING_TAG} — long enough for another player to see it. */
    public static final float CHANNEL_SECONDS = 1.5f;
    /** What the cooldown effect grants — being on cooldown is holding it. */
    public static final String ARCANE_COOLDOWN_TAG = "cooldown.arcane";
    /**
     * The bolt's two cues, for whatever notify a project answers them with: the spend as it is paid, and the cooldown
     * for as long as it lasts.
     */
    public static final String ARCANE_CAST_CUE = "gameplaycue.arcane.cast";

    public static final String ARCANE_COOLING_CUE = "gameplaycue.arcane.cooling";
    /** Held while the bolt winds up: an activation-owned tag, which other players are told of. */
    public static final String CHANNELING_TAG = "state.channeling";

    public static final String ARCANE_TAG = "ability.arcane";
    /** The id of the mana readout's label in its World UI. */
    public static final String MANA_LABEL = "mana";

    /**
     * K: the fourth key, a <b>ward</b> — an effect that does things to the body besides numbers (doc 33 §26). For
     * {@value #WARD_SECONDS} seconds it holds {@value #WARDED_TAG}, glows ({@value #WARD_GLOW}, a vanilla effect held
     * while it is on), refuses the swing, and <b>grants an ability</b>: a cleanse that starts by itself on the poison's
     * tag and takes the poison off as it lands. The ward ability waits for its own effect to come off
     * ({@code Wait For Gameplay Effect Removed}) and ends with it.
     */
    public static final String WARD_KEY = "key.keyboard.k";

    public static final String WARD_VAR = "Warded";
    public static final float WARD_SECONDS = 6f;
    public static final String WARDED_TAG = "state.warded";
    public static final String WARD_TAG = "ability.ward";
    public static final String CLEANSE_TAG = "ability.cleanse";
    /** What the poison IS — what the cleanse asks for, rather than naming the asset. */
    public static final String POISON_EFFECT_TAG = "effect.poison";

    public static final String WARD_GLOW = "minecraft:glowing";

    /** What {@link #install} wrote, so a scenario and a command can name the same things. */
    public record Built(
            ResourceLocation prefab,
            String effectRef,
            String abilityRef,
            String actionRef,
            String contextRef,
            String scriptRef,
            String poisonEffectRef,
            String poisonAbilityRef,
            String poisonActionRef,
            String manaSetRef,
            String arcaneCostRef,
            String arcaneCooldownRef,
            String arcaneAbilityRef,
            String arcaneActionRef,
            String wardEffectRef,
            String wardAbilityRef,
            String wardActionRef,
            String cleanseAbilityRef) {}

    private GasExample() {}

    /**
     * Writes the effect, the ability, the input action and context, the script and the prefab.
     *
     * @param name the prefab's name; every asset is named after it
     */
    public static Built install(String name) {
        String effectRef = writeAsset(EffectResource.INSTANCE, name + "Damage", damage());
        String costRef = writeAsset(EffectResource.INSTANCE, name + "SwingCost", cost());
        // ⚠️ Through AbilityCodec, not the bare graph: an es_ability's stored payload WRAPS its graph
        // (so the gates can sit beside it), and writing the model straight in produces a file the
        // editor opens as an empty ability and the server activates to nothing.
        String abilityRef = writeAsset(
                AbilityResource.INSTANCE,
                name + "Swing",
                AbilityCodec.write(AbilityDef.of("", abilityGraph(effectRef, 0f), swingGates(costRef))));
        String actionRef = writeAsset(
                InputActionResource.INSTANCE, name + "Swing", new InputActionDef().valueType(InputValueType.BOOL));
        String poisonEffectRef = writeAsset(EffectResource.INSTANCE, name + "Poison", poison());
        String poisonAbilityRef = writeAsset(
                AbilityResource.INSTANCE,
                name + "Envenom",
                AbilityCodec.write(AbilityDef.of("", abilityGraph(poisonEffectRef, CAST_SECONDS), poisonGates())));
        String poisonActionRef = writeAsset(
                InputActionResource.INSTANCE, name + "Envenom", new InputActionDef().valueType(InputValueType.BOOL));
        String manaSetRef = writeAsset(AttributeSetResource.INSTANCE, name + "Arcana", arcana());
        String arcaneCostRef = writeAsset(EffectResource.INSTANCE, name + "ArcaneCost", arcaneCost());
        String arcaneCooldownRef = writeAsset(EffectResource.INSTANCE, name + "ArcaneCooldown", arcaneCooldown());
        String arcaneAbilityRef = writeAsset(
                AbilityResource.INSTANCE,
                name + "Arcane",
                AbilityCodec.write(AbilityDef.of(
                        "", abilityGraph(effectRef, CHANNEL_SECONDS), arcaneGates(arcaneCostRef, arcaneCooldownRef))));
        String arcaneActionRef = writeAsset(
                InputActionResource.INSTANCE, name + "Arcane", new InputActionDef().valueType(InputValueType.BOOL));
        // ⚠️ The cleanse is on no list of the body's: the ward grants it, and takes it back once it is not running
        String cleanseAbilityRef = writeAsset(
                AbilityResource.INSTANCE,
                name + "Cleanse",
                AbilityCodec.write(AbilityDef.of("", cleanseGraph(), cleanseGates())));
        String wardEffectRef = writeAsset(EffectResource.INSTANCE, name + "Ward", ward(cleanseAbilityRef));
        String wardAbilityRef = writeAsset(
                AbilityResource.INSTANCE,
                name + "Ward",
                AbilityCodec.write(AbilityDef.of("", wardGraph(wardEffectRef), wardGates())));
        String wardActionRef = writeAsset(
                InputActionResource.INSTANCE, name + "Ward", new InputActionDef().valueType(InputValueType.BOOL));
        String contextRef = writeAsset(
                InputContextResource.INSTANCE,
                name + "Keys",
                keys(actionRef, poisonActionRef, arcaneActionRef, wardActionRef));
        String scriptRef = writeAsset(
                ScriptResource.INSTANCE,
                name + "Script",
                script(
                        actionRef,
                        abilityRef,
                        poisonActionRef,
                        poisonAbilityRef,
                        arcaneActionRef,
                        arcaneAbilityRef,
                        wardActionRef,
                        wardAbilityRef));

        ESObject root = new ESObject(name);
        AbilitySystemComponent system = new AbilitySystemComponent();
        // ⚠️ es:vanilla as well, which is how much of each of Minecraft's own behaviours applies to
        // this body. Every one of them defaults to "exactly as Minecraft does it", so granting the
        // set changes nothing on its own — what it buys is that the demo (and anyone reading it) can
        // turn one: es:vanilla_healing to zero stops a fed player healing the demo's damage back
        // faster than they can press the key, without a gamerule that changes the whole world.
        system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA, manaSetRef));
        system.setAbilityRefs(List.of(abilityRef, poisonAbilityRef, arcaneAbilityRef, wardAbilityRef));
        root.addComponent(system);
        root.addChild(manaReadout(name));

        ScriptComponent scripted = new ScriptComponent();
        scripted.setScriptRef(scriptRef);
        root.addComponent(scripted);

        // ⚠️⚠️ <b>A mover, on a prefab with nothing to move.</b> Input is <i>pulled</i>, not pushed:
        // a producer is asked for what it wants inside the mover's own tick
        // ({@code InputProducerComponent}: "the mover asks, inside its own tick"), and a prefab with
        // no mover therefore never asks — so the key arrives nowhere, with nothing to see. Found by
        // the scenario, which is what it is for.
        root.addComponent(new com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent());
        // the two halves of "a key reaches this prefab": the component that reads the player's
        // input at all, and the context that says which key means what
        root.addComponent(new PlayerInputComponent());
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(contextRef);
        root.addComponent(controls);

        return new Built(
                writePrefab(name, root),
                effectRef,
                abilityRef,
                actionRef,
                contextRef,
                scriptRef,
                poisonEffectRef,
                poisonAbilityRef,
                poisonActionRef,
                manaSetRef,
                arcaneCostRef,
                arcaneCooldownRef,
                arcaneAbilityRef,
                arcaneActionRef,
                wardEffectRef,
                wardAbilityRef,
                wardActionRef,
                cleanseAbilityRef);
    }

    /**
     * <b>The ward</b> — every component that acts on the body, on one effect: the tag it holds, the swing it refuses,
     * the cleanse it grants, the glow it keeps on, and what a UI would say about it.
     *
     * <p>⚠️ The cleanse is taken back <b>once it is not running</b> (Remove Ability On End), so a ward that runs out
     * in the very tick a poison lands still finishes the cure it started.
     */
    private static EffectDocument ward(String cleanseAbilityRef) {
        EffectDocument document = new EffectDocument();
        document.setDuration(EffectDuration.HAS_DURATION);
        document.setDurationSeconds(WARD_SECONDS);
        document.componentRows()
                .add(EffectComponentRow.of(
                        new EffectComponents.GrantTagsToTarget(GameplayTagContainer.parse(WARDED_TAG))));
        document.componentRows()
                .add(EffectComponentRow.of(
                        new EffectComponents.BlockAbilityTags(GameplayTagContainer.parse(SWING_TAG))));
        document.componentRows()
                .add(EffectComponentRow.of(
                        new EffectComponents.GrantAbilities(List.of(new EffectComponents.GrantAbilities.AbilityGrant(
                                cleanseAbilityRef,
                                null,
                                -1,
                                EffectComponents.GrantAbilities.RemovalPolicy.REMOVE_ABILITY_ON_END)))));
        document.componentRows().add(EffectComponentRow.of(new EffectComponents.ApplyVanillaMobEffect(WARD_GLOW, 0)));
        document.componentRows()
                .add(EffectComponentRow.of(
                        new EffectComponents.UIData("es.example.gas.ward", "es.example.gas.ward.desc", "")));
        return document;
    }

    /**
     * The ward's: it runs on the server alone, for as long as its effect is on.
     *
     * <p>⚠️ Server only rather than predicted: the wait below watches the effect, and a player's predicted copy of it
     * comes off the moment the server's arrives — a predicted ward would end on the client at once and, ended there,
     * end the server's with it.
     *
     * <p>One ward at a time: {@code InstancedPerActor}, so a press while it is up is refused, where Unreal's default
     * would start a second beside it.
     */
    private static AbilitySettings wardGates() {
        return AbilitySettings.of(
                        GameplayTagContainer.parse(WARD_TAG),
                        new GameplayTagRequirements(),
                        new GameplayTagContainer(),
                        new GameplayTagContainer(),
                        new GameplayTagContainer(),
                        "",
                        "")
                .withNet(AbilityNetSettings.DEFAULT
                        .withExecutionPolicy(NetExecutionPolicy.SERVER_ONLY)
                        .withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR));
    }

    /**
     * <pre>
     *   [Event Activate Ability] → Commit → Apply Gameplay Effect To Self(ward)
     *       → Wait For Gameplay Effect Removed(its handle) →On Removed / Invalid Handle→ End Ability
     * </pre>
     *
     * <p>⭐ Unreal's shape for an ability that lasts as long as its buff: the task holds the ability open, and the
     * buff running out — or a dispel — is what ends it. The task is a node the menu places from one Java function
     * ({@code WaitGameplayEffectRemovedTask}); nothing here is a node class of its own.
     */
    private static CompoundTag wardGraph(String wardEffectRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel commit = addFunction(model, AbilityActivation.class, "commitAbility", new Vector2f(340, 0));
        wire(model, activate, "next", commit, "trigger");
        NodeModel paid =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new Vector2f(680, 0));
        wire(model, commit, MemberNodes.RESULT, paid, "cond");
        wire(model, commit, "next", paid, "in");

        NodeModel apply =
                addFunction(model, AbilitySystemComponent.class, "applyGameplayEffectToSelf", new Vector2f(1020, 0));
        setInputConstant(apply, "gameplayEffectClass", wardEffectRef);
        wire(model, activate, "level", apply, "level");
        wire(model, paid, "trueExec", apply, "trigger");

        NodeModel wait = addFunction(
                model, WaitGameplayEffectRemovedTask.class, "waitForGameplayEffectRemoved", new Vector2f(1360, 0));
        wire(model, apply, "next", wait, "trigger");
        wire(model, apply, MemberNodes.RESULT, wait, "handle");

        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(1760, 0));
        wire(model, wait, "onRemoved", end, "trigger");
        // a ward refused outright (an immunity) is answered at once rather than waited on for ever
        wire(model, wait, "invalidHandle", end, "trigger");
        wire(model, paid, "falseExec", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * The cleanse's: it starts by itself when the body gains {@value #POISONED_TAG} — Unreal's Owned Tag Added
     * trigger — and on the server, where the poison lands.
     */
    private static AbilitySettings cleanseGates() {
        return AbilitySettings.of(
                        GameplayTagContainer.parse(CLEANSE_TAG),
                        new GameplayTagRequirements(),
                        new GameplayTagContainer(),
                        new GameplayTagContainer(),
                        new GameplayTagContainer(),
                        "",
                        "")
                .withTriggers(List.of(com.lowdragmc.entitystudio.core.ability.AbilityTrigger.onTagAdded(POISONED_TAG)))
                .withNet(AbilityNetSettings.DEFAULT.withExecutionPolicy(NetExecutionPolicy.SERVER_ONLY));
    }

    /**
     * <pre>
     *   [Event Activate Ability] → Remove Active Effects Matching Query(any(effect.poison)) → End Ability
     * </pre>
     *
     * <p>⚠️ It runs <b>inside the poison's own application</b>: the poison's tag going on is what starts it. The
     * poison comes off whole and never bites (doc 33 §26.7).
     */
    private static CompoundTag cleanseGraph() {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel cure = addFunction(
                model, AbilitySystemComponent.class, "removeActiveEffectsMatchingQuery", new Vector2f(340, 0));
        setInputConstant(cure, "query", "any(" + POISON_EFFECT_TAG + ")");
        wire(model, activate, "next", cure, "trigger");
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(680, 0));
        wire(model, cure, "next", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** The example's own attribute set: {@value #MANA}, full to start with and replicated. */
    private static AttributeSetDocument arcana() {
        AttributeSetDocument set = new AttributeSetDocument();
        AttributeSetDocument.Row mana = new AttributeSetDocument.Row();
        mana.id = MANA;
        mana.base.value = MAX_MANA;
        mana.min = "0";
        mana.max = String.valueOf(MAX_MANA);
        set.rows().add(mana);
        return set;
    }

    /**
     * What one bolt costs. ⚠️ An additive row, which is the only kind a cost is checked by before it is paid. Its cue
     * ({@value #ARCANE_CAST_CUE}) is the spend, executed: played by the caster as it predicts the cast, and by everyone
     * else when the server's comes — once each (doc 33 §29).
     */
    private static EffectDocument arcaneCost() {
        EffectDocument document = new EffectDocument();
        EffectDocument.Row row = new EffectDocument.Row();
        row.attribute = AttributeRef.of(MANA);
        row.op = ModOp.ADD_BASE;
        row.magnitude.value = -MANA_PER_CAST;
        document.rows().add(row);
        EffectDocument.CueRow cue = new EffectDocument.CueRow();
        cue.tags.set(GameplayTagContainer.parse(ARCANE_CAST_CUE));
        cue.magnitudeAttribute = MANA;
        document.cueRows().add(cue);
        return document;
    }

    /**
     * The cooldown: an effect that lasts and grants {@value #ARCANE_COOLDOWN_TAG} — Unreal's shape exactly. Its cue
     * ({@value #ARCANE_COOLING_CUE}) is on for as long as the bolt cools down.
     */
    private static EffectDocument arcaneCooldown() {
        EffectDocument document = new EffectDocument();
        document.setDuration(EffectDuration.HAS_DURATION);
        document.setDurationSeconds(ARCANE_COOLDOWN_SECONDS);
        EffectComponentRow granted = new EffectComponentRow();
        granted.kind = EffectComponents.GrantTagsToTarget.KIND;
        granted.tags.set(GameplayTagContainer.parse(ARCANE_COOLDOWN_TAG));
        document.componentRows().add(granted);
        EffectDocument.CueRow cue = new EffectDocument.CueRow();
        cue.tags.set(GameplayTagContainer.parse(ARCANE_COOLING_CUE));
        document.cueRows().add(cue);
        return document;
    }

    /**
     * The bolt's: it costs mana, it cools down, and it holds {@value #CHANNELING_TAG} while it winds up — and, as
     * the poison's, its server run is not ended by the client's (see {@link #poisonGates}).
     */
    private static AbilitySettings arcaneGates(String costRef, String cooldownRef) {
        return AbilitySettings.of(
                        GameplayTagContainer.parse(ARCANE_TAG),
                        new GameplayTagRequirements(),
                        GameplayTagContainer.parse(CHANNELING_TAG),
                        new GameplayTagContainer(),
                        new GameplayTagContainer(),
                        costRef,
                        cooldownRef)
                .withNet(new AbilityNetSettings(
                        NetExecutionPolicy.LOCAL_PREDICTED,
                        NetSecurityPolicy.CLIENT_OR_SERVER,
                        false,
                        false,
                        false,
                        InstancingPolicy.INSTANCED_PER_ACTOR));
    }

    /**
     * <b>The mana, over the body's head</b> — a World UI and a script that writes the attribute into it every
     * tick. Read on the viewer's own copy, so the player sees a cast's cost the moment they press, and another
     * player sees it when the server's answer reaches them.
     */
    private static ESObject manaReadout(String name) {
        String uiRef = writeAsset(UIResource.INSTANCE, name + "ManaReadout", UITemplate.of(manaPanel()));
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "ManaReadout", manaScript());
        ESObject readout = new ESObject("ManaReadout");
        readout.transform().localPosition().set(0f, 2.3f, 0f);
        WorldUIComponent ui = new WorldUIComponent();
        ui.setTemplate(AssetRef.of(uiRef));
        ui.setDrawSize(64, 12);
        ui.setPivot(0.5f, 0.5f);
        ui.setFacing(WorldUIFacing.BILLBOARD);
        readout.addComponent(ui);
        // on the same object, so the unwired widget is this World UI's and the unwired body the ability system above
        ScriptComponent scripted = new ScriptComponent();
        scripted.setScriptRef(scriptRef);
        readout.addComponent(scripted);
        return readout;
    }

    private static UIElement manaPanel() {
        UIElement root = new UIElement();
        root.layout(layout -> {
            layout.widthPercent(100);
            layout.heightPercent(100);
        });
        root.style(style -> style.backgroundTexture(new ColorRectTexture(0x80203060)));
        Label label = new Label();
        label.setId(MANA_LABEL);
        label.setValue(Component.literal("Mana"));
        root.addChild(label);
        return root;
    }

    /** Every tick: Set Text(the label, Literal(Format("'Mana '0 / 20", Get Float Attribute(mana)))) → Request Render Update. */
    private static CompoundTag manaScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        NodeModel tick = addNode(model, EsScriptNodes.Tick.class, new Vector2f(0, 0));
        NodeModel mana = addFunction(model, AbilitySystemComponent.class, "getFloatAttribute", new Vector2f(0, 200));
        setInputConstant(mana, "attribute", MANA);
        NodeModel format = addNode(model, NumberFormatNode.class, new Vector2f(300, 200));
        setOption(format, "pattern", "'Mana '0' / " + (int) MAX_MANA + "'");
        wire(model, mana, MemberNodes.RESULT, format, "in");
        NodeModel text = addNode(model, TextNodes.Literal.class, new Vector2f(600, 200));
        wire(model, format, "out", text, "text");
        NodeModel widget = addFunction(model, WorldUIComponent.class, "getUserWidgetObject", new Vector2f(-300, 400));
        NodeModel info = addNode(model, UIContextNodes.MuiInfo.class, new Vector2f(0, 400));
        wire(model, widget, MemberNodes.RESULT, info, "mui");
        NodeModel select = addNode(model, UIQueryNodes.SelectId.class, new Vector2f(300, 400));
        wire(model, info, "root", select, "root");
        setInputConstant(select, "id", MANA_LABEL);
        NodeModel setText = addNode(model, UIValueNodes.SetText.class, new Vector2f(900, 0));
        wire(model, tick, "next", setText, "trigger");
        wire(model, select, "first", setText, "element");
        wire(model, text, "out", setText, "text");
        NodeModel redraw = addFunction(model, WorldUIComponent.class, "requestRenderUpdate", new Vector2f(1200, 0));
        wire(model, setText, "next", redraw, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** One health, gone — the whole of {@code GE_Damage}. */
    private static EffectDocument damage() {
        EffectDocument document = new EffectDocument();
        EffectDocument.Row row = new EffectDocument.Row();
        row.attribute = AttributeRef.of(AttributeSets.HEALTH);
        row.op = ModOp.ADD_BASE;
        row.magnitude.value = -DAMAGE;
        document.rows().add(row);
        return document;
    }

    /**
     * <b>A poison</b> — the smallest effect that is not instant, and the one that shows what the
     * layer is actually for: it <b>lasts</b>, it <b>ticks</b>, it <b>holds a tag</b> while it is on,
     * and it <b>stacks</b> up to three times.
     *
     * <p>⚠️ A periodic effect's modifier is <i>executed</i> each tick rather than held, so the health
     * it takes is gone for good — which is the difference between a poison and a debuff, and the
     * reason the two need different durations rather than different numbers.
     */
    private static EffectDocument poison() {
        EffectDocument document = new EffectDocument();
        document.setDuration(EffectDuration.HAS_DURATION);
        document.setDurationSeconds(POISON_SECONDS);
        document.setPeriod(POISON_PERIOD);
        document.setExecuteOnApplication(true);
        document.setStacking(Stacking.Type.AGGREGATE_BY_TARGET, 3);

        EffectDocument.Row row = new EffectDocument.Row();
        row.attribute = AttributeRef.of(AttributeSets.HEALTH);
        row.op = ModOp.ADD_BASE;
        row.magnitude.value = -DAMAGE;
        document.rows().add(row);

        EffectComponentRow granted = new EffectComponentRow();
        granted.kind = EffectComponents.GrantTagsToTarget.KIND;
        granted.tags.set(GameplayTagContainer.parse(POISONED_TAG));
        document.componentRows().add(granted);
        // what it IS, which is what a cure asks for — the ward's cleanse names no asset
        document.componentRows()
                .add(EffectComponentRow.of(
                        new EffectComponents.AssetTags(GameplayTagContainer.parse(POISON_EFFECT_TAG))));
        return document;
    }

    /** What one swing costs: a stamina. An effect, because in Unreal a cost is always an effect. */
    private static EffectDocument cost() {
        EffectDocument document = new EffectDocument();
        EffectDocument.Row row = new EffectDocument.Row();
        row.attribute = AttributeRef.of(AttributeSets.STAMINA);
        row.op = ModOp.ADD_BASE;
        row.magnitude.value = -STAMINA_PER_SWING;
        document.rows().add(row);
        return document;
    }

    /**
     * <b>The swing's gates</b> — it costs a stamina, and it cannot start while something else is
     * winding up.
     *
     * <p>⚠️⚠️ Neither is a branch in the graph, and that is the point of M4. The cost is an effect
     * the ability system checks before the graph runs and {@code Commit Ability} spends inside it;
     * the interlock is one tag, held by the <b>other</b> ability while it casts, that this one
     * refuses to start alongside — so neither ability names the other and a third one added later
     * joins the interlock by writing the same tag.
     */
    private static AbilitySettings swingGates(String costRef) {
        return AbilitySettings.of(
                GameplayTagContainer.parse(SWING_TAG), // what it IS, for anything that cancels it
                new GameplayTagRequirements(new GameplayTagContainer(), GameplayTagContainer.parse(CASTING_TAG), null),
                new GameplayTagContainer(),
                new GameplayTagContainer(),
                new GameplayTagContainer(),
                costRef,
                "");
    }

    /**
     * The poison's: it holds {@value #CASTING_TAG} for as long as it is winding up.
     *
     * <p>⚠️⚠️ <b>And the server's run is not ended by the client's.</b> The ability is predicted — the
     * player's client runs it too, and a client's {@code End Ability} is sent up and ends the server's
     * run ({@code bServerRespectsRemoteAbilityCancellation}, on by default, as Unreal's). Both runs wait
     * the same cast time from their own start, so the client's end reaches the server in the very tick
     * the server's own wait runs out — and when it is handled first, the server's run ends before it
     * lands the poison. Unreal's answer for an ability whose payoff is the server's is this switch: the
     * client's run ends when its wait does, the server's when it has applied the effect.
     */
    private static AbilitySettings poisonGates() {
        return AbilitySettings.of(
                        GameplayTagContainer.parse(POISON_ABILITY_TAG),
                        new GameplayTagRequirements(),
                        GameplayTagContainer.parse(CASTING_TAG),
                        new GameplayTagContainer(),
                        new GameplayTagContainer(),
                        "",
                        "")
                .withNet(new AbilityNetSettings(
                        NetExecutionPolicy.LOCAL_PREDICTED,
                        NetSecurityPolicy.CLIENT_OR_SERVER,
                        false,
                        false,
                        false,
                        InstancingPolicy.INSTANCED_PER_ACTOR));
    }

    /**
     * <b>The ability itself, as its own graph</b> — the asset an author double-clicks:
     *
     * <pre>
     *   [Event Activate Ability] → (Delay castSeconds) → Apply Gameplay Effect To Self → End Ability
     * </pre>
     *
     * <p>⚠️⚠️ <b>This is the part that used to live in the character's script</b>, as a Custom Script
     * Event block the ability asset named by string. Moving it here is the whole of M4's first change, and
     * what it buys is visible in this one method: the wait below is an <b>ability's</b> wait, so
     * cancelling the ability sweeps it up, {@code On End Ability} can undo what it started, and the
     * character's script no longer has six abilities' bodies in it reading one another's variables.
     *
     * <p>⚠️ The delay is a real cast time, not decoration: it is the smallest thing that makes an
     * ability something other than a function call, and it is what makes "it is still running, so
     * the second press does nothing" observable rather than instantaneous.
     *
     * @param effectRef   what it applies when it lands
     * @param castSeconds the wind-up; {@code 0} for an ability that lands at once
     */
    private static CompoundTag abilityGraph(String effectRef, float castSeconds) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));

        // ⚠️⚠️ Commit first, and branch on it. The gates were CHECKED before this graph was entered;
        // this is where they are PAID, and the false pin is not paranoia — between the check and
        // here the body may have spent its stamina on something else. An ability that ignores the
        // pin is one that does its whole job for free on the tick it could not afford it.
        NodeModel commit = addFunction(model, AbilityActivation.class, "commitAbility", new Vector2f(340, 0));
        wire(model, activate, "next", commit, "trigger");
        NodeModel paid =
                addNode(model, com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode.class, new Vector2f(680, 0));
        wire(model, commit, MemberNodes.RESULT, paid, "cond");
        wire(model, commit, "next", paid, "in");

        NodeModel applyAfter = paid;
        String applyPin = "trueExec";
        if (castSeconds > 0f) {
            NodeModel wait = addFunction(model, FlowControlLibrary.class, "delay", new Vector2f(1020, 0));
            setInputConstant(wait, "duration", castSeconds);
            wire(model, paid, "trueExec", wait, "trigger");
            applyAfter = wait;
            applyPin = "completed";
        }

        NodeModel apply =
                addFunction(model, AbilitySystemComponent.class, "applyGameplayEffectToSelf", new Vector2f(1360, 0));
        setInputConstant(apply, "gameplayEffectClass", effectRef);
        // ⚠️ The level the effect is applied at is the ability's, wired from the entry — Unreal's
        // MakeOutgoingSpec(class, GetAbilityLevel(), context). Wired rather than left at 1 because
        // "the same ability at level 5 hits harder" is the reason the pin exists at all.
        wire(model, activate, "level", apply, "level");
        wire(model, applyAfter, applyPin, apply, "trigger");

        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility", new Vector2f(1700, 0));
        wire(model, apply, "next", end, "trigger");
        // ⚠️ The unpaid branch ends it too. An ability that fails to commit and does not end is an
        // ability that is stuck running for ever, which is the same key that stops working.
        wire(model, paid, "falseExec", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * G, H, J and K, and nothing suppressed.
     *
     * <p>⚠️ Unlike the sword example this takes nothing away from vanilla: none is a key Minecraft
     * uses, so there is no fight over them, and an example about the gameplay layer should not also
     * be a lesson in input suppression.
     */
    private static InputContextDef keys(
            String actionRef, String poisonActionRef, String arcaneActionRef, String wardActionRef) {
        InputContextDef context = new InputContextDef();
        context.bind(new InputBinding(KeySpec.raw(SWING_KEY), new InputMappingDef(actionRef)));
        context.bind(new InputBinding(KeySpec.raw(POISON_KEY), new InputMappingDef(poisonActionRef)));
        context.bind(new InputBinding(KeySpec.raw(ARCANE_KEY), new InputMappingDef(arcaneActionRef)));
        context.bind(new InputBinding(KeySpec.raw(WARD_KEY), new InputMappingDef(wardActionRef)));
        return context;
    }

    /**
     * <b>The character's script is one block per key</b>, and where it runs is the whole lesson:
     *
     * <pre>
     *   [the player's client]  On Input Action(Swing).started  →  Try Activate Ability(Swing)
     * </pre>
     *
     * <p>⚠️⚠️ <b>The ability's body is not here, and that is M4.</b> It used to be
     * {@code Custom Script Event(Swing) → Apply Gameplay Effect To Self → End Ability} sitting right here, in the
     * <i>character's</i> graph, with the ability asset naming it by string. It lives in the ability
     * now ({@link #abilityGraph}). What this file keeps is the only part that is genuinely the
     * character's business: which key asks for which ability.
     *
     * <p>⚠️⚠️ <b>Activated where the key was pressed, as Unreal's are</b> (doc 41 §17.10.2). The ability is
     * predicted: the player's copy runs it at once and asks the server to run it too, and it is the
     * server's copy whose effect lands — an attribute is the server's answer, and a client that
     * changed its own would be overwritten by the next update. The client's copy only shows what it
     * expects. It used to be a server RPC that activated the ability there: a round trip before
     * anything happened, and nothing predicted.
     *
     * <p>⚠️ And the separation that is the ability system's own: the key does not apply the effect.
     * It activates the <b>ability</b>, and the ability's own graph is what applies it — which is why
     * a second press while the first is still winding up does nothing, and why every gate (a cost, a
     * cooldown, a tag that blocks it) lands on the ability rather than in every graph that presses a
     * key.
     */
    private static CompoundTag script(
            String actionRef,
            String abilityRef,
            String poisonActionRef,
            String poisonAbilityRef,
            String arcaneActionRef,
            String arcaneAbilityRef,
            String wardActionRef,
            String wardAbilityRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        chain(model, actionRef, abilityRef, PRESSED_VAR, 0f);
        // ⚠️ The second key is the same block with different names — which is the point: an
        // ability that winds up and poisons is not a different KIND of thing from one that takes a
        // health at once, it is another asset the same press asks for.
        chain(model, poisonActionRef, poisonAbilityRef, POISONED_VAR, 700f);
        // and so is the third: its cost and its cooldown are the asset's, not this graph's
        chain(model, arcaneActionRef, arcaneAbilityRef, ARCANE_VAR, 1400f);
        // and the fourth: that it runs on the server alone is the asset's too — the press asks the server for it
        chain(model, wardActionRef, wardAbilityRef, WARD_VAR, 2100f);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** One key → one ability, laid out below {@code y}. */
    private static void chain(
            CustomGraphModelImpl model, String actionRef, String abilityRef, String pressedVar, float y) {
        NodeModel key = addNode(model, EsInputNodes.InputActionEvent.class, new Vector2f(0, y));
        setOption(key, EsInputNodes.ACTION_OPTION, actionRef);
        // ⚠️ A variable that records the press on the side the press happened. It is here for the
        // reason a demo of a seven-link chain needs it: every way the chain can break shows up as
        // nothing happening, and this is the one reading that separates "the key never arrived" from
        // "the key arrived and the server said no".
        NodeModel pressed = addNode(
                model, com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode.class, new Vector2f(340, y - 180));
        setOption(pressed, "varName", pressedVar);
        wire(model, key, "elapsedSeconds", pressed, "value");
        wire(model, key, "started", pressed, "trigger");

        NodeModel activate =
                addFunction(model, AbilitySystemComponent.class, "tryActivateAbilityByClass", new Vector2f(680, y));
        setInputConstant(activate, "abilityToActivate", abilityRef);
        wire(model, pressed, "next", activate, "trigger");
    }
}
