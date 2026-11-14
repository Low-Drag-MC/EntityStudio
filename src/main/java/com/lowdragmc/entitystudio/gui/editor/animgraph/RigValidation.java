package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Does the rig this blueprint is authored against have the bones and tables the nodes name?
 *
 * <p>A separate pass, not a compiler check: the compiler never sees a skeleton. Bone and blend profile names travel
 * through the IR as opaque strings and are resolved by {@code AnimGraphBinding} against whatever rig the runtime binds
 * to — the right split, since one blueprint is meant to run on more than one rig. The cost is that these mistakes are
 * otherwise silent until run time, and then only in the log: a branch filter naming {@code arm_L} on a rig with
 * {@code arm_l} compiles clean and the arm simply does not move. So the editor asks the runtime's question early,
 * against the rig the author has in front of them ({@link AbpRig}).
 *
 * <p>Everything here is a warning, never an error. The rig is an editor-time guess — a blueprint with no Target
 * Skeleton and no Preview Model is legal, and so is one authored against a placeholder rig and shipped on another.
 * Refusing to compile would make the editor wrong about a decision that is not its to make.
 */
public final class RigValidation {

    private RigValidation() {}

    /** One thing that will not resolve, and the node it was written on. */
    public record Problem(@Nullable UUID node, Component message) {}

    /**
     * Runs the check over one graph's own nodes and writes the warnings to its diagnostics bar.
     *
     * <p>Own nodes, not nested ones: a state's body, a transition's rule and a layer are each their own {@code Graph}
     * with their own bar and their own call to this, and diving would make the Main graph repeat every other tab's
     * warnings, unattributed (as {@code AnimGraph.onGraphChanged} avoids for compile messages).
     *
     * <p>The rig is resolved through the nodes rather than passed in, because that is a nested graph's only route to
     * the blueprint: {@code AnimEditorNode.blueprint()} walks up the graph chain, and only the root pose graphs carry
     * the pointer.
     */
    public static void report(GraphModel model, GraphLogger logger) {
        List<AnimEditorNode> nodes = new ArrayList<>();
        for (var node : model.getNodeModels()) {
            if (node instanceof ICustomNodeModel custom && custom.getNode() instanceof AnimEditorNode anim) {
                nodes.add(anim);
            }
        }
        if (nodes.isEmpty()) {
            return;
        }
        Skeleton rig = AbpRig.of(nodes.getFirst().blueprint());
        for (Problem problem : check(rig, nodes)) {
            if (problem.node() == null) {
                logger.warning(problem.message());
            } else {
                logger.warning(problem.message(), model.getModel(problem.node()));
            }
        }
    }

    /**
     * Every bone or table a node names that the rig does not have.
     *
     * @param rig the skeleton to check against; {@code null} means "no rig known", which is not a
     *            problem and produces nothing — see the class comment
     */
    public static List<Problem> check(@Nullable Skeleton rig, Iterable<AnimEditorNode> nodes) {
        return check(rig, nodes, ref -> AssetLookup.findByRef(ClipResource.INSTANCE, ref));
    }

    /**
     * The same, with the clip lookup handed in, for tests (which have no asset library). The production overload above
     * is the one line saying which resource a clip reference resolves through, and no automated test covers it: a
     * resolver pointed at the wrong resource type would leave them all green.
     */
    public static List<Problem> check(
            @Nullable Skeleton rig, Iterable<AnimEditorNode> nodes, Function<String, Clip> clips) {
        List<Problem> problems = new ArrayList<>();
        if (rig == null) {
            return problems;
        }
        for (AnimEditorNode node : nodes) {
            checkBoneReferences(rig, node, problems);
            if (node instanceof LayeredBlendPerBoneEditorNode layered) {
                checkLayeredBlend(rig, layered, problems);
            } else if (node instanceof RuleResultEditorNode result) {
                checkTransition(rig, result, problems);
            } else if (node instanceof SequencePlayerEditorNode player) {
                checkClip(rig, player, clips, problems);
            }
        }
        return problems;
    }

    // ------------------------------------------------------------------ bones a node names outright

    /**
     * A bone typed on a node that this rig does not have — an Anim Dynamics chain's ends, an Observe Bone's bone, an
     * IK's foot.
     *
     * <p>A skeletal control whose bone does not resolve is a pass-through by design (as Unreal's
     * {@code IsValidToEvaluate}), so the graph compiles and the node does nothing, with no message. Unreal warns about
     * it ({@code InitializeAndValidateBoneRef}); here the node's own field turns red, and this says the same in the
     * diagnostics bar. Blanks are not reported: an unfilled bone already has its own compile warning.
     */
    private static void checkBoneReferences(Skeleton rig, AnimEditorNode node, List<Problem> problems) {
        for (AnimEditorNode.BoneRef ref : node.boneReferences()) {
            if (!ref.bone().isEmpty() && rig.indexOf(ref.bone()) < 0) {
                problems.add(new Problem(
                        uidOf(node),
                        Component.translatable(
                                "es.rig.check.bone_missing", Component.translatable(ref.label()), ref.bone())));
            }
        }
    }

    // ------------------------------------------------------------------ the clip's own bones

