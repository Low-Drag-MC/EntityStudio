package com.lowdragmc.entitystudio.gui.editor.example;

import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset;
import static com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writePrefab;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.ability.AbilitySetDef;
import com.lowdragmc.entitystudio.core.ability.AbilitySettings;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.montage.Montage;
import com.lowdragmc.entitystudio.core.montage.MontageBlend;
import com.lowdragmc.entitystudio.core.montage.MontageSection;
import com.lowdragmc.entitystudio.core.montage.MontageSegment;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.tags.GameplayTag;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendByEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputActionResource;
import com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource;
import com.lowdragmc.entitystudio.gui.editor.resource.MontageResource;
import com.lowdragmc.entitystudio.runtime.ability.AbilityActivation;
import com.lowdragmc.entitystudio.runtime.ability.AbilityGrantComponent;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbilities;
import com.lowdragmc.entitystudio.runtime.ability.GameplayAbility;
import com.lowdragmc.entitystudio.runtime.combat.HitReaction;
import com.lowdragmc.entitystudio.runtime.combat.HitReactionComponent;
import com.lowdragmc.entitystudio.runtime.entity.ESMount;
import com.lowdragmc.entitystudio.runtime.entity.ESMountFlags;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.input.InputActionDef;
import com.lowdragmc.entitystudio.runtime.input.InputBinding;
import com.lowdragmc.entitystudio.runtime.input.InputContextComponent;
import com.lowdragmc.entitystudio.runtime.input.InputContextDef;
import com.lowdragmc.entitystudio.runtime.input.InputMappingDef;
import com.lowdragmc.entitystudio.runtime.input.InputValueType;
import com.lowdragmc.entitystudio.runtime.input.KeySpec;
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerBlendSpaces;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate;
import com.lowdragmc.entitystudio.runtime.prefab.AnimLayerOverlayComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRef;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PreMount;
import com.lowdragmc.entitystudio.runtime.tags.EsGameplayTags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector2f;

/**
 * A weapon worn beside the built-in player, changing it without replacing it (doc 76): one prefab, four components
 * and no model.
 *
 * <ul>
 *   <li>an Anim Layer Overlay: a blueprint implementing the built-in player's layer interface, filling three of its
 *       layers — standing ({@code Idle}) and moving ({@code Move}) in a crouched guard, and the main hand's grip with
 *       the arm drawn back. The rest of the interface's layers it leaves empty, so they stay the player's own. Its
 *       Event Graph reads what it needs off the player's blueprint with Get Main Variable;
 *   <li>an Ability Grant: two abilities, each answering to an input tag, each playing a montage — one on the
 *       upper-body slot, one on the full-body slot;
 *   <li>an Input Context binding two keys to the two input tags;
 *   <li>a Hit Reaction with two of its cells filled: a blow from in front throws the whole body back, and staggered
 *       it is sent spinning. The cells left empty stay the player's own.
 * </ul>
 *
 * <p>Everything here is the player's own animation, put to other uses: the example is about the joins, not the moves.
 * The abilities are registered from Java ({@link #register}): what they do is play a montage, a line each. Its
 * Pre-mounts put the built-in player on before it, so Play in the editor tries it held, on {@link #MOUNT}.
 */
public final class ComposableWeaponExample {

    /** The mount a held weapon goes on: one at a time, a second replacing the first. */
    public static final String MOUNT = "mainhand";

    public static final String THRUST_KEY = "key.keyboard.r";
    public static final String SPIN_KEY = "key.keyboard.z";

    private static final String NS = "esexample:";
    public static final String THRUST_ABILITY = NS + "weapon_thrust";
    public static final String SPIN_ABILITY = NS + "weapon_spin";
    public static final GameplayTag THRUST_INPUT = GameplayTag.of("input.esexample.weapon_thrust");
    public static final GameplayTag SPIN_INPUT = GameplayTag.of("input.esexample.weapon_spin");
    static final int SPIN_LAPS = 6;

    private static final String LEFT_HANDED = VanillaPlayerAnimUpdate.LEFT_HANDED;
    private static final String SPEED = VanillaPlayerAnimUpdate.SPEED;
    private static final String DIRECTION = VanillaPlayerAnimUpdate.DIRECTION;

    public record Built(ResourceLocation prefab, String stance, String thrust, String spin, String keys) {}

    private ComposableWeaponExample() {}

    /** An ability that plays one montage, through the body's ability system, on the body's blueprint. */
    private record Plays(String montage) implements GameplayAbility {
        @Override
        public void onActivate(AbilityActivation run) {
            if (run.system().playMontage(run, montage, 1f, "", 0f) < 0f) {
                run.end(true);
                return;
            }
            // nothing to wait for: the montage plays on by itself, and a second press may start it again
            run.end(false);
        }
    }

    /** The two abilities, each playing the montage it is given the reference of. */
    public static void register(String thrustMontage, String spinMontage) {
        GameplayAbilities.register(THRUST_ABILITY, AbilitySettings.NONE, () -> new Plays(thrustMontage));
        GameplayAbilities.register(SPIN_ABILITY, AbilitySettings.NONE, () -> new Plays(spinMontage));
    }

