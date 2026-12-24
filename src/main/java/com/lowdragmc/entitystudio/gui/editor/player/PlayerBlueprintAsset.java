package com.lowdragmc.entitystudio.gui.editor.player;

import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.addNode;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.require;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setInputConstant;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.setOption;
import static com.lowdragmc.entitystudio.runtime.script.GraphAuthoring.wire;

import com.lowdragmc.entitystudio.core.animgraph.BlendListChildUpdateMode;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.BranchFilters;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpLayer;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendByEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.CachedPoseEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.InertialBlendEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayerInputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ModifyBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.runtime.player.PlayerAnimLayers;
import com.lowdragmc.entitystudio.runtime.player.PlayerBlendSpaces;
import com.lowdragmc.entitystudio.runtime.player.PlayerModelAssets;
import com.lowdragmc.entitystudio.runtime.player.PlayerPrefab;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate.ArmAction;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate.BaseState;
import com.lowdragmc.entitystudio.runtime.player.VanillaPlayerAnimUpdate.UpperAction;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The built-in player's Animation Blueprint, {@value PlayerModelAssets#BLUEPRINT}: an ordinary blueprint asset built in
 * code and listed in the editor's registered folder ({@link PlayerBuiltins}); a copy of it is the start of an author's
 * own.
 *
 * <p>Its variables are written by the Java update {@value VanillaPlayerAnimUpdate#ID_STRING} from what vanilla says the
 * player is doing; its Event Graph is left empty. The Anim Graph, back to front:
 *
 * <ol>
 *   <li>The body: a Blend Poses by Int over {@link BaseState}, each a clip or a blend space; standing, moving,
 *       sneaking, jumping, turning on the spot and riding each through its own layer ({@link PlayerAnimLayers}).
 *   <li>The montage slot {@value #SLOT}.
 *   <li>The hands: a Layered Blend per Bone with three layers (upper body from the spine, right arm, left arm), each a
 *       Blend Poses by Int over {@link UpperAction} or {@link ArmAction}, faded by its weight; an arm holding something
 *       through the main or the off hand's grip layer.
 *   <li>An arm using an item vanilla draws by its own arm pose, set to that pose against the body.
 *   <li>The upper body's layer, then the montage slot {@value PlayerAnimLayers#SLOT_UPPER_BODY}, both taken from the
 *       spine up.
 *   <li>The body tipped with the view, then the head turned after it, pitch before yaw.
 *   <li>The montage slot {@value PlayerAnimLayers#SLOT_FULL_BODY}, then {@value PlayerAnimLayers#SLOT_HIT_REACTION} for
 *       what is added to it.
 *   <li>The cape's bone moved off a chestplate as vanilla moves its cape (the cape itself is cloth, swung by the
 *       body's motion), and the elytra's wings turned against the chest as vanilla turns them.
 *   <li>The post-process layer.
 *   <li>An Inertialization, where an overlay switching in or out fades if its layers set fade times; this blueprint's
 *       own layers set none, so without such an overlay it passes the pose through.
 *   <li>The whole body faced as the Java update draws it.
 * </ol>
 *
 * <p>Built in editor code because a blueprint's graphs are editor models, which the runtime may not build; built on the
 * client from this class rather than stored, so it cannot fall out of step with the node set. A server runs no pose
 * graph and never asks for it.
 */
public final class PlayerBlueprintAsset {

    /** The montage slot between the body and the hands. */
    public static final String SLOT = PlayerAnimLayers.SLOT_DEFAULT;

    /** The pose under the upper-body montage slot, read twice: once as the base, once as what the slot plays over. */
    private static final String BEFORE_UPPER_BODY = "BeforeUpperBody";

    /** Seconds to fade into an arm's or the upper body's pose; a swing comes in at once, as vanilla's does. */
    private static final float ACTION_BLEND = 0.12f;

    private static final float SWING_BLEND = 0.05f;
    /** How fast a step round on the spot plays: the library's takes a second, a player's view is round in half. */
    private static final float TURN_RATE = 1.6f;

    private static final float READ_X = -1500f;
    private static final float PLAYER_X = -1150f;
    private static final float LIST_X = -700f;
    private static final float ROW = 130f;
    /** Spacing of the hands' three lists, side by side under the body. */
    private static final float BAND = 1300f;

    @Nullable
    private static CompoundTag built;

    private PlayerBlueprintAsset() {}

    /** Built once and kept: the library compares identity to tell whether an asset changed under an open editor. */
    public static synchronized CompoundTag tag() {
        if (built == null) {
            built = AnimationBlueprintResource.INSTANCE.serializeBlueprint(build());
        }
        return built;
    }

    public static AnimationBlueprint build() {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSubject(PreviewSubject.prefab(PlayerPrefab.ID_STRING));
        blueprint.setTargetSkeleton(PlayerModelAssets.SKELETON);
        // the body is moved by vanilla; a clip's own travel would fight it
        blueprint.setRootMotionMode(RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY);
        // the update declares every variable it writes, so none are declared here
        blueprint.setJavaUpdates(List.of(VanillaPlayerAnimUpdate.ID_STRING));
        // declared before the graph that calls them: a call site takes its pins from the layer it names
        layers(blueprint);
        anim(main.graphModel);
        note(blueprint.eventGraph().graphModel, new Vector2f(200f, 0f), "es.player.blueprint.note.event");
        return blueprint;
    }

    private static void anim(CustomGraphModelImpl model) {
        NodeModel body = body(model, 0f);
        NodeModel slot = addNode(model, SlotEditorNode.class, new Vector2f(-350f, 0f));
        setOption(slot, "slotName", SLOT);
        wire(model, body, "pose", slot, "source");

        // the hands' three lists side by side: one tall column of fifty-odd players opens too small to read
        float handsY = ROW * (BaseState.values().length + 2);
        NodeModel upper = upper(model, handsY);
        NodeModel right = shifted(model, BAND, () -> arm(model, "right", VanillaPlayerAnimUpdate.RIGHT, handsY));
        NodeModel left = shifted(model, 2 * BAND, () -> arm(model, "left", VanillaPlayerAnimUpdate.LEFT, handsY));

        NodeModel hands = addNode(model, LayeredBlendPerBoneEditorNode.class, new Vector2f(-50f, 0f));
        setOption(hands, "filters", String.join(";", branch("spine"), branch("shoulder_r"), branch("shoulder_l")));
        wire(model, slot, "pose", hands, "base");
        wire(model, upper, "pose", hands, "blend0");
        wire(model, read(model, VanillaPlayerAnimUpdate.UPPER_WEIGHT, -350f, 160f), "out", hands, "weight0");
        wire(model, right, "pose", hands, "blend1");
        wire(model, read(model, VanillaPlayerAnimUpdate.RIGHT_WEIGHT, -350f, 240f), "out", hands, "weight1");
        wire(model, left, "pose", hands, "blend2");
        wire(model, read(model, VanillaPlayerAnimUpdate.LEFT_WEIGHT, -350f, 320f), "out", hands, "weight2");

        // an arm using an item vanilla draws by its own arm pose (shield, trident, horn) is set to that pose against
        // the body, whatever the chest is doing: the item is placed for that pose
        NodeModel rightAimed = faced(
                model,
                hands,
                "upper_arm_r",
                VanillaPlayerAnimUpdate.RIGHT_ARM_AIM,
                VanillaPlayerAnimUpdate.RIGHT_ARM_AIM_WEIGHT,
                250f);
        NodeModel aimed = faced(
                model,
                rightAimed,
                "upper_arm_l",
                VanillaPlayerAnimUpdate.LEFT_ARM_AIM,
                VanillaPlayerAnimUpdate.LEFT_ARM_AIM_WEIGHT,
                550f);
        NodeModel upperBody = upperBody(model, aimed, 850f);
        // the body tips about the hips (the middle of a lying body). The head's pitch and yaw are two nodes: one Modify
        // Bone turns X, Y, Z about the body's axes, which would roll a head turned aside. After the upper-body slot, so
        // a swing still looks where the player looks; before the full-body one, which has the head as well
        NodeModel tilted = turn(model, upperBody, "hips", VanillaPlayerAnimUpdate.BODY_TILT, null, 2050f);
        NodeModel nodding = turn(
                model, tilted, "head", VanillaPlayerAnimUpdate.HEAD_PITCH, VanillaPlayerAnimUpdate.HEAD_WEIGHT, 2350f);
        // a bow drawn or a crossbow shouldered points where the head looks, as vanilla's arms do: the trunk turns by
        // the head's yaw, half at the waist and half at the chest, and the head by what is left. After the pitch, so
        // the head nodded about the body's axes goes round with the chest
        NodeModel waist = turn(model, nodding, "spine", VanillaPlayerAnimUpdate.AIM_YAW, null, 2650f);
        NodeModel chest = turn(model, waist, "chest", VanillaPlayerAnimUpdate.AIM_YAW, null, 2950f);
        NodeModel looking = turn(
                model, chest, "head", VanillaPlayerAnimUpdate.HEAD_YAW, VanillaPlayerAnimUpdate.HEAD_WEIGHT, 3250f);
        NodeModel fullBody = addNode(model, SlotEditorNode.class, new Vector2f(3550f, 0f));
        setOption(fullBody, "slotName", PlayerAnimLayers.SLOT_FULL_BODY);
        wire(model, looking, "pose", fullBody, "source");
        NodeModel hit = addNode(model, SlotEditorNode.class, new Vector2f(3850f, 0f));
        setOption(hit, "slotName", PlayerAnimLayers.SLOT_HIT_REACTION);
        wire(model, fullBody, "pose", hit, "source");
        // the cape is cloth and turns with the body by itself (doc 72 §9): only where it hangs from moves, off a
        // chestplate. These two set their bones against the chest, so they go after a full-body montage, which would
        // otherwise put the cape back on the chestplate and fold the wings
        NodeModel caped = moved(model, hit, "cape", VanillaPlayerAnimUpdate.CAPE_OFFSET, 4150f);
        NodeModel winged = hung(model, caped, "wing_l", VanillaPlayerAnimUpdate.LEFT_WING_TURN, 4450f);
        NodeModel bothWings = hung(model, winged, "wing_r", VanillaPlayerAnimUpdate.RIGHT_WING_TURN, 4750f);
        NodeModel postProcess = call(model, PlayerAnimLayers.POST_PROCESS, bothWings, 5050f, 0f);
        // where an overlay that sets its layers' fade times is faded in and out (doc 92); with none set it passes the
        // pose through. Before the facing, which turns the whole body every frame and must not lag behind
        NodeModel inertialization =
                addNode(model, InertialBlendEditorNodes.Inertialization.class, new Vector2f(5350f, 0f));
        wire(model, postProcess, "pose", inertialization, "source");
        // last, about the feet: every turn above is in the body's own space and goes round with it
        NodeModel facing = turn(model, inertialization, "root", VanillaPlayerAnimUpdate.BODY_TURN, null, 5650f);
        NodeModel output = require(model, OutputPoseEditorNode.class);
        output.setPosition(new Vector2f(5950f, 0f));
        wire(model, facing, "pose", output, "result");

        note(model, new Vector2f(READ_X, -220f), "es.player.blueprint.note.body");
        note(model, new Vector2f(READ_X, handsY - 220f), "es.player.blueprint.note.upper");
        note(model, new Vector2f(READ_X + BAND, handsY - 220f), "es.player.blueprint.note.arms");
    }

    /** Builds a band of nodes where the others are built, then moves what it added {@code dx} to the right. */
    private static NodeModel shifted(CustomGraphModelImpl model, float dx, Supplier<NodeModel> build) {
        Set<Object> before = Collections.newSetFromMap(new IdentityHashMap<>());
        before.addAll(model.getNodeModels());
        NodeModel built = build.get();
        for (var node : model.getNodeModels()) {
            if (!before.contains(node)) {
                node.setPosition(new Vector2f(node.getPosition()).add(dx, 0f));
            }
        }
        return built;
    }

    /**
     * The layers others may implement ({@link PlayerAnimLayers}), declared by implementing their interface, each given
     * the body it had before it was a layer: a state's pose, or what it is given passed on. Called where those were, so
     * with nothing linked the pose is the one this blueprint always made; Self layers compile inline at their call
     * sites, so they cost what the nodes inside them cost.
     */
    private static void layers(AnimationBlueprint blueprint) {
        blueprint.setLayerInterfaces(List.of(PlayerAnimLayers.INTERFACE_ID));
        stateLayer(blueprint, PlayerAnimLayers.IDLE, model -> clip(model, "idle", true, null, 1f, 0f));
        stateLayer(blueprint, PlayerAnimLayers.MOVE, model -> walk(model, PlayerBlendSpaces.LOCOMOTION, true, 0f));
        stateLayer(blueprint, PlayerAnimLayers.SNEAK_IDLE, model -> clip(model, "sneak_idle", true, null, 1f, 0f));
        stateLayer(blueprint, PlayerAnimLayers.SNEAK_MOVE, model -> walk(model, PlayerBlendSpaces.SNEAK, true, 0f));
        stateLayer(blueprint, PlayerAnimLayers.JUMP_START, model -> clip(model, "jump_start", false, null, 1f, 0f));
        stateLayer(blueprint, PlayerAnimLayers.JUMP_AIR, model -> clip(model, "jump_air", true, null, 1f, 0f));
        stateLayer(blueprint, PlayerAnimLayers.JUMP_LAND, model -> clip(model, "jump_land", false, null, 1.4f, 0f));
        stateLayer(blueprint, PlayerAnimLayers.TURN, model -> turning(model, PlayerBlendSpaces.TURN, 0f));
        stateLayer(blueprint, PlayerAnimLayers.SNEAK_TURN, model -> turning(model, PlayerBlendSpaces.SNEAK_TURN, 0f));
        stateLayer(blueprint, PlayerAnimLayers.RIDE, model -> clip(model, "ride", true, null, 1f, 0f));
        for (String name : PlayerAnimLayers.ALL) {
            if (PlayerAnimLayers.takesInPose(name)) {
                stateLayer(blueprint, name, model -> require(model, LayerInputPoseEditorNode.class));
            }
        }
    }

    private static void stateLayer(
            AnimationBlueprint blueprint, String name, Function<CustomGraphModelImpl, NodeModel> pose) {
        AbpLayer layer = blueprint.layer(name);
        if (layer == null) {
            throw new IllegalStateException("the player's layer interface did not declare " + name);
        }
        CustomGraphModelImpl model = layer.graph().graphModel;
        wire(model, pose.apply(model), "pose", require(model, OutputPoseEditorNode.class), "result");
    }

    private static NodeModel call(
            CustomGraphModelImpl model, String layer, @Nullable NodeModel input, float x, float y) {
        NodeModel call = addNode(model, LinkedAnimLayerEditorNode.class, new Vector2f(x, y));
        setOption(call, LinkedAnimLayerEditorNode.OPTION_LAYER, layer);
        if (input != null) {
            wire(model, input, "pose", call, "in0");
        }
        return call;
    }

    /**
     * The upper body: the upper-body layer, then the upper-body montage slot over it, taken from the spine up over the
     * pose so far, so neither can move the hips or the legs. The pose is cached because it is read twice, as the base
     * and as the layer's input.
     */
    private static NodeModel upperBody(CustomGraphModelImpl model, NodeModel input, float x) {
        NodeModel save = addNode(model, CachedPoseEditorNodes.Save.class, new Vector2f(x, 0f));
        setOption(save, "name", BEFORE_UPPER_BODY);
        wire(model, input, "pose", save, "pose");
        NodeModel base = addNode(model, CachedPoseEditorNodes.Use.class, new Vector2f(x + 250f, -120f));
        setOption(base, "name", BEFORE_UPPER_BODY);
        NodeModel under = addNode(model, CachedPoseEditorNodes.Use.class, new Vector2f(x + 250f, 120f));
        setOption(under, "name", BEFORE_UPPER_BODY);
        NodeModel layer = call(model, PlayerAnimLayers.UPPER_BODY_POSE, under, x + 500f, 120f);
        NodeModel slot = addNode(model, SlotEditorNode.class, new Vector2f(x + 750f, 120f));
        setOption(slot, "slotName", PlayerAnimLayers.SLOT_UPPER_BODY);
        wire(model, layer, "pose", slot, "source");
        NodeModel blend = addNode(model, LayeredBlendPerBoneEditorNode.class, new Vector2f(x + 1000f, 0f));
        setOption(blend, "filters", branch("spine"));
        wire(model, base, "pose", blend, "base");
        wire(model, slot, "pose", blend, "blend0");
        setInputConstant(blend, "weight0", 1f);
        return blend;
    }

    /**
     * An arm holding what it holds: its hold clip, through the main hand's grip layer or the off hand's, whichever hand
     * this arm is. A clip per call: a pose output read by two inputs would be advanced twice a frame.
     */
    private static NodeModel hold(CustomGraphModelImpl model, String side, float y) {
        NodeModel main = call(
                model,
                PlayerAnimLayers.MAIN_HAND_HOLD,
                clip(model, "hold_" + side, true, null, 1f, y - 60f),
                PLAYER_X + 260f,
                y - 60f);
        NodeModel off = call(
                model,
                PlayerAnimLayers.OFF_HAND_HOLD,
                clip(model, "hold_" + side, true, null, 1f, y + 60f),
                PLAYER_X + 260f,
                y + 60f);
        NodeModel which = addNode(model, BlendByEditorNodes.ByBool.class, new Vector2f(PLAYER_X + 520f, y));
        for (String blendTime : BlendByEditorNodes.ByBool.BLEND_TIMES) {
            setOption(which, blendTime, 0f);
        }
        // "true" is a left-handed player: the right arm is then the off hand
        boolean right = side.equals("right");
        wire(model, right ? off : main, "pose", which, "true");
        wire(model, right ? main : off, "pose", which, "false");
        wire(
                model,
                readBool(model, VanillaPlayerAnimUpdate.LEFT_HANDED, PLAYER_X + 260f, y + 160f),
                "out",
                which,
                "active");
        return which;
    }

    private static NodeModel body(CustomGraphModelImpl model, float top) {
        List<NodeModel> poses = new ArrayList<>();
        List<Float> blends = new ArrayList<>();
        for (BaseState state : BaseState.values()) {
            float y = top + ROW * state.ordinal();
            poses.add(
                    switch (state) {
                        case STAND -> call(model, PlayerAnimLayers.IDLE, null, PLAYER_X, y);
                        case LOCOMOTION -> call(model, PlayerAnimLayers.MOVE, null, PLAYER_X, y);
                        case SNEAK_STAND -> call(model, PlayerAnimLayers.SNEAK_IDLE, null, PLAYER_X, y);
                        case SNEAK -> call(model, PlayerAnimLayers.SNEAK_MOVE, null, PLAYER_X, y);
                        case CRAWL -> walk(model, PlayerBlendSpaces.CRAWL, true, y);
                        case FLY -> walk(model, PlayerBlendSpaces.FLY, false, y);
                        case JUMP_START -> call(model, PlayerAnimLayers.JUMP_START, null, PLAYER_X, y);
                        case JUMP_AIR -> call(model, PlayerAnimLayers.JUMP_AIR, null, PLAYER_X, y);
                        case JUMP_LAND -> call(model, PlayerAnimLayers.JUMP_LAND, null, PLAYER_X, y);
                        case SWIM_IDLE -> clip(model, "swim_idle", true, null, 1f, y);
                        case SWIM -> clip(model, "swim_forward", true, VanillaPlayerAnimUpdate.RATE, 1f, y);
                        case CLIMB_UP -> clip(model, "climb_up", true, VanillaPlayerAnimUpdate.RATE, 1f, y);
                        case CLIMB_DOWN -> clip(model, "climb_down", true, VanillaPlayerAnimUpdate.RATE, 1f, y);
                        case CLIMB_IDLE -> clip(model, "climb_idle", true, null, 1f, y);
                        case GLIDE -> clip(model, "glide", true, null, 1f, y);
                        case RIPTIDE -> clip(model, "riptide", true, null, 1f, y);
                        case RIDE -> call(model, PlayerAnimLayers.RIDE, null, PLAYER_X, y);
                        case ROW -> clip(model, "row", true, VanillaPlayerAnimUpdate.RATE, 1f, y);
                        case SLEEP -> clip(model, "sleep", true, null, 1f, y);
                        case DEATH -> clip(model, "death", false, null, 1f, y);
                        case DEATH_FORWARD -> clip(model, "death_forward", false, null, 1f, y);
                        case TURN -> call(model, PlayerAnimLayers.TURN, null, PLAYER_X, y);
                        case SNEAK_TURN -> call(model, PlayerAnimLayers.SNEAK_TURN, null, PLAYER_X, y);
                    });
            blends.add(
                    switch (state) {
                        // standing and moving fade across; the list starts a state's pose again as it comes in, so
                        // the moving blend space sets off from the start of its stride (PlayerBlendSpaces)
                        case STAND, LOCOMOTION, SNEAK_STAND, SNEAK, JUMP_AIR, CLIMB_IDLE, RIDE, ROW -> 0.2f;
                        case CLIMB_UP, CLIMB_DOWN, DEATH, DEATH_FORWARD -> 0.15f;
                        case JUMP_START -> 0.08f;
                        case JUMP_LAND -> 0.06f;
                        case SWIM_IDLE, SWIM, FLY -> 0.3f;
                        case CRAWL, GLIDE -> 0.25f;
                        case RIPTIDE, SLEEP -> 0.1f;
                        // a step sets off from the pose the body stands in
                        case TURN, SNEAK_TURN -> 0.1f;
                    });
        }
        return list(model, poses, blends, VanillaPlayerAnimUpdate.BASE, top);
    }

    private static NodeModel upper(CustomGraphModelImpl model, float top) {
        List<NodeModel> poses = new ArrayList<>();
        List<Float> blends = new ArrayList<>();
        for (UpperAction action : UpperAction.values()) {
            float y = top + ROW * action.ordinal();
            poses.add(
                    switch (action) {
                        case BOW_AIM_RIGHT -> aim(model, PlayerBlendSpaces.BOW_RIGHT, y);
                        case BOW_AIM_LEFT -> aim(model, PlayerBlendSpaces.BOW_LEFT, y);
                        // the shot's clips are longer than the game shows it, so the space looping them never
                        // shows the string let go twice
                        case BOW_SHOOT_RIGHT -> aim(model, PlayerBlendSpaces.BOW_SHOT_RIGHT, y);
                        case BOW_SHOOT_LEFT -> aim(model, PlayerBlendSpaces.BOW_SHOT_LEFT, y);
                        case CROSSBOW_CHARGE_RIGHT ->
                            clip(model, "crossbow_charge_right", false, VanillaPlayerAnimUpdate.ACTION_RATE, 1f, y);
                        case CROSSBOW_CHARGE_LEFT ->
                            clip(model, "crossbow_charge_left", false, VanillaPlayerAnimUpdate.ACTION_RATE, 1f, y);
                        case CROSSBOW_HOLD_RIGHT -> aim(model, PlayerBlendSpaces.CROSSBOW_RIGHT, y);
                        case CROSSBOW_HOLD_LEFT -> aim(model, PlayerBlendSpaces.CROSSBOW_LEFT, y);
                        case THROW_RIGHT -> clip(model, "trident_throw_right", false, null, 1f, y);
                        case THROW_LEFT -> clip(model, "trident_throw_left", false, null, 1f, y);
                    });
            blends.add(ACTION_BLEND);
        }
        return list(model, poses, blends, VanillaPlayerAnimUpdate.UPPER, top);
    }

    private static NodeModel arm(CustomGraphModelImpl model, String side, String variable, float top) {
        List<NodeModel> poses = new ArrayList<>();
        List<Float> blends = new ArrayList<>();
        for (ArmAction action : ArmAction.values()) {
            float y = top + ROW * action.ordinal();
            String clip =
                    switch (action) {
                        case HOLD -> "hold";
                        case SWING -> "swing";
                        case EAT -> "eat";
                        case DRINK -> "drink";
                        case BLOCK -> "shield_block";
                        case SPYGLASS -> "spyglass";
                        case HORN -> "horn";
                        case BRUSH -> "brush";
                        case SPEAR -> "trident_aim";
                        case FISHING -> "fish_idle";
                        case CAST -> "fish_cast";
                        case REEL -> "fish_reel";
                    };
            boolean once = action == ArmAction.CAST || action == ArmAction.REEL;
            String rate = action == ArmAction.SWING ? VanillaPlayerAnimUpdate.ACTION_RATE : null;
            poses.add(
                    action == ArmAction.HOLD
                            ? hold(model, side, y)
                            : clip(model, clip + "_" + side, !once, rate, 1f, y));
            blends.add(action == ArmAction.SWING ? SWING_BLEND : ACTION_BLEND);
        }
        return list(model, poses, blends, variable, top);
    }

    /** Restarts a pose whenever it comes back, so a one-shot (a landing, a shot) plays from its start each time. */
    private static NodeModel list(
            CustomGraphModelImpl model, List<NodeModel> poses, List<Float> blends, String index, float top) {
        float middle = top + ROW * (poses.size() - 1) / 2f;
        NodeModel list = addNode(model, BlendByEditorNodes.ByInt.class, new Vector2f(LIST_X, middle));
        setOption(list, "count", poses.size());
        setOption(list, "childUpdateMode", BlendListChildUpdateMode.ResetChildOnActivate.name());
        for (int i = 0; i < poses.size(); i++) {
            setOption(list, BlendByEditorNodes.ByInt.blendTimeId(i), blends.get(i));
            wire(model, poses.get(i), "pose", list, "pose" + i);
        }
        wire(model, read(model, index, LIST_X - 250f, top + ROW * poses.size()), "out", list, "index");
        return list;
    }

    private static NodeModel clip(
            CustomGraphModelImpl model, String name, boolean loop, @Nullable String rate, float fixedRate, float y) {
        NodeModel player = addNode(model, SequencePlayerEditorNode.class, new Vector2f(PLAYER_X, y));
        setOption(player, "clip", PlayerModelAssets.clipRef(name));
        // stated, not left to the clip: a take-off that loops never lands
        setOption(player, "loop", loop ? SequencePlayerEditorNode.LOOP_FORCED : "Once");
        if (rate != null) {
            wire(model, read(model, rate, READ_X, y), "out", player, "playRate");
        } else if (fixedRate != 1f) {
            setInputConstant(player, "playRate", fixedRate);
        }
        return player;
    }

    private static NodeModel walk(CustomGraphModelImpl model, String space, boolean rated, float y) {
        NodeModel player = space(model, space, y);
        wire(model, read(model, VanillaPlayerAnimUpdate.SPEED, READ_X, y - 40f), "out", player, "x");
        wire(model, read(model, VanillaPlayerAnimUpdate.DIRECTION, READ_X, y + 20f), "out", player, "y");
        if (rated) {
            wire(model, read(model, VanillaPlayerAnimUpdate.RATE, READ_X, y + 80f), "out", player, "playRate");
        }
        return player;
    }

    /** A step round on the spot. The update turns the body by the curves this plays, so the pace is this node's. */
    private static NodeModel turning(CustomGraphModelImpl model, String space, float y) {
        NodeModel player = space(model, space, y);
        wire(model, read(model, VanillaPlayerAnimUpdate.TURN_ANGLE, READ_X, y), "out", player, "x");
        setInputConstant(player, "playRate", TURN_RATE);
        return player;
    }

    private static NodeModel aim(CustomGraphModelImpl model, String space, float y) {
        NodeModel player = space(model, space, y);
        wire(model, read(model, VanillaPlayerAnimUpdate.AIM_PITCH, READ_X, y), "out", player, "x");
        return player;
    }

    private static NodeModel space(CustomGraphModelImpl model, String space, float y) {
        NodeModel player = addNode(model, BlendSpacePlayerEditorNode.class, new Vector2f(PLAYER_X, y));
        setOption(player, "blendSpace", PlayerBlendSpaces.ref(space));
        return player;
    }

    /** Additive, in the body's space; {@code angles} names a vector variable in degrees. */
    private static NodeModel turn(
            CustomGraphModelImpl model, NodeModel input, String bone, String angles, @Nullable String alpha, float x) {
        return modify(model, input, bone, "Additive", angles, alpha, x);
    }

    /** Replaces the bone's rotation in the body's space, whatever its parents do. */
    private static NodeModel faced(
            CustomGraphModelImpl model, NodeModel input, String bone, String angles, String alpha, float x) {
        return modify(model, input, bone, "Replace", angles, alpha, x);
    }

    /** Replaces the bone's rotation against its parent by {@code angles}; where it is is left as it is. */
    private static NodeModel hung(CustomGraphModelImpl model, NodeModel input, String bone, String angles, float x) {
        return modify(model, input, bone, "Replace", "ParentBoneSpace", angles, null, x);
    }

    /** A Modify Bone that only moves {@code bone} by {@code offset} against its parent; its turn is left as it is. */
    private static NodeModel moved(CustomGraphModelImpl model, NodeModel input, String bone, String offset, float x) {
        NodeModel modify = addNode(model, ModifyBoneEditorNode.class, new Vector2f(x, 0f));
        setOption(modify, "bone", BoneName.of(bone));
        setOption(modify, "translationMode", "Additive");
        setOption(modify, "translationSpace", "ParentBoneSpace");
        wire(model, input, "pose", modify, "source");
        wire(model, readVector(model, offset, x - 60f, 300f), "out", modify, "translation");
        return modify;
    }

    private static NodeModel modify(
            CustomGraphModelImpl model,
            NodeModel input,
            String bone,
            String mode,
            String angles,
            @Nullable String alpha,
            float x) {
        return modify(model, input, bone, mode, "ComponentSpace", angles, alpha, x);
    }

    private static NodeModel modify(
            CustomGraphModelImpl model,
            NodeModel input,
            String bone,
            String mode,
            String space,
            String angles,
            @Nullable String alpha,
            float x) {
        NodeModel modify = addNode(model, ModifyBoneEditorNode.class, new Vector2f(x, 0f));
        setOption(modify, "bone", BoneName.of(bone));
        setOption(modify, "rotationMode", mode);
        setOption(modify, "rotationSpace", space);
        wire(model, input, "pose", modify, "source");
        wire(model, readVector(model, angles, x - 60f, 220f), "out", modify, "rotation");
        if (alpha != null) {
            wire(model, read(model, alpha, x - 60f, 300f), "out", modify, "alpha");
        }
        return modify;
    }

    private static String branch(String bone) {
        return BranchFilters.write(List.of(new BranchFilters.Entry(bone, BranchFilters.INCLUDE)));
    }

    /** A Get of a number variable; its pin takes the variable's own type. */
    private static NodeModel read(CustomGraphModelImpl model, String variable, float x, float y) {
        NodeModel get = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(x, y));
        setOption(get, "var", variable);
        return get;
    }

    private static NodeModel readBool(CustomGraphModelImpl model, String variable, float x, float y) {
        NodeModel get = addNode(model, GetVariableEditorNodes.GetBool.class, new Vector2f(x, y));
        setOption(get, "var", variable);
        return get;
    }

    private static NodeModel readVector(CustomGraphModelImpl model, String variable, float x, float y) {
        NodeModel get = addNode(model, GetVariableEditorNodes.GetVector.class, new Vector2f(x, y));
        setOption(get, "var", variable);
        return get;
    }

    /** A sticky note in the client's language: the blueprint is built where it is shown. */
    private static void note(CustomGraphModelImpl model, Vector2f at, String key) {
        var note = model.createStickyNote(at);
        note.setContent(Component.translatable(key).getString());
        note.setSize(new Vector2f(420f, 150f));
    }
}
