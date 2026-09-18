package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilityDocument;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectComponentRow;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityNodes;
import com.lowdragmc.entitystudio.runtime.script.EsEffectNodes;
import com.lowdragmc.entitystudio.runtime.script.EsLatentNodes;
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
 * <p>⚠️ <b>No model, no animation, no montage.</b> Deliberately: every other example in this folder
 * is about how a character looks, and mixing this one in with them would make the smallest possible
 * demonstration of the gameplay layer into the largest file in the folder. What is here is the
 * funnel and nothing else — which is also what makes it useful as the thing a scenario drives.
 *
 * <p>⚠️ <b>It hurts whatever it is aimed at, and unwired that is the wearer.</b> Targeting — a sweep
 * that decides who was hit — is M3, where {@code AttackNotify}'s payload becomes an effect
 * reference. Until then the ability applies to its own body, which is enough to prove the chain
 * runs and honest about what has not been built.
 */
public final class GasExample {

    /** G: not a key any other example in this folder binds, and not one Minecraft uses. */
    public static final String SWING_KEY = "key.keyboard.g";
    /** The custom event the ability's body is. */
    public static final String SWING_EVENT = "Swing";
    /** What the client asks the server for when the key goes down. */
    public static final String RPC_SWING = "Swing";
    /** The script variable the client sets when the key fires — see {@link #script}. */
    public static final String PRESSED_VAR = "Pressed";
    /** The same reading for the second key. */
    public static final String POISONED_VAR = "Envenomed";
    /** How much health one press takes. */
    public static final float DAMAGE = 1f;

    /** H: the second key, which applies something that lasts. */
    public static final String POISON_KEY = "key.keyboard.h";
    public static final String POISON_EVENT = "Poison";
    public static final String RPC_POISON = "Poison";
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

    /** What {@link #install} wrote, so a scenario and a command can name the same things. */
    public record Built(ResourceLocation prefab, String effectRef, String abilityRef,
                        String actionRef, String contextRef, String scriptRef,
                        String poisonEffectRef, String poisonAbilityRef, String poisonActionRef) {
    }

    private GasExample() {
    }

    /**
     * Writes the effect, the ability, the input action and context, the script and the prefab.
     *
     * @param name the prefab's name; every asset is named after it
     */
    public static Built install(String name) {
        String effectRef = writeAsset(EffectResource.INSTANCE, name + "Damage", damage());
        String abilityRef = writeAsset(AbilityResource.INSTANCE, name + "Swing", swing());
        String actionRef = writeAsset(InputActionResource.INSTANCE, name + "Swing",
                new InputActionDef().valueType(InputValueType.BOOL));
        String poisonEffectRef = writeAsset(EffectResource.INSTANCE, name + "Poison", poison());
        String poisonAbilityRef = writeAsset(AbilityResource.INSTANCE, name + "Envenom",
                ability(POISON_EVENT));
        String poisonActionRef = writeAsset(InputActionResource.INSTANCE, name + "Envenom",
                new InputActionDef().valueType(InputValueType.BOOL));
        String contextRef = writeAsset(InputContextResource.INSTANCE, name + "Keys",
                keys(actionRef, poisonActionRef));
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "Script",
                script(actionRef, abilityRef, effectRef, poisonActionRef, poisonAbilityRef, poisonEffectRef));

