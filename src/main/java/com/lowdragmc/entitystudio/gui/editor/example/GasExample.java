package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.gui.editor.ability.AbilityDocument;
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
    /** How much health one press takes. */
    public static final float DAMAGE = 1f;

    /** What {@link #install} wrote, so a scenario and a command can name the same things. */
    public record Built(ResourceLocation prefab, String effectRef, String abilityRef,
                        String actionRef, String contextRef, String scriptRef) {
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
        String contextRef = writeAsset(InputContextResource.INSTANCE, name + "Keys", keys(actionRef));
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "Script",
                script(actionRef, abilityRef, effectRef));

        ESObject root = new ESObject(name);
        AbilitySystemComponent system = new AbilitySystemComponent();
        system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT));
        system.setAbilityRefs(List.of(abilityRef));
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

        return new Built(writePrefab(name, root), effectRef, abilityRef, actionRef, contextRef, scriptRef);
    }

    /** One health, gone — the whole of {@code GE_Damage}. */
    private static EffectDocument damage() {
        EffectDocument document = new EffectDocument();
        EffectDocument.Row row = new EffectDocument.Row();
        row.attribute = AttributeRef.of(AttributeSets.HEALTH);
        row.op = ModOp.ADD_BASE;
        row.magnitude = -DAMAGE;
        document.rows().add(row);
        return document;
    }

    private static AbilityDocument swing() {
        AbilityDocument document = new AbilityDocument();
        document.setEvent(SWING_EVENT);
        return document;
    }

    /**
     * G, and nothing suppressed.
     *
     * <p>⚠️ Unlike the sword example this takes nothing away from vanilla: G is not a key Minecraft
     * uses, so there is no fight over it, and an example about the gameplay layer should not also be
     * a lesson in input suppression.
     */
    private static InputContextDef keys(String actionRef) {
        InputContextDef context = new InputContextDef();
        context.bind(new InputBinding(KeySpec.raw(SWING_KEY), new InputMappingDef(actionRef)));
        return context;
    }

    /**
     * Three blocks, and which side each runs on is the whole lesson:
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
    private static CompoundTag script(String actionRef, String abilityRef, String effectRef) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        // ⚠️ The entry first: a call node's argument pins ARE the entry's declaration, so an entry
        // built after its caller would leave the caller with no pins (SwordInputExample says the
        // same thing at more length). This one carries nothing, which is legal and is the point —
        // "I pressed the key" is the whole message.
        NodeModel entry = addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, 320));
        setOption(entry, "name", RPC_SWING);

        NodeModel key = addNode(model, EsInputNodes.InputActionEvent.class, new Vector2f(0, 0));
        setOption(key, EsInputNodes.ACTION_OPTION, actionRef);
        // ⚠️ A variable that records the press on the side the press happened. It is here for the
        // reason a demo of a seven-link chain needs it: every way the chain can break shows up as
        // nothing happening, and this is the one reading that separates "the key never arrived" from
        // "the key arrived and the server said no".
        NodeModel pressed = addNode(model,
                com.lowdragmc.kilagraph.blueprint.nodes.exec.SetVarNode.class, new Vector2f(340, -180));
        setOption(pressed, "varName", PRESSED_VAR);
        wire(model, key, "elapsedSeconds", pressed, "value");
        wire(model, key, "started", pressed, "trigger");

        NodeModel ask = addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(680, 0));
        setOption(ask, "name", RPC_SWING);
        wire(model, pressed, "next", ask, "trigger");

        NodeModel activate = addNode(model, EsAbilityNodes.ActivateAbility.class, new Vector2f(340, 320));
        setInputConstant(activate, "ability", abilityRef);
        wire(model, entry, "next", activate, "trigger");

        NodeModel body = addNode(model, EsLatentNodes.CustomEvent.class, new Vector2f(0, 640));
        setOption(body, "name", SWING_EVENT);
        NodeModel hurt = addNode(model, EsEffectNodes.ApplyEffect.class, new Vector2f(340, 640));
        setInputConstant(hurt, "effect", effectRef);
        wire(model, body, "next", hurt, "trigger");
        NodeModel end = addNode(model, EsAbilityNodes.EndAbility.class, new Vector2f(680, 640));
        setInputConstant(end, "ability", abilityRef);
        wire(model, hurt, "next", end, "trigger");

        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
