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
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendByEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendSpacePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.ModifyBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SlotEditorNode;
import com.lowdragmc.entitystudio.gui.editor.preview.PreviewSubject;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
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
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

/**
 * The built-in player's Animation Blueprint, {@value PlayerModelAssets#BLUEPRINT}: an ordinary blueprint asset, made
 * here in code and listed among the editor's built-ins, so it opens in the blueprint editor and the debugger like any
 * other, and a copy of it is the start of an author's own.
 *
 * <p>Its variables are written by the Java update {@value VanillaPlayerAnimUpdate#ID_STRING}, which reads what vanilla
 * says the player is doing; its Event Graph is empty for an author to add to. The Anim Graph, back to front:
 *
 * <ol>
 *   <li>The body: one Blend Poses by Int over everything the legs can be doing ({@link BaseState}, in its order), each
 *       a clip or a blend space.
 *   <li>A montage slot, {@value #SLOT}, so a montage plays over all of it.
 *   <li>The hands: a Layered Blend per Bone with three layers — the whole upper body from the spine, the right arm, the
 *       left arm — each a Blend Poses by Int over what that part does with an item ({@link UpperAction},
 *       {@link ArmAction}), faded by its weight.
 *   <li>An arm using an item vanilla draws by its own arm pose set to that pose against the body
 *       ({@link VanillaPlayerAnimUpdate#RIGHT_ARM_AIM}).
 *   <li>The cape and the elytra's wings turned against the chest as vanilla turns them
 *       ({@link VanillaPlayerAnimUpdate#CAPE_TURN}).
 *   <li>The body tipped with the view where vanilla tips it, then the head turned after the view, pitch before yaw.
 *   <li>The whole body faced as the Java update draws it ({@link VanillaPlayerAnimUpdate#BODY_TURN}).
 * </ol>
 *
 * <p>Built in the editor's code because a blueprint's graphs are editor models, which the runtime may not build; it is
 * built where it is needed, on a client, from this class, so it cannot fall out of step with the node set the way a
 * stored copy would. A server runs no pose graph and never asks for it.
 */
public final class PlayerBlueprintAsset {

    /** The montage slot between the body and the hands. */
    public static final String SLOT = "DefaultSlot";

    /** Seconds to fade into an arm's or the upper body's pose; a swing comes in at once, as vanilla's does. */
    private static final float ACTION_BLEND = 0.12f;

    private static final float SWING_BLEND = 0.05f;
    /** How fast a step round on the spot plays: the library's takes a second, a player's view is round in half. */
    private static final float TURN_RATE = 1.6f;

    /** Columns of the Anim Graph, left to right. */
    private static final float READ_X = -1500f;

    private static final float PLAYER_X = -1150f;
    private static final float LIST_X = -700f;
    private static final float ROW = 130f;
    /** How far apart the hands' three lists stand, side by side under the body. */
    private static final float BAND = 1300f;

    @Nullable
    private static CompoundTag built;

    private PlayerBlueprintAsset() {}

    /**
     * The asset tag, built on first use and kept: a built-in is one object for as long as it does not change, and the
     * library compares identity to tell whether an asset changed under an open editor.
     */
    public static synchronized CompoundTag tag() {
        if (built == null) {
            built = AnimationBlueprintResource.INSTANCE.serializeBlueprint(build());
        }
        return built;
    }

    /** A fresh document of it. */
    public static AnimationBlueprint build() {
        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        blueprint.setPreviewSubject(PreviewSubject.prefab(PlayerPrefab.ID_STRING));
        blueprint.setTargetSkeleton(PlayerModelAssets.SKELETON);
        // the body is moved by vanilla; a clip's own travel would fight it
        blueprint.setRootMotionMode(RootMotionMode.ROOT_MOTION_FROM_MONTAGES_ONLY);
        // which declares everything it writes, at the defaults it gives
        blueprint.setJavaUpdates(List.of(VanillaPlayerAnimUpdate.ID_STRING));
        anim(main.graphModel);
        note(blueprint.eventGraph().graphModel, new Vector2f(200f, 0f), "es.player.blueprint.note.event");
        return blueprint;
    }

    // ---- the Anim Graph ----

