package com.lowdragmc.entitystudio.gui.editor.animgraph;

import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.AnimEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.RuleResultEditorNode;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * <b>Does the rig this blueprint is authored against actually have the bones the nodes name?</b>
 *
 * <h2>Why this is a separate pass and not a compiler check</h2>
 *
 * <p>The compiler never sees a skeleton. It turns an authored graph into IR — bone names and blend
 * profile names travel through it as opaque strings, and are resolved much later by
 * {@code AnimGraphBinding} against whatever rig the runtime binds to. That is the right split: the
 * same blueprint is meant to run on more than one rig.
 *
 * <p>The cost of it is that <b>every one of these mistakes used to be silent until run time</b>, and
 * then only in the log. A branch filter naming {@code arm_L} on a rig whose bone is {@code arm_l}
 * produces a layer that contributes nothing, a graph that compiles clean, and a character that
 * simply does not move its arm. So the editor asks the question the runtime will ask, early, against
 * the rig the author has in front of them ({@link AbpRig}).
 *
 * <p>⚠️ Everything here is a <b>warning</b>, never an error. The rig is an editor-time guess — a
 * blueprint with no Target Skeleton and no Preview Model is legal, and one authored against a
 * placeholder rig and shipped on another is legal too. Refusing to compile over it would make the
 * editor wrong about a decision that is not its to make.
 */
public final class RigValidation {

    private RigValidation() {
    }

    /** One thing that will not resolve, and the node it was written on. */
    public record Problem(@Nullable UUID node, Component message) {
    }

    /**
     * Runs the check over one graph's <b>own</b> nodes and writes the warnings to its diagnostics bar.
     *
     * <p>⚠️ Own nodes, not the nested ones. A state's body, a transition's rule and a layer are each
     * their own {@code Graph} with their own bar and their own call to this — diving here would make
     * the Main graph repeat every other tab's warnings, unattributed, which is the trap the compile
     * messages beside them already document.
     *
     * <p>The rig is resolved <b>through the nodes</b> rather than passed in, because that is the only
     * route a nested graph has to the blueprint: {@code AnimEditorNode.blueprint()} walks up the
     * graph chain, and only the two roots carry the pointer.
     */
    public static void report(
            com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel model,
            com.lowdragmc.lowdraglib2.nodegraphtookit.api.graph.GraphLogger logger) {
        List<AnimEditorNode> nodes = new ArrayList<>();
        for (var node : model.getNodeModels()) {
            if (node instanceof com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel custom
                    && custom.getNode() instanceof AnimEditorNode anim) {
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
        return check(rig, nodes, ref -> com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup
                .findByRef(com.lowdragmc.entitystudio.gui.editor.resource.ClipResource.INSTANCE, ref));
    }

    /**
     * The same, with the clip lookup handed in.
     *
     * <p>⚠️ For tests, which have no asset library — and only for the clip half. The production
     * caller above is the one line that says WHICH resource a clip reference resolves through, so
     * that line is not covered here, nor by any other automated test: a resolver pointed at the wrong
     * resource type would leave every test in this file green.
     */
    public static List<Problem> check(@Nullable Skeleton rig, Iterable<AnimEditorNode> nodes,
                                      java.util.function.Function<String,
                                              com.lowdragmc.entitystudio.core.clip.Clip> clips) {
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
            } else if (node instanceof com.lowdragmc.entitystudio.gui.editor.animgraph.nodes
                    .SequencePlayerEditorNode player) {
                checkClip(rig, player, clips, problems);
            }
        }
        return problems;
    }

    // ------------------------------------------------------------------ bones a node names outright

    /**
     * <b>A bone typed on a node that this rig does not have</b> — an Anim Dynamics chain's ends, an
     * Observe Bone's bone, an IK's foot.
     *
     * <p>This is the quietest kind: every skeletal control whose bone does not resolve is a
     * <b>pass-through</b> by design (Unreal's {@code IsValidToEvaluate}, ours too), so the graph
     * compiles, the character animates, and the one node the author is looking at does nothing,
     * with no message anywhere. Unreal's nodes carry a validation warning for exactly this
     * ({@code InitializeAndValidateBoneRef}); the node's own field turns red in the editor, and this
     * is the same fact said in the diagnostics bar where a compile's other warnings are.
     *
     * <p>Blanks are not reported: an unfilled bone is a node not yet set up, which its compile
     * warning already says.
     */
    private static void checkBoneReferences(Skeleton rig, AnimEditorNode node, List<Problem> problems) {
        for (AnimEditorNode.BoneRef ref : node.boneReferences()) {
            if (!ref.bone().isEmpty() && rig.indexOf(ref.bone()) < 0) {
                problems.add(new Problem(uidOf(node), Component.translatable("es.rig.check.bone_missing",
                        Component.translatable(ref.label()), ref.bone())));
            }
        }
    }

    // ------------------------------------------------------------------ the clip's own bones