        ESObject root = new ESObject(name);
        AbilitySystemComponent system = new AbilitySystemComponent();
        system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT));
        system.setAbilityRefs(List.of(abilityRef, poisonAbilityRef));
        root.addComponent(system);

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

        return new Built(writePrefab(name, root), effectRef, abilityRef, actionRef, contextRef, scriptRef,
                poisonEffectRef, poisonAbilityRef, poisonActionRef);
    }

    /** One health, gone — the whole of {@code GE_Damage}. */
    private static EffectDocument damage() {
        EffectDocument document = new EffectDocument();
        EffectDocument.Row row = new EffectDocument.Row();
        row.attribute = AttributeRef.of(AttributeSets.HEALTH);
        row.op = ModOp.ADD_BASE;
        row.value = -DAMAGE;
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
        row.value = -DAMAGE;
        document.rows().add(row);

        EffectComponentRow granted = new EffectComponentRow();
        granted.kind = EffectComponents.GrantTagsToTarget.KIND;
        granted.tags = POISONED_TAG;
        document.componentRows().add(granted);
        return document;
    }

    private static AbilityDocument swing() {
        return ability(SWING_EVENT);
    }

    private static AbilityDocument ability(String event) {
        AbilityDocument document = new AbilityDocument();
        document.setEvent(event);
        return document;
    }

    /**
     * G and H, and nothing suppressed.
     *
     * <p>⚠️ Unlike the sword example this takes nothing away from vanilla: neither is a key Minecraft
     * uses, so there is no fight over them, and an example about the gameplay layer should not also
     * be a lesson in input suppression.
     */
    private static InputContextDef keys(String actionRef, String poisonActionRef) {
        InputContextDef context = new InputContextDef();
        context.bind(new InputBinding(KeySpec.raw(SWING_KEY), new InputMappingDef(actionRef)));
        context.bind(new InputBinding(KeySpec.raw(POISON_KEY), new InputMappingDef(poisonActionRef)));
        return context;
    }

    /**
     * Two keys, three blocks each, and which side each block runs on is the whole lesson:
     *
     * <pre>
     *   [client]  On Input Action(Swing).started  →  Call Server RPC("Swing")
     *   [server]  Server RPC entry("Swing")       →  Activate Ability(Swing)
     *   [server]  Custom Event(Swing)             →  Apply Effect(Damage)  →  End Ability(Swing)
     * </pre>
     *
     * <p>⚠️⚠️ <b>The key cannot apply the effect itself.</b> Input happens on the copy a player is
     * sitting at, and an attribute is the server's answer — a client that changed its own would be
     * overwritten by the next update, having shown a wrong number in between. So the press asks, and
     * the server decides. This is the shape doc 33 §4.4 describes and the one M4's prediction
     * replaces: it will run the ability locally <i>as well</i>, under a key the server can reject.
     *
     * <p>⚠️ And the second separation, which is the ability system's own: the RPC does not apply the
     * effect either. It activates the <b>ability</b>, and the ability's body is what applies it —
     * which is why a second press while the first is still running does nothing, and why every gate
     * M4 adds (a cost, a cooldown, a tag that blocks it) lands in one place rather than in every
     * graph that presses a key.
     */
    private static CompoundTag script(String actionRef, String abilityRef, String effectRef,
                                      String poisonActionRef, String poisonAbilityRef,
                                      String poisonEffectRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        chain(model, actionRef, abilityRef, effectRef, RPC_SWING, SWING_EVENT, PRESSED_VAR, 0f);
        // ⚠️ The second key is the same three blocks with different names — which is the point: an
        // ability that applies a five-second poison is not a different KIND of thing from one that
        // takes a health, it is the same graph pointed at an effect with a duration on it.
        chain(model, poisonActionRef, poisonAbilityRef, poisonEffectRef, RPC_POISON, POISON_EVENT,
                POISONED_VAR, 1100f);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /** One key → one server request → one ability → one effect, laid out below {@code y}. */
    private static void chain(CustomGraphModelImpl model, String actionRef, String abilityRef,
                              String effectRef, String rpc, String event, String pressedVar, float y) {

        // ⚠️ The entry first: a call node's argument pins ARE the entry's declaration, so an entry
        // built after its caller would leave the caller with no pins (SwordInputExample says the
        // same thing at more length). This one carries nothing, which is legal and is the point —
        // "I pressed the key" is the whole message.
        NodeModel entry = addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, y + 320));
        setOption(entry, "name", rpc);

        NodeModel key = addNode(model, EsInputNodes.InputActionEvent.class, new Vector2f(0, y));
        setOption(key, EsInputNodes.ACTION_OPTION, actionRef);
        // ⚠️ A variable that records the press on the side the press happened. It is here for the
        // reason a demo of a seven-link chain needs it: every way the chain can break shows up as
        // nothing happening, and this is the one reading that separates "the key never arrived" from
        // "the key arrived and the server said no".
        NodeModel pressed = addNode(model,
                com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode.class, new Vector2f(340, y - 180));
        setOption(pressed, "varName", pressedVar);
        wire(model, key, "elapsedSeconds", pressed, "value");
        wire(model, key, "started", pressed, "trigger");

        NodeModel ask = addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(680, y));
        setOption(ask, "name", rpc);
        wire(model, pressed, "next", ask, "trigger");

        NodeModel activate = addNode(model, EsAbilityNodes.ActivateAbility.class, new Vector2f(340, y + 320));
        setInputConstant(activate, EsAbilityNodes.ABILITY_PIN, abilityRef);
        wire(model, entry, "next", activate, "trigger");

        NodeModel body = addNode(model, EsLatentNodes.CustomEvent.class, new Vector2f(0, y + 640));
        setOption(body, "name", event);
        NodeModel hurt = addNode(model, EsEffectNodes.ApplyEffect.class, new Vector2f(340, y + 640));
        setInputConstant(hurt, EsEffectNodes.EFFECT_PIN, effectRef);
        wire(model, body, "next", hurt, "trigger");
        NodeModel end = addNode(model, EsAbilityNodes.EndAbility.class, new Vector2f(680, y + 640));
        setInputConstant(end, EsAbilityNodes.ABILITY_PIN, abilityRef);
        wire(model, hurt, "next", end, "trigger");
    }
}
