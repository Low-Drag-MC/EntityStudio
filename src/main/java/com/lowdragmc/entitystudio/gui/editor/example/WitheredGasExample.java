package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.attributes.AttributeRef;
import com.lowdragmc.entitystudio.core.attributes.AttributeSets;
import com.lowdragmc.entitystudio.core.effects.EffectDuration;
import com.lowdragmc.entitystudio.core.effects.EffectComponents;
import com.lowdragmc.entitystudio.core.attributes.ModOp;
import com.lowdragmc.entitystudio.core.effects.Stacking;
import com.lowdragmc.entitystudio.core.tags.GameplayTagContainer;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectComponentRow;
import com.lowdragmc.entitystudio.gui.editor.effects.EffectDocument;
import com.lowdragmc.entitystudio.gui.editor.resource.AbilityResource;
import com.lowdragmc.entitystudio.gui.editor.resource.EffectResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityNodes;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityTaskNodes;
import com.lowdragmc.entitystudio.runtime.script.EsCollisionQueryNodes;
import com.lowdragmc.entitystudio.runtime.script.EsEffectNodes;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.script.EsMontageNodes;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.EsScriptNodes;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.string.MatchesNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

import java.util.List;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>The withered character with a Gameplay Ability System on it</b> — three attacks that show what
 * the layer is for (doc 33 §29).
 *
 * <pre>
 *   F  Strike   one target in front          a montage, a trace, one effect
 *   G  Cleave   everything within 3 blocks   the same, with Apply Effect To Targets
 *   H  Plague   everything within 4 blocks   a LASTING effect: they bleed for six seconds
 * </pre>
 *
 * <p><b>What this file is really showing is the composition</b>, which is four components and four
 * kinds of asset:
 *
 * <pre>
 *   the withered prefab (its own mover, camera, animation blueprint, input)
 *     + AbilitySystemComponent   ← attributes, the three abilities, the tags
 *     + ScriptComponent          ← key → server → Try Activate Ability
 *     + InputContextComponent    ← which key means which action
 *
 *   es_effect   ×3   what a hit DOES
 *   es_ability  ×3   what an attack IS — a graph with its own lifetime
 *   input action×3   a name a key can be bound to
 *   input context×1  the bindings
 * </pre>
 *
 * <p>⚠️ <b>A SECOND input context and a SECOND script, beside the withered's own.</b> Contexts are
 * additive ({@code ESCommonComponents} declares {@code allowsMultiple} for exactly this), so the
 * character keeps its combo, its dodge and its skills, and this adds three keys to them. Merging
 * them into the withered's own script would make the ability layer look like something you have to
 * rebuild a character to adopt, which is the opposite of what it is.
 *
 * <p>⚠️⚠️ <b>The three abilities differ only in their graph.</b> Same component, same attributes,
 * same key plumbing: what makes Cleave hit a crowd and Plague hit them for six seconds is two nodes
 * and an effect asset. That is the whole claim of the layer, and it is why they are in one file.
 */
public final class WitheredGasExample {

    /** One target in front. */
    public static final String STRIKE_KEY = "key.keyboard.f";
    /** Everything in a radius. */
    public static final String CLEAVE_KEY = "key.keyboard.g";
    /** Everything in a radius, bleeding. */
    public static final String PLAGUE_KEY = "key.keyboard.h";

    /** Health a single strike takes. */
    public static final float STRIKE_DAMAGE = 4f;
    /** Health each body in the cleave takes — less than a strike, because it hits several. */
    public static final float CLEAVE_DAMAGE = 2f;
    /** Health the plague takes each time it bites. */
    public static final float PLAGUE_BITE = 1f;
    public static final float PLAGUE_SECONDS = 6f;
    public static final float PLAGUE_PERIOD = 1f;

    /**
     * How far a strike reaches, blocks — short, so it takes whatever it is up against and nothing
     * else.
     *
     * <p>⚠️ <b>Reach, not direction.</b> {@code Overlap Sphere} is what Unreal's
     * {@code SphereOverlapActors} is: a radius round a point, with no facing in it. A strike that
     * should only hit what is <i>in front</i> wants the character's own authored attack collider
     * ({@code Attack Overlap}), which is the sword example's shape and is directional because the
     * blade is. This one is short instead, which is the honest version of the same demonstration:
     * one body at arm's length against three in a circle.
     */
    public static final float STRIKE_REACH = 1.5f;
    public static final float CLEAVE_RADIUS = 3.5f;
    public static final float PLAGUE_RADIUS = 4f;

    /** What the plague holds on whoever has it — a tag anything else can read or block on. */
    public static final String PLAGUED_TAG = "state.plagued";

    /** The body locked to the camera, as {@code /entitystudio_example withered} installs it. */
    public static final boolean ORIENT_TO_MOVEMENT = false;

