package com.lowdragmc.entitystudio.gui.editor.example;

import com.lowdragmc.entitystudio.core.ability.AbilityDef;
import com.lowdragmc.entitystudio.core.ability.AbilityNetSettings;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.ability.InstancingPolicy;
import com.lowdragmc.entitystudio.core.material.BlendMode;
import com.lowdragmc.entitystudio.core.material.BuiltinShaders;
import com.lowdragmc.entitystudio.core.material.MaterialData;
import com.lowdragmc.entitystudio.core.material.MaterialValue;
import com.lowdragmc.entitystudio.core.material.RenderStateOverrides;
import com.lowdragmc.entitystudio.core.material.TextureBinding;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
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
import com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MeshResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ScriptResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemComponent;
import com.lowdragmc.entitystudio.runtime.ability.AbilitySystemLibrary;
import com.lowdragmc.entitystudio.runtime.ability.TargetDataFilter;
import com.lowdragmc.entitystudio.runtime.ability.TargetingLocation;
import com.lowdragmc.entitystudio.runtime.ability.target.TargetActorClasses;
import com.lowdragmc.entitystudio.runtime.ability.target.WorldReticleComponent;
import com.lowdragmc.entitystudio.runtime.ability.tasks.WaitTargetDataTask;
import com.lowdragmc.entitystudio.runtime.asset.AbilityCodec;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.input.VanillaInteraction;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraph;
import com.lowdragmc.entitystudio.runtime.script.EsAbilityGraphNodes;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.collision.CollisionLibrary;
import com.lowdragmc.entitystudio.runtime.input.EsInputNodes;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.script.EsScriptGraph;
import com.lowdragmc.entitystudio.runtime.script.ScriptContext;
import com.lowdragmc.entitystudio.runtime.script.ScriptComponent;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.entitystudio.runtime.script.member.PinExpansions;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.kilagraph.blueprint.nodes.string.MatchesNode;
import com.lowdragmc.lowdraglib2.Platform;
import com.lowdragmc.lowdraglib2.math.HDRColor;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.List;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addFunction;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