    private static void anim(CustomGraphModelImpl model) {
        NodeModel body = body(model, 0f);
        NodeModel slot = addNode(model, SlotEditorNode.class, new Vector2f(-350f, 0f));
        setOption(slot, "slotName", SLOT);
        wire(model, body, "pose", slot, "source");

        // the hands below the body, their three lists side by side: one tall column of fifty-odd players opened as a
        // sliver too small to read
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

        // an arm using an item vanilla draws by its own arm pose (a shield, a trident, a horn) is set to that pose
        // against the body, whatever the chest it hangs from is doing: the item is placed for it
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
        // the cape and the elytra's wings hang from the chest, turned as vanilla turns them against it
        NodeModel caped = hung(
                model, aimed, "cape", VanillaPlayerAnimUpdate.CAPE_TURN, VanillaPlayerAnimUpdate.CAPE_OFFSET, 850f);
        NodeModel winged = hung(model, caped, "wing_l", VanillaPlayerAnimUpdate.LEFT_WING_TURN, null, 1150f);
        NodeModel bothWings = hung(model, winged, "wing_r", VanillaPlayerAnimUpdate.RIGHT_WING_TURN, null, 1450f);
        // the whole body tipped about the hips, in the middle of a lying body; then the head: one Modify Bone turns by
        // X, then Y, then Z about the body's axes, which would roll a head turned aside, so the pitch is one and the
        // yaw another over it, as vanilla's head turns
        NodeModel tilted = turn(model, bothWings, "hips", VanillaPlayerAnimUpdate.BODY_TILT, null, 1750f);
        NodeModel nodding = turn(
                model, tilted, "head", VanillaPlayerAnimUpdate.HEAD_PITCH, VanillaPlayerAnimUpdate.HEAD_WEIGHT, 2050f);
        NodeModel looking = turn(
                model, nodding, "head", VanillaPlayerAnimUpdate.HEAD_YAW, VanillaPlayerAnimUpdate.HEAD_WEIGHT, 2350f);
        // last, the whole body faced where the Java update draws it, about the feet: every turn above is in the body's
        // own space and goes round with it
        NodeModel facing = turn(model, looking, "root", VanillaPlayerAnimUpdate.BODY_TURN, null, 2650f);
        NodeModel output = require(model, OutputPoseEditorNode.class);
        output.setPosition(new Vector2f(2950f, 0f));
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

    /** The legs: {@link BaseState}'s poses, picked by {@link VanillaPlayerAnimUpdate#BASE}. */
    private static NodeModel body(CustomGraphModelImpl model, float top) {
        List<NodeModel> poses = new ArrayList<>();
        List<Float> blends = new ArrayList<>();
        for (BaseState state : BaseState.values()) {
            float y = top + ROW * state.ordinal();
            poses.add(
                    switch (state) {
                        case STAND -> clip(model, "idle", true, null, 1f, y);
                        case LOCOMOTION -> walk(model, PlayerBlendSpaces.LOCOMOTION, true, y);
                        case SNEAK_STAND -> clip(model, "sneak_idle", true, null, 1f, y);
                        case SNEAK -> walk(model, PlayerBlendSpaces.SNEAK, true, y);
                        case CRAWL -> walk(model, PlayerBlendSpaces.CRAWL, true, y);
                        case FLY -> walk(model, PlayerBlendSpaces.FLY, false, y);
                        case JUMP_START -> clip(model, "jump_start", false, null, 1f, y);
                        case JUMP_AIR -> clip(model, "jump_air", true, null, 1f, y);
                        case JUMP_LAND -> clip(model, "jump_land", false, null, 1.4f, y);
                        case SWIM_IDLE -> clip(model, "swim_idle", true, null, 1f, y);
                        case SWIM -> clip(model, "swim_forward", true, VanillaPlayerAnimUpdate.RATE, 1f, y);
                        case CLIMB_UP -> clip(model, "climb_up", true, VanillaPlayerAnimUpdate.RATE, 1f, y);
                        case CLIMB_DOWN -> clip(model, "climb_down", true, VanillaPlayerAnimUpdate.RATE, 1f, y);
                        case CLIMB_IDLE -> clip(model, "climb_idle", true, null, 1f, y);
                        case GLIDE -> clip(model, "glide", true, null, 1f, y);
                        case RIPTIDE -> clip(model, "riptide", true, null, 1f, y);
                        case RIDE -> clip(model, "ride", true, null, 1f, y);
                        case ROW -> clip(model, "row", true, VanillaPlayerAnimUpdate.RATE, 1f, y);
                        case SLEEP -> clip(model, "sleep", true, null, 1f, y);
                        case DEATH -> clip(model, "death", false, null, 1f, y);
                        case DEATH_FORWARD -> clip(model, "death_forward", false, null, 1f, y);
                        case TURN -> turning(model, PlayerBlendSpaces.TURN, y);
                        case SNEAK_TURN -> turning(model, PlayerBlendSpaces.SNEAK_TURN, y);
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

    /** Both arms and the chest: {@link UpperAction}'s poses, picked by {@link VanillaPlayerAnimUpdate#UPPER}. */
    private static NodeModel upper(CustomGraphModelImpl model, float top) {
        List<NodeModel> poses = new ArrayList<>();
        List<Float> blends = new ArrayList<>();
        for (UpperAction action : UpperAction.values()) {
            float y = top + ROW * action.ordinal();
            poses.add(
                    switch (action) {
                        case BOW_AIM_RIGHT -> aim(model, PlayerBlendSpaces.BOW_RIGHT, y);
                        case BOW_AIM_LEFT -> aim(model, PlayerBlendSpaces.BOW_LEFT, y);
                        case BOW_SHOOT_RIGHT -> clip(model, "bow_shoot_right", false, null, 1f, y);
                        case BOW_SHOOT_LEFT -> clip(model, "bow_shoot_left", false, null, 1f, y);
                        case CROSSBOW_CHARGE_RIGHT ->
                            clip(model, "crossbow_charge_right", false, VanillaPlayerAnimUpdate.ACTION_RATE, 1f, y);
                        case CROSSBOW_CHARGE_LEFT ->
                            clip(model, "crossbow_charge_left", false, VanillaPlayerAnimUpdate.ACTION_RATE, 1f, y);
                        case CROSSBOW_HOLD_RIGHT -> clip(model, "crossbow_hold_right", true, null, 1f, y);
                        case CROSSBOW_HOLD_LEFT -> clip(model, "crossbow_hold_left", true, null, 1f, y);
                        case THROW_RIGHT -> clip(model, "trident_throw_right", false, null, 1f, y);
                        case THROW_LEFT -> clip(model, "trident_throw_left", false, null, 1f, y);
                        case HURT -> clip(model, "hurt", false, null, 1f, y);
                    });
            blends.add(ACTION_BLEND);
        }
        return list(model, poses, blends, VanillaPlayerAnimUpdate.UPPER, top);
    }

    /** One arm: {@link ArmAction}'s poses for {@code side}, picked by {@code variable}. */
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
            poses.add(clip(model, clip + "_" + side, !once, rate, 1f, y));
            blends.add(action == ArmAction.SWING ? SWING_BLEND : ACTION_BLEND);
        }
        return list(model, poses, blends, variable, top);
    }

    /**
     * A Blend Poses by Int that starts a pose again whenever it comes back, so a one-shot (a landing, a shot) plays
     * from its start each time.
     */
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

    /** A moving state's blend space: speed against direction, at the state's rate when {@code rated}. */
    private static NodeModel walk(CustomGraphModelImpl model, String space, boolean rated, float y) {
        NodeModel player = space(model, space, y);
        wire(model, read(model, VanillaPlayerAnimUpdate.SPEED, READ_X, y - 40f), "out", player, "x");
        wire(model, read(model, VanillaPlayerAnimUpdate.DIRECTION, READ_X, y + 20f), "out", player, "y");
        if (rated) {
            wire(model, read(model, VanillaPlayerAnimUpdate.RATE, READ_X, y + 80f), "out", player, "playRate");
        }
        return player;
    }

    /**
     * A step round on the spot: the turns' blend space at the angle the update asks for. The update turns the body by
     * the curves this plays, so the pace is this node's to set.
     */
    private static NodeModel turning(CustomGraphModelImpl model, String space, float y) {
        NodeModel player = space(model, space, y);
        wire(model, read(model, VanillaPlayerAnimUpdate.TURN_ANGLE, READ_X, y), "out", player, "x");
        setInputConstant(player, "playRate", TURN_RATE);
        return player;
    }

    /** The bow drawn, over the view's pitch. */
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

    /** An additive turn of one bone in the body's space, by the degrees in a vector variable. */
    private static NodeModel turn(
            CustomGraphModelImpl model, NodeModel input, String bone, String angles, @Nullable String alpha, float x) {
        return modify(model, input, bone, "Additive", angles, alpha, x);
    }

    /** One bone set to face as a vector variable says, in the body's space, whatever its parents do. */
    private static NodeModel faced(
            CustomGraphModelImpl model, NodeModel input, String bone, String angles, String alpha, float x) {
        return modify(model, input, bone, "Replace", angles, alpha, x);
    }

    /**
     * One bone set to turn as a vector variable says against its parent, and moved by another in the parent's space
     * when {@code offset} is given.
     */
    private static NodeModel hung(
            CustomGraphModelImpl model, NodeModel input, String bone, String angles, @Nullable String offset, float x) {
        NodeModel modify = modify(model, input, bone, "Replace", "ParentBoneSpace", angles, null, x);
        if (offset != null) {
            setOption(modify, "translationMode", "Additive");
            setOption(modify, "translationSpace", "ParentBoneSpace");
            wire(model, readVector(model, offset, x - 60f, 300f), "out", modify, "translation");
        }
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

    /** A branch filter: {@code bone} and everything under it. */
    private static String branch(String bone) {
        return BranchFilters.write(List.of(new BranchFilters.Entry(bone, BranchFilters.INCLUDE)));
    }

    /** A Get of a number variable; its pin takes the variable's own type. Its answer is {@code out}. */
    private static NodeModel read(CustomGraphModelImpl model, String variable, float x, float y) {
        NodeModel get = addNode(model, GetVariableEditorNodes.GetFloat.class, new Vector2f(x, y));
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