    private static final String RPC_STRIKE = "GasStrike";
    private static final String RPC_CLEAVE = "GasCleave";
    private static final String RPC_PLAGUE = "GasPlague";

    private WitheredGasExample() {
    }

    /** What {@link #install} wrote, so a scenario can name each piece. */
    public record Built(ResourceLocation prefabRef,
                        String strikeEffectRef, String cleaveEffectRef, String plagueEffectRef,
                        String strikeAbilityRef, String cleaveAbilityRef, String plagueAbilityRef,
                        String contextRef, String scriptRef,
                        WitheredExample.Installed character) {
    }

    /**
     * Builds the withered character, then hangs the ability layer on it.
     *
     * <p>⚠️ The character is built by {@link WitheredExample} unchanged — this file adds components
     * to the tree it produced rather than reproducing it. A GAS layer that needed its own copy of a
     * character would be a layer nobody could add to a character they already had.
     */
    public static Built install(String sourceName, WitheredSet set, String name) {
        // ⚠️⚠️ <b>The order is a ring, and this is where it is cut.</b> The abilities name the
        // character's montages, so the character has to exist first; the ability system names the
        // abilities, so the tree has to be written again once they do. The hook hands over the tree
        // rather than a copy, so what is written the second time is the same object.
        ESObject[] tree = new ESObject[1];
        WitheredExample.Installed character = WitheredExample.install(sourceName, set, name,
                ORIENT_TO_MOVEMENT, root -> tree[0] = root);

        String strikeEffect = writeAsset(EffectResource.INSTANCE, name + "Strike", instant(STRIKE_DAMAGE));
        String cleaveEffect = writeAsset(EffectResource.INSTANCE, name + "Cleave", instant(CLEAVE_DAMAGE));
        String plagueEffect = writeAsset(EffectResource.INSTANCE, name + "Plague", plague());

        String strikeAbility = writeAsset(AbilityResource.INSTANCE, name + "StrikeAbility",
                AbilityCodec.write(AbilityDef.of("", strikeGraph(strikeEffect,
                        character.lightMontageRef()))));
        String cleaveAbility = writeAsset(AbilityResource.INSTANCE, name + "CleaveAbility",
                AbilityCodec.write(AbilityDef.of("", areaGraph(cleaveEffect,
                        character.heavyMontageRef(), CLEAVE_RADIUS))));
        String plagueAbility = writeAsset(AbilityResource.INSTANCE, name + "PlagueAbility",
                AbilityCodec.write(AbilityDef.of("", areaGraph(plagueEffect,
                        character.skillsMontageRef(), PLAGUE_RADIUS))));

        String strikeAction = writeAsset(InputActionResource.INSTANCE, name + "StrikeKey",
                new InputActionDef().valueType(InputValueType.BOOL));
        String cleaveAction = writeAsset(InputActionResource.INSTANCE, name + "CleaveKey",
                new InputActionDef().valueType(InputValueType.BOOL));
        String plagueAction = writeAsset(InputActionResource.INSTANCE, name + "PlagueKey",
                new InputActionDef().valueType(InputValueType.BOOL));
        String contextRef = writeAsset(InputContextResource.INSTANCE, name + "GasKeys",
                keys(strikeAction, cleaveAction, plagueAction));
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "GasScript",
                script(strikeAction, strikeAbility, cleaveAction, cleaveAbility,
                        plagueAction, plagueAbility));

        addAbilityLayer(tree[0], List.of(strikeAbility, cleaveAbility, plagueAbility),
                contextRef, scriptRef);
        CharacterExample.writePrefab(name, tree[0]);