/**
 * <b>The withered character with a Gameplay Ability System on it</b> — four attacks that show what
 * the layer is for (doc 33 §29, doc 41 §17.10).
 *
 * <pre>
 *   F  Strike   one target in front          a montage, a trace, one effect
 *   G  Cleave   everything within 3 blocks   the same, with Apply Effect To Targets
 *   H  Plague   everything within 4 blocks   a LASTING effect: they bleed for six seconds
 *   R  Blast    everything in a circle you   a circle on the ground follows the aim — green where it
 *               put down                     can go, red where it cannot; left click puts it down,
 *                                            right click takes it away
 * </pre>
 *
 * <p><b>What this file is really showing is the composition</b>, which is four components and four
 * kinds of asset:
 *
 * <pre>
 *   the withered prefab (its own mover, camera, animation blueprint, input)
 *     + AbilitySystemComponent   ← attributes, the four abilities, the tags
 *     + ScriptComponent          ← key → Try Activate Ability, where the key was pressed
 *     + InputContextComponent    ← which key means which action
 *     + AimOrigin                ← where the blast aims from
 *
 *   es_effect   ×4   what a hit DOES
 *   es_ability  ×4   what an attack IS — a graph with its own lifetime
 *   input action×6   a name a key can be bound to
 *   input context×2  the bindings, and the mouse buttons the blast adds while it aims (Add Mapping Context)
 *   prefab      ×1   the circle: a ring mesh, and a script that colours it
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

    /**
     * Every attack here runs once at a time — a second press while it plays is refused — which is
     * {@code InstancedPerActor}: Unreal's default, Per Execution, would start a second run beside the first.
     */
    private static final AbilitySettings ONE_AT_A_TIME = AbilitySettings.NONE.withNet(
            AbilityNetSettings.DEFAULT.withInstancingPolicy(InstancingPolicy.INSTANCED_PER_ACTOR));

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
     * <p>⚠️ <b>Reach, not direction.</b> {@code Sphere Overlap Actors By Channel} is what Unreal's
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

    /** Aim a circle on the ground, then everything in it (doc 41 §17.10). */
    public static final String BLAST_KEY = "key.keyboard.r";
    /** While the circle is up: puts it down — the fire button of Unreal's third-person template. */
    public static final String CONFIRM_KEY = "key.mouse.left";
    /** While the circle is up: takes it away, having done nothing. */
    public static final String CANCEL_KEY = "key.mouse.right";
    /** Health each body in the circle takes. */
    public static final float BLAST_DAMAGE = 3f;
    /** The circle's radius, blocks. */
    public static final float BLAST_RADIUS = 2.5f;
    /** How far from the body the circle may go, blocks. */
    public static final float BLAST_RANGE = 16f;
    /**
     * How wide a spot the circle needs — the ground trace's collision radius. It cannot go nearer the body than
     * twice this, nor where no spot that wide is free: that is when it turns red.
     */
    public static final float BLAST_FOOTPRINT = 1f;
    /** Where the aim starts: an empty object at the chest — Unreal's socket. */
    public static final String AIM_ORIGIN = "AimOrigin";
    /**
     * Above the character's own contexts, so while the circle is up the two mouse buttons confirm and cancel
     * rather than swing — Unreal's mapping context pushed at a higher priority for as long as the targeting lasts.
     */
    public static final int TARGETING_PRIORITY = 10;

    /** The body locked to the camera, as {@code /entitystudio_example withered} installs it. */
    public static final boolean ORIENT_TO_MOVEMENT = false;

    private WitheredGasExample() {
    }

    /** What {@link #install} wrote, so a scenario can name each piece. */
    public record Built(ResourceLocation prefabRef,
                        String strikeEffectRef, String cleaveEffectRef, String plagueEffectRef,
                        String strikeAbilityRef, String cleaveAbilityRef, String plagueAbilityRef,
                        String contextRef, String scriptRef,
                        String blastEffectRef, String blastAbilityRef, ResourceLocation reticleRef,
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
                        character.lightMontageRef()), ONE_AT_A_TIME)));
        String cleaveAbility = writeAsset(AbilityResource.INSTANCE, name + "CleaveAbility",
                AbilityCodec.write(AbilityDef.of("", areaGraph(cleaveEffect,
                        character.heavyMontageRef(), CLEAVE_RADIUS), ONE_AT_A_TIME)));
        String plagueAbility = writeAsset(AbilityResource.INSTANCE, name + "PlagueAbility",
                AbilityCodec.write(AbilityDef.of("", areaGraph(plagueEffect,
                        character.skillsMontageRef(), PLAGUE_RADIUS), ONE_AT_A_TIME)));

        // the keys that mean confirm and cancel while the circle is up — the blast adds them and takes them away
        String confirmAction = writeAsset(InputActionResource.INSTANCE, name + "ConfirmTarget",
                new InputActionDef().valueType(InputValueType.BOOL));
        String cancelAction = writeAsset(InputActionResource.INSTANCE, name + "CancelTarget",
                new InputActionDef().valueType(InputValueType.BOOL));
        String targetingRef = writeAsset(InputContextResource.INSTANCE, name + "Targeting",
                targetingContext(confirmAction, cancelAction));

        // the blast: what it takes, what it shows where it aims, and the ability
        String blastEffect = writeAsset(EffectResource.INSTANCE, name + "Blast", instant(BLAST_DAMAGE));
        String reticleScript = writeAsset(ScriptResource.INSTANCE, name + "ReticleScript", reticleScript());
        String ringMesh = writeAsset(MeshResource.INSTANCE, name + "ReticleRing", ringMesh(name + "ReticleRing"));
        String ringMaterial = writeAsset(MaterialResource.INSTANCE, name + "ReticleRing", ringMaterial(name + "ReticleRing"));
        ResourceLocation reticle = CharacterExample.writePrefab(name + "Reticle",
                reticle(name, reticleScript, ringMesh, ringMaterial));
        String blastAbility = writeAsset(AbilityResource.INSTANCE, name + "BlastAbility",
                AbilityCodec.write(AbilityDef.of("", blastGraph(blastEffect, character.skillsMontageRef(), reticle,
                        targetingRef), ONE_AT_A_TIME)));

        String strikeAction = writeAsset(InputActionResource.INSTANCE, name + "StrikeKey",
                new InputActionDef().valueType(InputValueType.BOOL));
        String cleaveAction = writeAsset(InputActionResource.INSTANCE, name + "CleaveKey",
                new InputActionDef().valueType(InputValueType.BOOL));
        String plagueAction = writeAsset(InputActionResource.INSTANCE, name + "PlagueKey",
                new InputActionDef().valueType(InputValueType.BOOL));
        String blastAction = writeAsset(InputActionResource.INSTANCE, name + "BlastKey",
                new InputActionDef().valueType(InputValueType.BOOL));
        String contextRef = writeAsset(InputContextResource.INSTANCE, name + "GasKeys",
                keys(strikeAction, cleaveAction, plagueAction, blastAction));
        String scriptRef = writeAsset(ScriptResource.INSTANCE, name + "GasScript",
                script(List.of(strikeAction, cleaveAction, plagueAction, blastAction),
                        List.of(strikeAbility, cleaveAbility, plagueAbility, blastAbility),
                        confirmAction, cancelAction));

        addAbilityLayer(tree[0], List.of(strikeAbility, cleaveAbility, plagueAbility, blastAbility),
                contextRef, scriptRef);
        addAimOrigin(tree[0]);
        CharacterExample.writePrefab(name, tree[0]);

        return new Built(character.prefabRef(), strikeEffect, cleaveEffect, plagueEffect,
                strikeAbility, cleaveAbility, plagueAbility, contextRef, scriptRef,
                blastEffect, blastAbility, reticle, character);
    }

    /**
     * <b>Where the aim starts</b>: an empty object at the chest, which follows the body as it moves while aiming —
     * Unreal's socket.
     */
    private static void addAimOrigin(ESObject root) {
        ESObject aim = new ESObject(AIM_ORIGIN);
        aim.transform().localPosition(0f, 1.4f, 0f);
        root.addChild(aim);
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
        row.magnitude.value = -damage;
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
        row.magnitude.value = -PLAGUE_BITE;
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
        NodeModel commit = addFunction(model, AbilityActivation.class, "commitAbility",new Vector2f(260, 0));
        wire(model, activate, "next", commit, "trigger");

        NodeModel play = InputExample.playMontageAndWait(model, montageRef, 520, 0);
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
        NodeModel reach = addFunction(model, CollisionLibrary.class, "sphereOverlapActorsByChannel",
                new Vector2f(1060, -180));
        setInputConstant(reach, "sphereRadius", STRIKE_REACH);
        wire(model, onBlow, "trueExec", reach, "trigger");

        NodeModel apply = addFunction(model, AbilitySystemComponent.class, "applyGameplayEffectToTargets",
                new Vector2f(1360, -180));
        setInputConstant(apply, "gameplayEffectClass", effectRef);
        wire(model, reach, "actors", apply, "targets");
        wire(model, reach, "next", apply, "trigger");

        // ⚠️ Ended from the montage finishing, not from the hit: the swing has a recovery, and an
        // ability that ended on the hit would let the next key through during it.
        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility",new Vector2f(820, 0));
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
        NodeModel commit = addFunction(model, AbilityActivation.class, "commitAbility",new Vector2f(260, 0));
        wire(model, activate, "next", commit, "trigger");

        NodeModel play = InputExample.playMontageAndWait(model, montageRef, 520, 0);
        wire(model, commit, "next", play, "trigger");

        // ⚠️⚠️ On the blend-in, NOT on a notify window: a notify is authored on a montage, and of
        // the withered's three only the light chain carries any. Hung on onNotifyBegin the hit here
        // would silently never land. Blended-in is the one moment every montage has.
        NodeModel overlap = addFunction(model, CollisionLibrary.class, "sphereOverlapActorsByChannel",
                new Vector2f(820, -180));
        setInputConstant(overlap, "sphereRadius", radius);
        wire(model, play, "onBlendedIn", overlap, "trigger");

        NodeModel apply = addFunction(model, AbilitySystemComponent.class, "applyGameplayEffectToTargets",
                new Vector2f(1120, -180));
        setInputConstant(apply, "gameplayEffectClass", effectRef);
        wire(model, overlap, "actors", apply, "targets");
        wire(model, overlap, "next", apply, "trigger");

        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility",new Vector2f(820, 0));
        wire(model, play, "onCompleted", end, "trigger");
        wire(model, play, "onInterrupted", end, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    /**
     * <b>Blast</b> — a circle aimed on the ground, then everything in it (doc 41 §17.10):
     *
     * <pre>
     *   Activate → Add Mapping Context (targeting) → Wait Target Data (Ground Trace, the player confirms)
     *     Valid Data → Commit → Play Montage and Wait
     *                    (blended in) → Wait Target Data (Radius round where it landed, at once) → Apply Effect To Target
     *                    (completed / interrupted) → End
     *     Cancelled  → Cancel
     *   On End → Remove Mapping Context
     * </pre>
     *
     * <p>The targeting context is Unreal's mapping context pushed at a higher priority for as long as the ability
     * runs: the mouse buttons confirm and cancel rather than swing, and the character's script hands them to the
     * ability system ({@code Input Confirm} / {@code Input Cancel}).
     *
     * <p>⚠️ <b>Both copies run it</b>, the player's and the server's, each doing its part: the player's puts the
     * circle up, lets them aim and sends where they put it; the server's waits for that and is the one whose
     * effect lands. The radius is worked out on both — Unreal's radius does its work on the server — so the
     * player's copy only predicts it.
     */
    /** Wait Target Data's class — its {@code Class} parameter, which the node picks. */
    private static final String TARGET_CLASS = "targetClass";

    /** One of the picked target actor class's spawn parameters, as Wait Target Data draws it. */
    private static String spawned(String parameter) {
        return PinExpansions.pinId(TARGET_CLASS, parameter);
    }

    private static CompoundTag blastGraph(String effectRef, String montageRef, ResourceLocation reticle,
                                          String targetingRef) {
        EsAbilityGraph graph = new EsAbilityGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel activate = addNode(model, EsAbilityGraphNodes.OnActivate.class, new Vector2f(0, 0));
        // the two mouse buttons confirm and cancel for as long as the circle is up
        NodeModel keysOn = addFunction(model, ScriptContext.class, "addMappingContext", new Vector2f(260, 0));
        wire(model, activate, "next", keysOn, "trigger");
        setInputConstant(keysOn, "mappingContext", targetingRef);

        NodeModel aimFrom = addFunction(model, ESObject.class, "findObject", new Vector2f(260, 300));
        setInputConstant(aimFrom, "path", AIM_ORIGIN);
        NodeModel start = addFunction(model, AbilitySystemLibrary.class, "makeTargetingLocation", new Vector2f(520, 300));
        setInputConstant(start, "locationType", TargetingLocation.Kind.OBJECT);
        wire(model, aimFrom, MemberNodes.RESULT, start, "sourceObject");

        NodeModel aim = addFunction(model, WaitTargetDataTask.class, "waitTargetData", new Vector2f(780, 0));
        setOption(aim, TARGET_CLASS, TargetActorClasses.GROUND_TRACE.toString());
        setInputConstant(aim, "confirmationType", WaitTargetDataTask.ConfirmationType.USER_CONFIRMED);
        setInputConstant(aim, spawned("maxRange"), BLAST_RANGE);
        setInputConstant(aim, spawned("collisionRadius"), BLAST_FOOTPRINT);
        setInputConstant(aim, spawned("reticleClass"), reticle.toString());
        setInputConstant(aim, spawned("reticleAoeScale"), new Vector3f(BLAST_RADIUS, BLAST_RADIUS, BLAST_RADIUS));
        wire(model, keysOn, "next", aim, "trigger");
        wire(model, start, MemberNodes.RESULT, aim, spawned("startLocation"));

        // put down: the blast is paid for
        NodeModel commit = addFunction(model, AbilityActivation.class, "commitAbility",new Vector2f(1360, -200));
        wire(model, aim, "validData", commit, "trigger");
        NodeModel paid = addNode(model, BranchNode.class, new Vector2f(1620, -200));
        wire(model, commit, "next", paid, "in");
        wire(model, commit, MemberNodes.RESULT, paid, "cond");

        NodeModel play = InputExample.playMontageAndWait(model, montageRef, 1880, -200);
        wire(model, paid, "trueExec", play, "trigger");

        // ⚠️ Round where it was put down, not round the body: the point the player's copy sent, read off the data
        NodeModel landed = addFunction(model, AbilitySystemLibrary.class, "getTargetDataEndPoint", new Vector2f(1880, 200));
        wire(model, aim, "data", landed, "targetData");
        NodeModel centre = addFunction(model, AbilitySystemLibrary.class, "makeTargetingLocation", new Vector2f(2140, 200));
        wire(model, landed, MemberNodes.RESULT, centre, "literalPosition");
        // everyone but the one casting it — Unreal's radius counts its caster unless told not to
        NodeModel notSelf = addFunction(model, AbilitySystemLibrary.class, "makeFilterHandle", new Vector2f(2140, 480));
        setInputConstant(notSelf, "selfFilter", TargetDataFilter.Self.NO_SELF);
        NodeModel around = addFunction(model, WaitTargetDataTask.class, "waitTargetData", new Vector2f(2400, -200));
        setOption(around, TARGET_CLASS, TargetActorClasses.RADIUS.toString());
        setInputConstant(around, "confirmationType", WaitTargetDataTask.ConfirmationType.INSTANT);
        setInputConstant(around, spawned("radius"), BLAST_RADIUS);
        wire(model, play, "onBlendedIn", around, "trigger");
        wire(model, centre, MemberNodes.RESULT, around, spawned("startLocation"));
        wire(model, notSelf, MemberNodes.RESULT, around, spawned("filter"));

        NodeModel apply = addFunction(model, AbilityActivation.class, "applyGameplayEffectToTarget",
                new Vector2f(2720, -200));
        setInputConstant(apply, "gameplayEffectClass", effectRef);
        wire(model, around, "validData", apply, "trigger");
        wire(model, around, "data", apply, "targetData");

        NodeModel end = addFunction(model, AbilityActivation.class, "endAbility",new Vector2f(2400, 100));
        wire(model, play, "onCompleted", end, "trigger");
        wire(model, play, "onInterrupted", end, "trigger");
        wire(model, paid, "falseExec", end, "trigger");

        // taken away: nothing happens, and the ability says it was cancelled
        NodeModel cancel = addFunction(model, AbilityActivation.class, "cancelAbility",new Vector2f(1100, 150));
        wire(model, aim, "cancelled", cancel, "trigger");

        // ⚠️ The keys go back here and only here, however it ends — an ability cancelled from outside never reaches
        // the pins above, and the stack counts: a second remove would take away a count somebody else holds
        NodeModel ended = addNode(model, EsAbilityGraphNodes.OnEnd.class, new Vector2f(0, 900));
        NodeModel keysBack = addFunction(model, ScriptContext.class, "removeMappingContext", new Vector2f(260, 900));
        wire(model, ended, "next", keysBack, "trigger");
        setInputConstant(keysBack, "mappingContext", targetingRef);
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the reticle: what the circle looks like, and how it answers ----------------------------

    /**
     * <b>The circle the blast shows where it aims</b> — a prefab with {@link WorldReticleComponent} at its root,
     * which is what Unreal's {@code ReticleClass} names: a ring lying on the ground, green (it starts where it can
     * go, as Unreal's reticle starts valid), scaled and coloured by its script.
     */
    static ESObject reticle(String name, String scriptRef, String meshRef, String materialRef) {
        ESObject root = new ESObject(name + "Reticle");
        root.addComponent(new WorldReticleComponent());
        // a hair above the ground, so the ground does not cut it
        ESObject look = new ESObject("Ring");
        look.transform().localPosition(0f, 0.05f, 0f);
        MeshRendererComponent ring = new MeshRendererComponent();
        ring.setMesh(AssetRef.of(meshRef));
        ring.setMaterials(new String[]{materialRef});
        look.addComponent(ring);
        root.addChild(look);
        ScriptComponent script = new ScriptComponent();
        script.setScriptRef(scriptRef);
        root.addComponent(script);
        return root;
    }

    /** The material parameter the reticle's script colours the ring by — the built-in shaders' {@code Tint}. */
    public static final String TINT_PARAMETER = BuiltinShaders.TINT;
    /** The ring's colour where it can go. */
    public static final Vector4f VALID_TINT = new Vector4f(0.35f, 1f, 0.35f, 0.9f);
    /** And where it cannot. */
    public static final Vector4f INVALID_TINT = new Vector4f(1f, 0.3f, 0.3f, 0.9f);
    /** How far in from the rim the ring's solid edge reaches, as a share of its radius. */
    private static final float RING_INNER = 0.85f;
    private static final int RING_SEGMENTS = 48;
    /** The fill inside the rim — mostly see-through, so the ground under the circle still reads. */
    private static final int FILL_ALPHA = 60;

    /**
     * <b>A ring of radius one, lying flat</b>: a solid rim and a faint fill, one submesh, the fill's faintness in
     * its vertex colours — so one {@code Tint} colours both and the rim stays the part that reads.
     */
    static Mesh ringMesh(String name) {
        int n = RING_SEGMENTS;
        // the centre, then per segment: the fill's edge, and the rim's inner and outer edge — the fill and the rim
        // meet at one radius on vertices of their own, so the fill stays faint right up to a solid rim
        int vertices = 1 + n * 3;
        float[] positions = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] uv = new float[vertices * 2];
        byte[] colors = new byte[vertices * 4];
        vertex(positions, normals, uv, colors, 0, 0f, 0f, FILL_ALPHA);
        for (int s = 0; s < n; s++) {
            double angle = 2 * Math.PI * s / n;
            float x = (float) Math.cos(angle);
            float z = (float) Math.sin(angle);
            int first = 1 + s * 3;
            vertex(positions, normals, uv, colors, first, x * RING_INNER, z * RING_INNER, FILL_ALPHA);
            vertex(positions, normals, uv, colors, first + 1, x * RING_INNER, z * RING_INNER, 255);
            vertex(positions, normals, uv, colors, first + 2, x, z, 255);
        }
        int[] indices = new int[n * 9];
        int i = 0;
        for (int s = 0; s < n; s++) {
            int fill = 1 + s * 3;
            int nextFill = 1 + ((s + 1) % n) * 3;
            int[] triangles = {
                    0, nextFill, fill,
                    fill + 1, nextFill + 1, fill + 2,
                    fill + 2, nextFill + 1, nextFill + 2};
            for (int index : triangles) {
                indices[i++] = index;
            }
        }
        SubMesh ring = new SubMesh(0, positions, normals, uv, colors, null, null, indices);
        return new Mesh(name, new String[0], new Matrix4f[0], new SubMesh[]{ring});
    }

    /** One vertex of the ring: flat, facing up, white with the given alpha. */
    private static void vertex(float[] positions, float[] normals, float[] uv, byte[] colors, int v, float x, float z,
                               int alpha) {
        positions[v * 3] = x;
        positions[v * 3 + 2] = z;
        normals[v * 3 + 1] = 1f;
        uv[v * 2] = 0.5f + x * 0.5f;
        uv[v * 2 + 1] = 0.5f + z * 0.5f;
        colors[v * 4] = colors[v * 4 + 1] = colors[v * 4 + 2] = (byte) 255;
        colors[v * 4 + 3] = (byte) alpha;
    }

    /** Unlit, white, see-through, both sides: the colour is the {@code Tint} the script sets. */
    static MaterialData ringMaterial(String name) {
        return new MaterialData(name, BuiltinShaders.UNLIT_ID, java.util.Map.of(), RenderStateOverrides.NONE)
                .withParam(BuiltinShaders.BASE_COLOR, MaterialValue.texture(TextureBinding.WHITE))
                .withParam(BuiltinShaders.TINT, MaterialValue.color(VALID_TINT.x, VALID_TINT.y, VALID_TINT.z, VALID_TINT.w))
                .withBlend(BlendMode.TRANSLUCENT)
                .withTwoSided(true);
    }

    /**
     * The reticle's script — two of the events Unreal's reticle Blueprint implements:
     *
     * <pre>
     *   On Parameters Initialized (AOE scale) → Set Local Scale
     *   On Valid Target Changed (valid)       → Set Color Parameter Value On Materials (Tint, green / red)
     * </pre>
     */
    static CompoundTag reticleScript() {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;

        NodeModel initialized = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addEvent(model,
                WorldReticleComponent.ON_PARAMETERS_INITIALIZED, new Vector2f(0, 0));
        NodeModel size = addFunction(model, ESTransform.class, "setLocalScale", new Vector2f(300, 0));
        wire(model, initialized, "next", size, "trigger");
        wire(model, initialized, "aoeScale", size, "scale");

        NodeModel changed = com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addEvent(model,
                WorldReticleComponent.ON_VALID_TARGET_CHANGED, new Vector2f(0, 300));
        NodeModel which = addNode(model, BranchNode.class, new Vector2f(300, 300));
        wire(model, changed, "next", which, "in");
        wire(model, changed, "valid", which, "cond");
        // the ring is on a child object: the target is it, found by name
        NodeModel ringObject = addFunction(model, ESObject.class, "findObject", new Vector2f(300, 560));
        setInputConstant(ringObject, "path", "Ring");
        // a renderer's Set Color Parameter Value On Materials — a script function of the renderer (doc 47)
        NodeModel green = addFunction(model, MeshRendererBase.class, "setColorParameterValueOnMaterials",
                new Vector2f(600, 200));
        setInputConstant(green, "parameterName", TINT_PARAMETER);
        setInputConstant(green, "parameterValue", HDRColor.fromPremultiplied(new Vector4f(VALID_TINT)));
        wire(model, ringObject, MemberNodes.RESULT, green, "target");
        wire(model, which, "trueExec", green, "trigger");
        NodeModel red = addFunction(model, MeshRendererBase.class, "setColorParameterValueOnMaterials",
                new Vector2f(600, 420));
        setInputConstant(red, "parameterName", TINT_PARAMETER);
        setInputConstant(red, "parameterValue", HDRColor.fromPremultiplied(new Vector4f(INVALID_TINT)));
        wire(model, ringObject, MemberNodes.RESULT, red, "target");
        wire(model, which, "falseExec", red, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }

    // ---- the keys ---------------------------------------------------------------------------

    private static InputContextDef keys(String strike, String cleave, String plague, String blast) {
        InputContextDef context = new InputContextDef();
        context.bind(new InputBinding(KeySpec.raw(STRIKE_KEY), new InputMappingDef(strike)));
        context.bind(new InputBinding(KeySpec.raw(CLEAVE_KEY), new InputMappingDef(cleave)));
        context.bind(new InputBinding(KeySpec.raw(PLAGUE_KEY), new InputMappingDef(plague)));
        context.bind(new InputBinding(KeySpec.raw(BLAST_KEY), new InputMappingDef(blast)));
        return context;
    }

    /**
     * <b>The targeting context</b> the blast adds while it aims: the two mouse buttons, above the character's own —
     * so while it is added they confirm and cancel and do not swing — and nothing of Minecraft's on them either.
     */
    static InputContextDef targetingContext(String confirm, String cancel) {
        InputContextDef context = new InputContextDef().priority(TARGETING_PRIORITY)
                .suppressing(VanillaInteraction.BREAK_BLOCK, VanillaInteraction.ATTACK_ENTITY,
                        VanillaInteraction.SWING_AT_NOTHING, VanillaInteraction.USE_BLOCK,
                        VanillaInteraction.INTERACT_ENTITY, VanillaInteraction.USE_ITEM);
        context.bind(new InputBinding(KeySpec.raw(CONFIRM_KEY), new InputMappingDef(confirm)));
        context.bind(new InputBinding(KeySpec.raw(CANCEL_KEY), new InputMappingDef(cancel)));
        return context;
    }

    /**
     * <b>A key, an ability — activated where the key was pressed</b>, as Unreal's are: the player's copy runs it at
     * once and asks the server to run it too (doc 41 §17.10.2). And the targeting keys: {@code Input Confirm} and
     * {@code Input Cancel}, which whatever is waiting on the player's confirm hears.
     *
     * <p>⚠️ It used to ask the server with an RPC and let the server activate it. That still works — the server
     * hands a player's own ability back to their client — but it is a round trip before anything happens, and
     * nothing is predicted.
     */
    private static CompoundTag script(List<String> actions, List<String> abilities, String confirmAction,
                                      String cancelAction) {
        EsScriptGraph graph = new EsScriptGraph();
        CustomGraphModelImpl model = graph.graphModel;
        for (int i = 0; i < actions.size(); i++) {
            float y = i * 320f;
            NodeModel key = addNode(model, EsInputNodes.InputActionEvent.class, new Vector2f(0, y));
            setOption(key, EsInputNodes.ACTION_OPTION, actions.get(i));
            NodeModel activate = addFunction(model, AbilitySystemComponent.class, "tryActivateAbilityByClass",
                    new Vector2f(360, y));
            setInputConstant(activate, "abilityToActivate", abilities.get(i));
            wire(model, key, "started", activate, "trigger");
        }
        float y = actions.size() * 320f;
        NodeModel confirmKey = addNode(model, EsInputNodes.InputActionEvent.class, new Vector2f(0, y));
        setOption(confirmKey, EsInputNodes.ACTION_OPTION, confirmAction);
        NodeModel confirm = addFunction(model, AbilitySystemComponent.class, "inputConfirm", new Vector2f(360, y));
        wire(model, confirmKey, "started", confirm, "trigger");
        NodeModel cancelKey = addNode(model, EsInputNodes.InputActionEvent.class, new Vector2f(0, y + 320));
        setOption(cancelKey, EsInputNodes.ACTION_OPTION, cancelAction);
        NodeModel cancel = addFunction(model, AbilitySystemComponent.class, "inputCancel", new Vector2f(360, y + 320));
        wire(model, cancelKey, "started", cancel, "trigger");
        return model.serializeNBT(Platform.getFrozenRegistry());
    }
}