    /** @param name the prefab's name; every asset is named after it */
    public static Built install(String name) {
        String thrust = writeAsset(
                MontageResource.INSTANCE,
                name + "Thrust",
                montage(
                        name + "Thrust",
                        PlayerAnimLayers.SLOT_UPPER_BODY,
                        PlayerModelAssets.clipRef("trident_throw_right"),
                        1));
        // the riptide turn is a quarter of a second, shorter than the montage's fades: played once it is a twitch
        String spin = writeAsset(
                MontageResource.INSTANCE,
                name + "Spin",
                montage(
                        name + "Spin",
                        PlayerAnimLayers.SLOT_FULL_BODY,
                        PlayerModelAssets.clipRef("riptide"),
                        SPIN_LAPS));
        register(thrust, spin);
        String stance = writeAsset(
                AnimationBlueprintResource.INSTANCE,
                name + "Stance",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(stance()));
        String thrustAction = writeAsset(InputActionResource.INSTANCE, name + "Thrust", button(THRUST_INPUT));
        String spinAction = writeAsset(InputActionResource.INSTANCE, name + "Spin", button(SPIN_INPUT));
        InputContextDef context = new InputContextDef();
        context.bind(new InputBinding(KeySpec.raw(THRUST_KEY), new InputMappingDef(thrustAction)));
        context.bind(new InputBinding(KeySpec.raw(SPIN_KEY), new InputMappingDef(spinAction)));
        String keys = writeAsset(InputContextResource.INSTANCE, name + "Keys", context);

        ESObject root = new ESObject(name);
        root.addComponent(new AnimLayerOverlayComponent()).setBlueprintRef(stance);
        root.addComponent(new AbilityGrantComponent())
                .setAbilityEntries(List.of(
                        new AbilitySetDef.Entry(THRUST_ABILITY, THRUST_INPUT),
                        new AbilitySetDef.Entry(SPIN_ABILITY, SPIN_INPUT)));
        InputContextComponent controls = new InputContextComponent();
        controls.setContextRef(keys);
        root.addComponent(controls);
        root.addComponent(hitReactions(name));
        // simulated in the editor, it is held by the built-in player, as it is worn in the game
        root.setPreMounts(List.of(new PreMount(ESMount.BODY, PlayerPrefab.ID_STRING, ESMountFlags.SKIN)));
        root.setPreMountedAs(MOUNT);
        return new Built(writePrefab(name, root), stance, thrust, spin, keys);
    }

    /** What the body does otherwise when it is hit with this in hand. */
    private static HitReactionComponent hitReactions(String name) {
        // in a group of its own: a flinch in the group of the attacks would end the one it lands in
        String recoil = writeAsset(
                MontageResource.INSTANCE,
                name + "Recoil",
                montage(
                        name + "Recoil",
                        PlayerAnimLayers.SLOT_HIT_REACTION,
                        PlayerAnimLayers.SLOT_FULL_BODY,
                        PlayerModelAssets.clipRef("stagger_hold"),
                        0.25f,
                        1,
                        new MontageSection(Montage.DEFAULT_SECTION, 0f)));
        String turn = PlayerModelAssets.clipRef("riptide");
        // a section that goes on to itself: held for as long as the body is staggered
        String spinning = writeAsset(
                MontageResource.INSTANCE,
                name + "Spinning",
                montage(
                        name + "Spinning",
                        Montage.DEFAULT_GROUP,
                        PlayerAnimLayers.SLOT_FULL_BODY,
                        turn,
                        SourceClips.durationOf(turn),
                        SPIN_LAPS,
                        new MontageSection("Held", 0f, "Held")));
        HitReactionComponent hit = new HitReactionComponent();
        hit.setFlinch(HitReactionComponent.Side.FRONT, AssetRef.of(recoil));
        hit.setReactions(List.of(new HitReaction(EsGameplayTags.STATE_CC_STAGGERED, AssetRef.of(spinning), false)));
        return hit;
    }