        return new Built(character.prefabRef(), strikeEffect, cleaveEffect, plagueEffect,
                strikeAbility, cleaveAbility, plagueAbility, contextRef, scriptRef, character);
    }

    /**
     * <b>The three components that make a body able to use abilities</b>, and nothing else.
     *
     * <p>This is the whole of "adding GAS to a prefab". ⚠️ Public and taking a bare {@link ESObject}
     * because that is the claim: any tree can have it, and a test can call it without a character.
     */
    public static void addAbilityLayer(ESObject root, List<String> abilityRefs,
                                       String contextRef, String scriptRef) {
        // ⚠️ The one the character already has, when it has one — the withered carries its own to run
        // its blows' effects, and a second ability system on one body is two sets of attributes that
        // disagree about how much health it has
        AbilitySystemComponent system = root.getComponent(AbilitySystemComponent.class);
        if (system == null) {
            system = new AbilitySystemComponent();
            root.addComponent(system);
        }
        // ⚠️ VANILLA as well as the numbers: it is how much of each of Minecraft's own behaviours
        // applies to this body, every one defaulting to "exactly as Minecraft does it". Granting it
        // changes nothing until something turns one — which is how the plague stops a fed player
        // healing the bleed back faster than it lands.
        system.setAttributeSets(List.of(AttributeSets.VITALS, AttributeSets.COMBAT, AttributeSets.VANILLA));
        system.setAbilityRefs(abilityRefs);

        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(scriptRef);
        root.addComponent(script);

        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(contextRef);
        root.addComponent(controls);
    }

    // ---- the effects: what a hit DOES ------------------------------------------------------

    /** Health, gone, at once — the ordinary damage effect. */
    private static EffectDocument instant(float damage) {
        EffectDocument document = new EffectDocument();
        EffectDocument.Row row = new EffectDocument.Row();
        row.attribute = AttributeRef.of(AttributeSets.HEALTH);
        row.op = ModOp.ADD_BASE;
        row.value = -damage;
        document.rows().add(row);
        return document;
    }

    /**
     * <b>Health over time</b>: six seconds, biting once a second, three stacks deep.
     *
     * <p>⚠️ The area part is not in here. This effect knows nothing about a radius — the ability
     * puts it on everything it found, and the effect then runs on each of them independently. That
     * split is why "make the plague last longer" is an edit to this asset and nothing else.
     */
    private static EffectDocument plague() {
        EffectDocument document = new EffectDocument();
        document.setDuration(EffectDuration.HAS_DURATION);
        document.setDurationSeconds(PLAGUE_SECONDS);
        document.setPeriod(PLAGUE_PERIOD);
        // ⚠️ The first bite lands on application rather than a second later, so a body that walks
        // out of the cloud immediately still took something — and so the effect is visible at all.
        document.setExecuteOnApplication(true);
        document.setStacking(Stacking.Type.AGGREGATE_BY_TARGET, 3);

        EffectDocument.Row row = new EffectDocument.Row();
        row.attribute = AttributeRef.of(AttributeSets.HEALTH);
        row.op = ModOp.ADD_BASE;
        row.value = -PLAGUE_BITE;
        document.rows().add(row);

        // the tag is the half that makes it more than damage: anything can ask "is this body
        // plagued", and an ability can refuse to start while it is
        EffectComponentRow tag = new EffectComponentRow();
        tag.kind = EffectComponents.GrantTagsToTarget.KIND;
        tag.tags.set(GameplayTagContainer.parse(PLAGUED_TAG));
        document.componentRows().add(tag);
        return document;
    }

    // ---- the abilities: what an attack IS --------------------------------------------------

    /**
     * <b>Strike</b> — {@code Activate → Commit → Play Montage and Wait → (blade is live) → Trace →
     * Apply Effect To Targets → End}.
     *
     * <p>⚠️ The damage hangs off the montage's own notify window, not off the activation: the blade
     * is live for a few frames in the middle of the swing, and an ability that applied its effect
     * when the key went down would land before the animation had moved.
     */
    private static CompoundTag strikeGraph(String effectRef, String montageRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel commit = addNode(model, EsAbilityGraphNodes.Commit.class, new Vector2f(260, 0));
        wire(model, activate, "next", commit, "trigger");

        NodeModel play = addNode(model, EsAbilityTaskNodes.PlayMontageAndWait.class, new Vector2f(520, 0));
        setInputConstant(play, EsMontageNodes.MONTAGE_PIN, montageRef);
        wire(model, commit, "next", play, "trigger");

        // ⚠️ The blow's own window opening is when the hit happens, not the key going down: the
        // weapon is live for a few frames in the middle of the swing.
        //
        // ⚠️⚠️ And THAT window, by name — not any window of the montage. This used to fire on every
        // notify begin, which was one hit while the light chain carried nothing but its ComboWindow;
        // once the chain's blows got Attack Windows of their own (doc 41 C3) every swing struck twice,
        // and the scenario's pig died between two readings.
        NodeModel isBlow = addNode(model, MatchesNode.class, new Vector2f(820, -320));
        wire(model, play, "notifyName", isBlow, "in");
        setInputConstant(isBlow, "pattern", WitheredExample.BLOW);
        NodeModel onBlow = addNode(model, BranchNode.class, new Vector2f(820, -180));
        wire(model, play, "onNotifyBegin", onBlow, "in");
        wire(model, isBlow, "out", onBlow, "cond");
        NodeModel reach = addNode(model, EsCollisionQueryNodes.SphereOverlapActors.class, new Vector2f(1060, -180));
        setInputConstant(reach, "radius", STRIKE_REACH);
        wire(model, onBlow, "trueExec", reach, "trigger");

        NodeModel apply = addNode(model, EsEffectNodes.ApplyEffectToTargets.class, new Vector2f(1360, -180));
        setInputConstant(apply, EsEffectNodes.EFFECT_PIN, effectRef);
        wire(model, reach, "actors", apply, "targets");
        wire(model, reach, "next", apply, "trigger");

        // ⚠️ Ended from the montage finishing, not from the hit: the swing has a recovery, and an
        // ability that ended on the hit would let the next key through during it.
        NodeModel end = addNode(model, EsAbilityGraphNodes.EndSelf.class, new Vector2f(820, 0));
        wire(model, play, "onCompleted", end, "trigger");
        wire(model, play, "onInterrupted", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>Cleave and Plague</b> — the same graph with a different effect and radius:
     * {@code Activate → Commit → Play Montage and Wait → (blended in) → Overlap → Apply To Targets → End}.
     *
     * <p>⚠️⚠️ <b>One graph for both</b>, and that is the demonstration: a crowd attack and a
     * lingering plague differ by which {@code es_effect} the node names. The instant one takes four
     * health now; the lasting one takes one health a second for six seconds and holds a tag while it
     * does. Neither fact is in this graph.
     */
    private static CompoundTag areaGraph(String effectRef, String montageRef, float radius) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        NodeModel commit = addNode(model, EsAbilityGraphNodes.Commit.class, new Vector2f(260, 0));
        wire(model, activate, "next", commit, "trigger");

        NodeModel play = addNode(model, EsAbilityTaskNodes.PlayMontageAndWait.class, new Vector2f(520, 0));
        setInputConstant(play, EsMontageNodes.MONTAGE_PIN, montageRef);
        wire(model, commit, "next", play, "trigger");

        // ⚠️⚠️ On the blend-in, NOT on a notify window: a notify is authored on a montage, and of
        // the withered's three only the light chain carries any. Hung on onNotifyBegin the hit here
        // would silently never land. Blended-in is the one moment every montage has.
        NodeModel overlap = addNode(model, EsCollisionQueryNodes.SphereOverlapActors.class, new Vector2f(820, -180));
        setInputConstant(overlap, "radius", radius);
        wire(model, play, "onBlendedIn", overlap, "trigger");

        NodeModel apply = addNode(model, EsEffectNodes.ApplyEffectToTargets.class, new Vector2f(1120, -180));
        setInputConstant(apply, EsEffectNodes.EFFECT_PIN, effectRef);
        wire(model, overlap, "actors", apply, "targets");
        wire(model, overlap, "next", apply, "trigger");

        NodeModel end = addNode(model, EsAbilityGraphNodes.EndSelf.class, new Vector2f(820, 0));
        wire(model, play, "onCompleted", end, "trigger");
        wire(model, play, "onInterrupted", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the keys ---------------------------------------------------------------------------

    private static InputContextDef keys(String strike, String cleave, String plague) {
        InputContextDef context = new InputContextDef();
        context.bind(new InputBinding(KeySpec.raw(STRIKE_KEY), new InputMappingDef(strike)));
        context.bind(new InputBinding(KeySpec.raw(CLEAVE_KEY), new InputMappingDef(cleave)));
        context.bind(new InputBinding(KeySpec.raw(PLAGUE_KEY), new InputMappingDef(plague)));
        return context;
    }

    /**
     * Three keys, three server requests, three abilities — the same two blocks each.
     *
     * <p>⚠️ The request goes to the server because abilities are the server's: an ability activated
     * on a client would spend a cost and apply effects that only one machine believes in.
     */
    private static CompoundTag script(String strikeAction, String strikeAbility,
                                      String cleaveAction, String cleaveAbility,
                                      String plagueAction, String plagueAbility) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        chain(model, strikeAction, strikeAbility, RPC_STRIKE, 0f);
        chain(model, cleaveAction, cleaveAbility, RPC_CLEAVE, 640f);
        chain(model, plagueAction, plagueAbility, RPC_PLAGUE, 1280f);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    private static void chain(CustomGraphModelImpl model, String actionRef, String abilityRef,
                              String rpc, float y) {
        // ⚠️ The entry before its caller: a call node's argument pins ARE the entry's declaration.
        NodeModel entry = addNode(model, EsScriptNodes.ServerRpc.class, new Vector2f(0, y + 300));
        setOption(entry, "name", rpc);

        NodeModel key = addNode(model, EsInputNodes.InputActionEvent.class, new Vector2f(0, y));
        setOption(key, EsInputNodes.ACTION_OPTION, actionRef);
        NodeModel ask = addNode(model, EsScriptNodes.CallServerRpc.class, new Vector2f(360, y));
        setOption(ask, "name", rpc);
        wire(model, key, "started", ask, "trigger");

        NodeModel activate = addNode(model, EsAbilityNodes.ActivateAbility.class, new Vector2f(360, y + 300));
        setInputConstant(activate, EsAbilityNodes.ABILITY_PIN, abilityRef);
        wire(model, entry, "next", activate, "trigger");
    }
}