    /**
     * Does the clip this player names animate bones this rig has?
     *
     * <p>The quietest failure in the animation system: {@code ClipBinding} resolves a clip's track joints by name and
     * skips the ones it cannot find, and {@code AnimGraphBinding}'s per-joint diagnostics are only logged, never shown
     * in the editor. A clip played on a rig whose bones are named differently binds "successfully", animates nothing,
     * and the character stands in its bind pose. Not hypothetical: the asset library's humanoid rigs use four naming
     * conventions ({@code mixamorig_*}, Rigify {@code DEF-*}, {@code Thigh_L}, {@code b_Hip_01}) with no bone name in
     * common.
     *
     * <p>One warning per clip, naming a few missing bones and the count: one per joint would be hundreds of lines in
     * the case this exists for, where every joint is missing.
     */
    private static void checkClip(
            Skeleton rig, SequencePlayerEditorNode node, Function<String, Clip> clips, List<Problem> problems) {
        String ref = node.readStringOption("clip", "");
        if (ref.isEmpty()) {
            return; // an empty player is already a compile warning
        }
        var clip = clips.apply(ref);
        if (clip == null) {
            return; // "clip not found" is the compiler's message, not this one's
        }
        List<String> missing = new ArrayList<>();
        int resolved = 0;
        for (int i = 0; i < clip.trackCount(); i++) {
            String joint = clip.track(i).jointName();
            if (rig.indexOf(joint) >= 0) {
                resolved++;
            } else if (!missing.contains(joint)) {
                missing.add(joint);
            }
        }
        if (missing.isEmpty()) {
            return;
        }
        String shown = String.join(", ", missing.size() > 3 ? missing.subList(0, 3) : missing);
        problems.add(new Problem(
                uidOf(node),
                Component.translatable(
                        resolved == 0 ? "es.rig.check.clip_no_bones" : "es.rig.check.clip_bones_missing",
                        clip.name(),
                        missing.size(),
                        missing.size() > 3 ? shown + ", …" : shown)));
    }

    // ------------------------------------------------------------------ layered blend per bone

    private static void checkLayeredBlend(Skeleton rig, LayeredBlendPerBoneEditorNode node, List<Problem> problems) {
        UUID uid = uidOf(node);
        int layers = node.layerCount();
        if (node.usesBlendMasks()) {
            for (int layer = 0; layer < layers; layer++) {
                String name = node.maskRef(layer);
                if (name.isEmpty()) {
                    continue; // already a compile warning; saying it twice helps nobody
                }
                checkProfile(rig, name, BlendProfileMode.BLEND_MASK, uid, layer, problems);
            }
            return;
        }
        // branch filter mode: the bones are written on this node itself
        for (int layer = 0; layer < layers; layer++) {
            // named(): an unfilled row is not a bone the rig is missing, it is a row
            for (BranchFilters.Entry entry : BranchFilters.named(BranchFilters.parse(node.filterRef(layer)))) {
                if (rig.indexOf(entry.bone()) < 0) {
                    problems.add(new Problem(
                            uid, Component.translatable("es.rig.check.filter_bone_missing", layer, entry.bone())));
                }
            }
        }
    }

    // ------------------------------------------------------------------ transitions

    private static void checkTransition(Skeleton rig, RuleResultEditorNode node, List<Problem> problems) {
        String name = node.readStringOption("blendProfile", "");
        if (name.isEmpty()) {
            return;
        }
        // A transition wants a TIME_FACTOR or WEIGHT_FACTOR table. A mask here is the quiet mistake: a
        // BLEND_MASK is ignored by a transition (BlendProfileWeights.boneAlpha), so the author gets an
        // ordinary whole-skeleton crossfade and no sign that the per-bone timing never applied.
        BlendProfile profile = rig.profile(name);
        if (profile == null) {
            problems.add(
                    new Problem(uidOf(node), Component.translatable("es.rig.check.transition_profile_missing", name)));
            return;
        }
        if (profile.mode().isMask()) {
            problems.add(new Problem(
                    uidOf(node), Component.translatable("es.rig.check.transition_profile_is_a_mask", name)));
        }
        reportMissingBones(rig, profile, uidOf(node), problems);
    }

    // ------------------------------------------------------------------ shared

    private static void checkProfile(
            Skeleton rig, String name, BlendProfileMode wanted, UUID uid, int layer, List<Problem> problems) {
        BlendProfile profile = rig.profile(name);
        if (profile == null) {
            problems.add(new Problem(uid, Component.translatable("es.rig.check.mask_missing", layer, name)));
            return;
        }
        if (profile.mode().isMask() != wanted.isMask()) {
            problems.add(
                    new Problem(uid, Component.translatable("es.rig.check.mask_is_a_transition_profile", layer, name)));
        }
        reportMissingBones(rig, profile, uid, problems);
    }

    /** A node's model uid, so a warning can be attached to the node it is about. */
    @Nullable
    private static UUID uidOf(AnimEditorNode node) {
        var model = node.getNodeModel();
        return model == null ? null : model.getUid();
    }

    /**
     * Bones a table names that this rig does not have. Said on the node even though the table is not its own: a table
     * used on another rig silently loses those bones, and the node is where the author is looking. Listed (the name is
     * what lets them fix it) and capped (a table from a different humanoid can name dozens).
     */
    private static void reportMissingBones(
            Skeleton rig, BlendProfile profile, @Nullable UUID uid, List<Problem> problems) {
        List<String> missing = new ArrayList<>();
        for (BlendProfile.Entry entry : profile.entries()) {
            if (rig.indexOf(entry.bone()) < 0 && !missing.contains(entry.bone())) {
                missing.add(entry.bone());
            }
        }
        if (missing.isEmpty()) {
            return;
        }
        String shown = String.join(", ", missing.size() > 4 ? missing.subList(0, 4) : missing);
        problems.add(new Problem(
                uid,
                Component.translatable(
                        "es.rig.check.profile_bones_missing",
                        profile.name(),
                        missing.size(),
                        missing.size() > 4 ? shown + ", …" : shown)));
    }
}