    /**
     * The overlay. Its own three variables are the player blueprint's, copied each update by its Event Graph: the
     * layers' bodies read their own blueprint's variables, as any graph does.
     */
    public static AnimationBlueprint stance() {
        AnimationBlueprint blueprint = new AnimationBlueprint();
        blueprint.setPreviewSubject(PreviewSubject.prefab(PlayerPrefab.ID_STRING));
        blueprint.setTargetSkeleton(PlayerModelAssets.SKELETON);
        blueprint.setPreviewMainBlueprint(PlayerModelAssets.BLUEPRINT);
        blueprint.setLayerInterfaces(List.of(PlayerAnimLayers.INTERFACE_ID));
        declare(blueprint, LEFT_HANDED, VarType.BOOL);
        declare(blueprint, SPEED, VarType.FLOAT);
        declare(blueprint, DIRECTION, VarType.FLOAT);
        copyFromMain(blueprint, List.of(LEFT_HANDED, SPEED, DIRECTION));

        CustomGraphModelImpl idle = blueprint.layer(PlayerAnimLayers.IDLE).graph().graphModel;
        output(idle, clip(idle, "sneak_idle", -300f));

        CustomGraphModelImpl move = blueprint.layer(PlayerAnimLayers.MOVE).graph().graphModel;
        NodeModel walk = addNode(move, BlendSpacePlayerEditorNode.class, new Vector2f(-300f, 0f));
        setOption(walk, "blendSpace", PlayerBlendSpaces.ref(PlayerBlendSpaces.SNEAK));
        wire(move, read(move, SPEED, -600f, -40f), "out", walk, "x");
        wire(move, read(move, DIRECTION, -600f, 40f), "out", walk, "y");
        output(move, walk);

        // the grip is called for whichever arm the main hand is, and only that arm of it is used: so both arms' poses,
        // picked by the player's handedness
        CustomGraphModelImpl grip =
                blueprint.layer(PlayerAnimLayers.MAIN_HAND_HOLD).graph().graphModel;
        NodeModel which = addNode(grip, BlendByEditorNodes.ByBool.class, new Vector2f(-250f, 0f));
        for (String blendTime : BlendByEditorNodes.ByBool.BLEND_TIMES) {
            setOption(which, blendTime, 0f);
        }
        wire(grip, clip(grip, "trident_aim_left", -550f), "pose", which, "true");
        NodeModel right = clip(grip, "trident_aim_right", -550f);
        right.setPosition(new Vector2f(-550f, 160f));
        wire(grip, right, "pose", which, "false");
        NodeModel leftHanded = addNode(grip, GetVariableEditorNodes.GetBool.class, new Vector2f(-550f, 320f));
        setOption(leftHanded, "var", LEFT_HANDED);
        wire(grip, leftHanded, "out", which, "active");
        output(grip, which);
        return blueprint;
    }

    private static void declare(AnimationBlueprint blueprint, String name, VarType type) {
        var variable = blueprint.addVariable(type);
        blueprint.renameVariable(variable, name);
    }

    /** Entry → Set each variable ← Get Main Variable of the same name, off the built-in player's blueprint. */
    private static void copyFromMain(AnimationBlueprint blueprint, List<String> names) {
        CustomGraphModelImpl event = blueprint.eventGraph().graphModel;
        NodeModel last = require(event, EsEventNodes.Entry.class);
        float x = 300f;
        for (String name : names) {
            NodeModel get = addNode(event, EsEventNodes.GetMainVariable.class, new Vector2f(x, 220f));
            setOption(get, EsEventNodes.GetMainVariable.BLUEPRINT_OPTION, PlayerModelAssets.BLUEPRINT);
            setOption(get, EsEventNodes.GetMainVariable.VARIABLE_OPTION, name);
            NodeModel set = addNode(event, EsEventNodes.SetVariable.class, new Vector2f(x, 0f));
            setOption(set, "var", name);
            wire(event, last, "next", set, "trigger");
            wire(event, get, "out", set, "value");
            last = set;
            x += 300f;
        }
    }

    private static NodeModel clip(CustomGraphModelImpl model, String name, float x) {
        NodeModel player = addNode(model, SequencePlayerEditorNode.class, new Vector2f(x, 0f));
        setOption(player, "clip", PlayerModelAssets.clipRef(name));
        setOption(player, "loop", SequencePlayerEditorNode.LOOP_FORCED);
        return player;
    }

    private static NodeModel read(CustomGraphModelImpl model, String variable, float x, float y) {
        NodeModel get = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(x, y));
        setOption(get, "var", variable);
        return get;
    }

    private static void output(CustomGraphModelImpl model, NodeModel pose) {
        wire(model, pose, "pose", require(model, OutputPoseEditorNode.class), "result");
    }

    private static Montage montage(String name, String slot, String clipRef, int laps) {
        return montage(
                name,
                Montage.DEFAULT_GROUP,
                slot,
                clipRef,
                SourceClips.durationOf(clipRef),
                laps,
                new MontageSection(Montage.DEFAULT_SECTION, 0f));
    }

    private static Montage montage(
            String name, String group, String slot, String clipRef, float seconds, int laps, MontageSection section) {
        return new Montage(
                name,
                group,
                List.of(new MontageSlotTrack(slot, List.of(new MontageSegment(clipRef, 0f, 0f, seconds, 1f, laps)))),
                List.of(section),
                new MontageBlend(0.15f, AlphaBlendOption.LINEAR, ""),
                new MontageBlend(0.25f, AlphaBlendOption.CUBIC, ""),
                -1f,
                true,
                "",
                0,
                new NotifyEvent[0]);
    }

    /** A button that presses {@code inputTag}; which ability a press starts is the grant's, which answers to it. */
    private static InputActionDef button(GameplayTag inputTag) {
        return new InputActionDef().valueType(InputValueType.BOOL).inputTags(inputTag);
    }
}