    /**
     * ⚠️⚠️ <b>Does the clip this player names animate bones this rig actually has?</b>
     *
     * <p>This is the quietest failure the whole animation system has, and until now nothing said a
     * word about it. {@code ClipBinding} resolves a clip's track joints by name and simply
     * <b>skips</b> the ones it cannot find; {@code AnimGraphBinding} records one diagnostic per
     * missing joint — and nothing in the editor has ever read {@code diagnostics()}. So a clip
     * authored on one rig, played on another whose bones are named differently, binds "successfully",
     * animates <b>nothing</b>, and the character stands in its bind pose with no message anywhere.
     *
     * <p>That is not a hypothetical: the asset library holds four humanoid rigs with four naming
     * conventions ({@code mixamorig_*}, Rigify {@code DEF-*}, {@code Thigh_L}, {@code b_Hip_01}) and
     * no two of them share a single bone name.
     *
     * <p>Reported as <b>one warning per clip</b>, naming a few of the missing bones and how many
     * there are. One per joint would be two hundred lines for the case this exists to catch, which
     * is the case where <i>every</i> joint is missing.
     */
    private static void checkClip(Skeleton rig,
                                  com.lowdragmc.entitystudio.gui.editor.animgraph.nodes
                                          .SequencePlayerEditorNode node,
                                  java.util.function.Function<String,
                                          com.lowdragmc.entitystudio.core.clip.Clip> clips,
                                  List<Problem> problems) {
        String ref = node.readStringOption("clip", "");
        if (ref.isEmpty()) {
            return;   // an empty player is already a compile warning
        }
        var clip = clips.apply(ref);
        if (clip == null) {
            return;   // "clip not found" is the compiler's message, not this one's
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
        problems.add(new Problem(uidOf(node), Component.translatable(
                resolved == 0 ? "es.rig.check.clip_no_bones" : "es.rig.check.clip_bones_missing",
                clip.name(), missing.size(), missing.size() > 3 ? shown + ", …" : shown)));
    }

    // ------------------------------------------------------------------ layered blend per bone

    private static void checkLayeredBlend(Skeleton rig, LayeredBlendPerBoneEditorNode node,
                                          List<Problem> problems) {
        UUID uid = uidOf(node);
        int layers = node.layerCount();
        if (node.usesBlendMasks()) {
            for (int layer = 0; layer < layers; layer++) {
                String name = node.maskRef(layer);
                if (name.isEmpty()) {
                    continue;   // already a compile warning; saying it twice helps nobody
                }
                checkProfile(rig, name, BlendProfileMode.BLEND_MASK, uid, layer, problems);
            }
            return;
        }
        // branch filter mode: the bones are written on this node itself
        for (int layer = 0; layer < layers; layer++) {
            // named(): an unfilled row is not a bone the rig is missing, it is a row
            for (BranchFilters.Entry entry
                    : BranchFilters.named(BranchFilters.parse(node.filterRef(layer)))) {
                if (rig.indexOf(entry.bone()) < 0) {
                    problems.add(new Problem(uid, Component.translatable(
                            "es.rig.check.filter_bone_missing", layer, entry.bone())));
                }
            }
        }
    }

    // ------------------------------------------------------------------ transitions

    private static void checkTransition(Skeleton rig, RuleResultEditorNode node,
                                        List<Problem> problems) {
        String name = node.readStringOption("blendProfile", "");
        if (name.isEmpty()) {
            return;
        }
        // ⚠️ A transition wants a TIME_FACTOR or WEIGHT_FACTOR table. A mask used here is the quiet
        // one: masks default to 0, so every bone the mask does not name would be given "no time at
        // all" and snap, which looks like a broken transition rather than like the wrong table.
        BlendProfile profile = rig.profile(name);
        if (profile == null) {
            problems.add(new Problem(uidOf(node), Component.translatable(
                    "es.rig.check.transition_profile_missing", name)));
            return;
        }
        if (profile.mode().isMask()) {
            problems.add(new Problem(uidOf(node), Component.translatable(
                    "es.rig.check.transition_profile_is_a_mask", name)));
        }
        reportMissingBones(rig, profile, uidOf(node), problems);
    }

    // ------------------------------------------------------------------ shared

    private static void checkProfile(Skeleton rig, String name, BlendProfileMode wanted,
                                     UUID uid, int layer, List<Problem> problems) {
        BlendProfile profile = rig.profile(name);
        if (profile == null) {
            problems.add(new Problem(uid, Component.translatable(
                    "es.rig.check.mask_missing", layer, name)));
            return;
        }
        if (profile.mode().isMask() != wanted.isMask()) {
            problems.add(new Problem(uid, Component.translatable(
                    "es.rig.check.mask_is_a_transition_profile", layer, name)));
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
     * Bones a table names that this rig does not have.
     *
     * <p>Worth saying even though the table is not the node's own: a table authored against one rig
     * and used on another silently loses those bones, and the node is where the author is looking.
     * Listed rather than counted, and capped, because the name is the only thing that lets them fix
     * it and a table pasted from a different humanoid can name dozens.
     */
    private static void reportMissingBones(Skeleton rig, BlendProfile profile, @Nullable UUID uid,
                                           List<Problem> problems) {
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
        problems.add(new Problem(uid, Component.translatable("es.rig.check.profile_bones_missing",
                profile.name(), missing.size(), missing.size() > 4 ? shown + ", …" : shown)));
    }
}
