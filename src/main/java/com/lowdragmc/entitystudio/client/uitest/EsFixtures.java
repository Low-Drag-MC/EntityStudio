package com.lowdragmc.entitystudio.client.uitest;

import com.lowdragmc.entitystudio.client.fx.PhotonFxPlayerComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimAssetNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraph;
import com.lowdragmc.entitystudio.gui.editor.animgraph.AnimStateMachineGraphModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateMachineNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.StateNodeModel;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AbpVariableNodes;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.AnimationBlueprint;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.BlendEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.EntryEditorNode;
import com.lowdragmc.entitystudio.runtime.eventgraph.EsEventNodes;
import com.lowdragmc.entitystudio.runtime.eventgraph.AnimationBlueprintRun;
import com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent;
import com.lowdragmc.entitystudio.runtime.movement.MovementComponent;
import com.lowdragmc.entitystudio.runtime.script.GraphAuthoring;
import com.lowdragmc.entitystudio.runtime.script.MathLibrary;
import com.lowdragmc.entitystudio.runtime.script.ScriptTargets;
import com.lowdragmc.entitystudio.runtime.script.member.MemberNodes;
import com.lowdragmc.kilagraph.blueprint.nodes.exec.BranchNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.abp.ABPEditorView;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.OutputPoseEditorNode;
import com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.SequencePlayerEditorNode;
import com.lowdragmc.entitystudio.gui.editor.importer.PrefabBuilder;
import com.lowdragmc.entitystudio.gui.editor.resource.AnimationBlueprintResource;
import com.lowdragmc.entitystudio.gui.editor.resource.AssetLookup;
import com.lowdragmc.entitystudio.gui.editor.resource.BlendSpaceResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SkeletonResource;
import com.lowdragmc.entitystudio.gui.editor.resource.ClipResource;
import com.lowdragmc.entitystudio.gui.editor.resource.SourceModelResource;
import com.lowdragmc.entitystudio.runtime.camera.CameraComponent;
import com.lowdragmc.entitystudio.runtime.camera.SpringArmComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabLoader;
import com.lowdragmc.entitystudio.test.gametest.ESGameTestHelpers;
import com.lowdragmc.lowdraglib2.editor.resource.IResourcePath;
import com.lowdragmc.lowdraglib2.editor.resource.IResourceProvider;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.SpawnFlags;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.CustomGraphModelImpl;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.graph.GraphModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.ICustomNodeModel;
import com.lowdragmc.lowdraglib2.nodegraphtookit.model.node.NodeModel;
import com.lowdragmc.lowdraglib2.uitest.TestContext;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The assets the scenarios are run against, built through the same code the editor's own create
 * flows use.
 *
 * <p>The fixture model is the Khronos <b>Fox</b> sample (CC-BY 4.0, PixelMannen / tomkranis /
 * AsoboStudio), dropped into the managed {@code sources/} folder. It carries Survey / Walk / Run on
 * one skeleton with cycle lengths of 3.42s / 0.71s / 1.16s — three <i>different</i> durations, which
 * is what makes the shared-phase assertion mean anything — and it is a quadruped, which keeps the
 * non-humanoid path honest.
 */
public final class EsFixtures {

    /** Where the scenarios stash the references they created, in the run's scratch map. */
    public static final String SUBJECT_PREFAB = "es.subject_prefab";
    public static final String LOCOMOTION_ABP = "es.locomotion_abp";

    private EsFixtures() {
    }

    /**
     * A variable type {@code core} does not define, at a width nothing was written for.
     *
     * <p>⚠️ <b>Derived, not registered</b> (design doc 39 §4.1). It used to be a
     * {@code VarType.register} call from the test package, on the reasoning that this is exactly the
     * position a mod is in. It still is — the position is just better now: nothing registers a
     * variable type any more, so a mod's type works by naming a {@code TypeHandle}, and this fixture
     * proves it by using one the animation system was never told about.
     */
    public static VarType customVector4() {
        return com.lowdragmc.entitystudio.runtime.animation.EsVarTypes.of(
                com.lowdragmc.entitystudio.runtime.animation.EsVarTypes
                        .handleFor(org.joml.Vector4f.class));
    }

    /**
     * Refs of the fox's three locomotion clips, in Survey / Walk / Run order.
     *
     * <p>⚠️ Scoped to the <b>cache</b> provider, not to the library. The library also holds whatever
     * the author has saved into {@code global/}, and a clip called {@code run} saved there sorts
     * ahead of the fox's own Run — so the blend space bound to a clip authored for a different rig
     * and reported "joint not in skeleton" twenty-five times, about an asset this scenario never
     * asked for. {@code es_abp_full} was reddened by the same leftover, for the same reason.
     *
     * <p>⚠️ And scoped to the <b>fox's own source</b> within the cache, by its uuid. Clip names are
     * not unique across sources: the day {@code mc_man_fist.glb} arrived with a {@code walk} and a
     * {@code run} of its own, a case-insensitive scan handed this scenario the fox's Survey and
     * another rig's walk and run, and three scenarios went red about a rig they never asked for.
     * A library without a fox falls back to the unscoped scan, so the message is still "no clips"
     * rather than a null.
     */
    public static List<String> locomotionClips() {
        var cache = EsUiTest.cacheProvider(ClipResource.INSTANCE);
        List<String> found = new ArrayList<>();
        if (cache == null) {
            return found;
        }
        String fox = sourceUuid("fox");
        String marker = fox == null ? null : "/" + fox + "/";
        for (String wanted : List.of("Survey", "Walk", "Run")) {
            for (var entry : cache) {
                String ref = entry.getKey().getPathWithType();
                if (cache.getResourceName(entry.getKey()).equalsIgnoreCase(wanted)
                        && (marker == null || ref.contains(marker))) {
                    found.add(ref);
                    break;
                }
            }
        }
        return found;
    }

    /** The uuid of the source model with this display name, or null when the library has none. */
    @Nullable
    private static String sourceUuid(String displayName) {
        String[] found = {null};
        AssetLookup.forEachEntry(SourceModelResource.INSTANCE, (name, source) -> {
            if (found[0] == null && name.equalsIgnoreCase(displayName)) {
                found[0] = source.uuid();
            }
        });
        return found[0];
    }

    public static float clipDuration(String ref) {
        var clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        return clip == null ? -1f : clip.duration();
    }

    /**
     * A clip reference by name, or null when the library has no such clip.
     *
     * <p>By the name in the PATH: the shard library's listing renames a clip whose plain name an
     * earlier source already claimed ("Walk (fox)"), and a fixture asking for the plain name would
     * find nothing — see {@link AssetLookup#assetName}.
     */
    @Nullable
    public static String clipRef(String name) {
        for (var entry : AssetLookup.listRefs(ClipResource.INSTANCE)) {
            if (AssetLookup.assetName(entry.getKey()).equalsIgnoreCase(name)) {
                return entry.getKey();
            }
        }
        return null;
    }

    // ---- animation layers (design doc 06 §5.15) ----

    /** The layer implementation blueprint written by {@link #createAndOpenLayerBlueprint}. */
    @Nullable
    private static String overlayRef;

    @Nullable
    public static String layerOverlayRef() {
        return overlayRef;
    }

    /**
     * The S3 fixture, in two assets — which is the point of the feature, not an accident of the
     * test: a base blueprint that <b>calls</b> {@code UpperBody}, and a second blueprint that
     * <b>implements</b> it with a different clip. Only the base is opened; the other one exists in
     * the library exactly as a weapon overlay would, waiting to be linked at runtime.
     */
    public static void createAndOpenLayerBlueprint(TestContext ctx) {
        List<String> clips = locomotionClips();
        String baseClip = clips.isEmpty() ? null : clips.getFirst();
        String selfClip = clips.size() > 1 ? clips.get(1) : baseClip;
        String overlayClip = clips.size() > 2 ? clips.get(2) : baseClip;

        // the overlay: no Main graph worth speaking of, one layer, one clip
        AnimationBlueprint overlay = new AnimationBlueprint();
        buildUpperBodyLayer(overlay, overlayClip);
        var provider = EsUiTest.fileProvider(AnimationBlueprintResource.INSTANCE);
        IResourcePath overlayPath = provider.createSubPath("AutoTestSword");
        provider.addResource(overlayPath, AnimationBlueprintResource.INSTANCE.serializeBlueprint(overlay));
        overlayRef = overlayPath.getPathWithType();

        // the base: locomotion into a call site for the same layer, implemented locally too
        AnimGraph main = new AnimGraph(true);
        NodeModel output = findNode(main.graphModel, OutputPoseEditorNode.class);
        NodeModel walk = ESGameTestHelpers.addNode(main.graphModel, SequencePlayerEditorNode.class,
                new Vector2f(-520, 0));
        if (baseClip != null) {
            ESGameTestHelpers.setOption(walk, "clip", baseClip);
        }
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        String source = EsUiTest.firstRef(SourceModelResource.INSTANCE, "fox");
        blueprint.setPreviewSource(source == null ? "" : source);
        buildUpperBodyLayer(blueprint, selfClip);

        NodeModel call = ESGameTestHelpers.addNode(main.graphModel,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode.class,
                new Vector2f(-160, 0));
        ESGameTestHelpers.setOption(call,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode.OPTION_LAYER,
                "UpperBody");
        ESGameTestHelpers.wire(main.graphModel, walk, "pose", call, "in0");
        if (output != null) {
            ESGameTestHelpers.wire(main.graphModel, call, "pose", output, "result");
        }

        EsUiTest.addAndOpen(ctx, AnimationBlueprintResource.INSTANCE, "AutoTestLayers",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));
    }

    // ---- the upper/lower body split, on a real humanoid ----

    /** Everything below this bone is the legs; this bone and up is the upper body. */
    public static final String UPPER_BODY_ROOT = "DEF-spine.001";
    /** Joints whose motion must come from the LOWER body layer alone. */
    public static final List<String> LEG_JOINTS =
            List.of("DEF-thigh.L", "DEF-shin.L", "DEF-foot.L", "DEF-thigh.R", "DEF-shin.R", "DEF-foot.R");
    /** Joints the UPPER body layer is expected to take over. */
    public static final List<String> ARM_JOINTS =
            List.of("DEF-upper_arm.R", "DEF-forearm.R", "DEF-hand.R", "DEF-head");

    @Nullable
    private static String bodySplitOverlayRef;

    /** The spell-casting blueprint written by {@link #createAndOpenBodySplitBlueprint}. */
    @Nullable
    public static String bodySplitOverlayRef() {
        return bodySplitOverlayRef;
    }

    /**
     * The scenario animation layers exist for: <b>legs and arms playing different animations</b>,
     * each authored in its own layer, composed in the Main Anim Graph.
     *
     * <pre>
     *   Main Anim Graph:  [Linked Anim Layer: LowerBody] → [Linked Anim Layer: UpperBody] → Output
     *
     *   Layer LowerBody()        Jog_Fwd_Loop → Output              (a generator: no input pose)
     *   Layer UpperBody(Base)    Input Pose ──────────→ base ┐
     *                            Sword_Attack ──────→ blend0 ├ Layered Blend Per Bone → Output
     *                            UpperAlpha ────────→ weight0┘   filter: DEF-spine.001
     * </pre>
     *
     * The mask is what makes the two layers compose rather than overwrite: below
     * {@link #UPPER_BODY_ROOT} the pose is whatever LowerBody produced, at and above it the pose is
     * the attack. {@code UpperAlpha} is a variable so a test can dial the upper half out and prove
     * the legs did not move — which is the only assertion that actually distinguishes "the layers
     * composed" from "the second one replaced the first".
     */
    public static void createAndOpenBodySplitBlueprint(TestContext ctx) {
        String legs = clipRef("Jog_Fwd_Loop");
        String attack = clipRef("Sword_Attack");
        String spell = clipRef("Spell_Simple_Shoot");

        // the overlay: the same UpperBody signature, a different animation in it
        AnimationBlueprint overlay = new AnimationBlueprint();
        buildUpperBodyMaskLayer(overlay, spell);
        var provider = EsUiTest.fileProvider(AnimationBlueprintResource.INSTANCE);
        IResourcePath overlayPath = provider.createSubPath("AutoTestSpell");
        provider.addResource(overlayPath, AnimationBlueprintResource.INSTANCE.serializeBlueprint(overlay));
        bodySplitOverlayRef = overlayPath.getPathWithType();

        AnimGraph main = new AnimGraph(true);
        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        String source = EsUiTest.firstRef(SourceModelResource.INSTANCE, "Mannequin");
        blueprint.setPreviewSource(source == null ? "" : source);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "UpperAlpha");
        com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults
                .set(blueprint.variable("UpperAlpha"), 1f);

        // Layer 1: the legs. No input pose — it produces a pose rather than processing one.
        var lower = blueprint.addLayer();
        blueprint.renameLayer(lower, "LowerBody");
        blueprint.setLayerInputs(lower, List.of());
        NodeModel legsPlayer = ESGameTestHelpers.addNode(lower.graph().graphModel,
                SequencePlayerEditorNode.class, new Vector2f(-400, 0));
        if (legs != null) {
            ESGameTestHelpers.setOption(legsPlayer, "clip", legs);
        }
        ESGameTestHelpers.wire(lower.graph().graphModel, legsPlayer, "pose",
                findNode(lower.graph().graphModel, OutputPoseEditorNode.class), "result");

        // Layer 2: the arms, masked onto whatever pose it is handed
        buildUpperBodyMaskLayer(blueprint, attack);

        // Main: chain the two calls
        NodeModel callLower = ESGameTestHelpers.addNode(main.graphModel,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode.class,
                new Vector2f(-520, 0));
        ESGameTestHelpers.setOption(callLower,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode.OPTION_LAYER,
                "LowerBody");
        NodeModel callUpper = ESGameTestHelpers.addNode(main.graphModel,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode.class,
                new Vector2f(-160, 0));
        ESGameTestHelpers.setOption(callUpper,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LinkedAnimLayerEditorNode.OPTION_LAYER,
                "UpperBody");
        ESGameTestHelpers.wire(main.graphModel, callLower, "pose", callUpper, "in0");
        ESGameTestHelpers.wire(main.graphModel, callUpper, "pose",
                findNode(main.graphModel, OutputPoseEditorNode.class), "result");

        EsUiTest.addAndOpen(ctx, AnimationBlueprintResource.INSTANCE, "AutoTestBody",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));
    }

    /** {@code UpperBody(Base)}: the caller's pose below the spine, {@code clip} at and above it. */
    private static void buildUpperBodyMaskLayer(AnimationBlueprint blueprint, @Nullable String clip) {
        var layer = blueprint.addLayer();
        blueprint.renameLayer(layer, "UpperBody");
        blueprint.setLayerInputs(layer, List.of("Base"));
        var body = layer.graph().graphModel;
        NodeModel input = findNode(body,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayerInputPoseEditorNode.class);
        NodeModel layered = ESGameTestHelpers.addNode(body,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayeredBlendPerBoneEditorNode.class,
                new Vector2f(-60, 40));
        // One layer, which is what a fresh node already has — the layer count is the length of the
        // filter, so writing a one-segment filter IS writing one layer.
        ESGameTestHelpers.setOption(layered, "filters", UPPER_BODY_ROOT + ":0");
        NodeModel player = ESGameTestHelpers.addNode(body, SequencePlayerEditorNode.class,
                new Vector2f(-460, 220));
        if (clip != null) {
            ESGameTestHelpers.setOption(player, "clip", clip);
        }
        if (input != null) {
            ESGameTestHelpers.wire(body, input, "pose", layered, "base");
        }
        ESGameTestHelpers.wire(body, player, "pose", layered, "blend0");
        // the weight is a variable so a test can dial the upper half out without touching the graph
        if (blueprint.variable("UpperAlpha") != null) {
            NodeModel alpha = ESGameTestHelpers.addNode(body,
                    com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.GetVariableEditorNodes.GetFloat.class,
                    new Vector2f(-460, 400));
            ESGameTestHelpers.setOption(alpha, "var", "UpperAlpha");
            ESGameTestHelpers.wire(body, alpha, "out", layered, "weight0");
        }
        ESGameTestHelpers.wire(body, layered, "pose", findNode(body, OutputPoseEditorNode.class), "result");
    }

    /**
     * Declares {@code UpperBody(Base)} on a blueprint and fills its body with {@code Blend(input,
     * own clip)} — an honest "take the caller's pose, do something to it, hand one back".
     *
     * <p>A per-bone mask would be the more realistic weapon layer, but its branch filter names
     * bones, and a name the fixture skeleton does not have expands to an all-zero mask: the layer
     * would compile, bind with a warning, and change nothing — an assertion that fails for a
     * reason three steps from what it claims to test. A blend needs no bone names.
     */
    private static void buildUpperBodyLayer(AnimationBlueprint blueprint, @Nullable String clip) {
        var layer = blueprint.addLayer();
        blueprint.renameLayer(layer, "UpperBody");
        blueprint.setLayerInputs(layer, List.of("Base"));
        var body = layer.graph().graphModel;
        NodeModel input = findNode(body,
                com.lowdragmc.entitystudio.gui.editor.animgraph.nodes.LayerInputPoseEditorNode.class);
        NodeModel blend = ESGameTestHelpers.addNode(body, BlendEditorNode.class, new Vector2f(-40, 40));
        ESGameTestHelpers.setInputConstant(blend, "alpha", 0.5f);
        NodeModel player = ESGameTestHelpers.addNode(body, SequencePlayerEditorNode.class,
                new Vector2f(-400, 200));
        if (clip != null) {
            ESGameTestHelpers.setOption(player, "clip", clip);
        }
        if (input != null) {
            ESGameTestHelpers.wire(body, input, "pose", blend, "a");
        }
        ESGameTestHelpers.wire(body, player, "pose", blend, "b");
        NodeModel out = findNode(body, OutputPoseEditorNode.class);
        if (out != null) {
            ESGameTestHelpers.wire(body, blend, "pose", out, "result");
        }
    }

    // ---- blueprints ----

    /** An empty blueprint, opened for edit. */
    public static void createAndOpenBlueprint(TestContext ctx) {
        EsUiTest.addAndOpen(ctx, AnimationBlueprintResource.INSTANCE, "AutoTest",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(new AnimationBlueprint()));
    }

    /**
     * A blueprint with a real model, a real clip and two variables — the end-to-end fixture.
     *
     * <p><b>The clip is named, and it is one that travels.</b> This used to take "whichever clip
     * the library lists first", which is scan order over cache folders named by a random uuid —
     * so which animation the scenario ran on changed whenever a source was re-registered.
     * {@code es_abp_full} asserts that root motion <i>moves</i> the preview, and the day the first
     * clip came out as {@code A_TPose} that assertion failed on a clip which by definition does not
     * travel. The failure named the feature and the cause was the fixture.
     *
     * <p>It is also the preview source's <b>own</b> animation now. Before, a Mannequin clip was
     * being bound to an amy rig by joint name, which happens to resolve and is not a thing any
     * author would do.
     */
    public static void createAndOpenFullBlueprint(TestContext ctx) {
        AnimGraph main = new AnimGraph(true);
        var model = main.graphModel;
        NodeModel output = findNode(model, OutputPoseEditorNode.class);
        NodeModel sequence = ESGameTestHelpers.addNode(model, SequencePlayerEditorNode.class);
        String clip = travellingClip();
        if (clip != null) {
            ESGameTestHelpers.setOption(sequence, "clip", clip);
        }
        if (output != null) {
            ESGameTestHelpers.wire(model, sequence, "pose", output, "result");
        }

        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        String source = EsUiTest.firstRef(SourceModelResource.INSTANCE, "amy");
        blueprint.setPreviewSource(source == null ? "" : source);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Alpha");
        com.lowdragmc.entitystudio.runtime.animation.EsVariableDefaults
                .set(blueprint.variable("Alpha"), 0.5f);
        blueprint.renameVariable(blueprint.addVariable(VarType.BOOL), "Moving");
        ctx.log("full blueprint: clip=" + clip + " preview source=" + source);

        EsUiTest.addAndOpen(ctx, AnimationBlueprintResource.INSTANCE, "AutoTestFull",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));
    }

    /**
     * A blueprint whose <b>Event Graph</b> smooths {@code Speed} into {@code Blend}.
     *
     * <p>Built through the editor's own graph model rather than by hand-writing IR: what this is
     * here to prove is the whole path — author, translate, save, reload, compile, run — not that
     * the VM adds numbers, which the JUnit side already covers.
     */
    public static void createAndOpenEventBlueprint(TestContext ctx) {
        AnimGraph main = new AnimGraph(true);
        NodeModel output = findNode(main.graphModel, OutputPoseEditorNode.class);
        NodeModel sequence = ESGameTestHelpers.addNode(main.graphModel, SequencePlayerEditorNode.class);
        String clip = EsUiTest.firstRef(ClipResource.INSTANCE, null);
        if (clip != null) {
            ESGameTestHelpers.setOption(sequence, "clip", clip);
        }
        if (output != null) {
            ESGameTestHelpers.wire(main.graphModel, sequence, "pose", output, "result");
        }

        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        String source = EsUiTest.firstRef(SourceModelResource.INSTANCE, "fox");
        blueprint.setPreviewSource(source == null ? "" : source);
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Speed");
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Blend");
        blueprint.renameVariable(blueprint.addVariable(VarType.VECTOR), "Velocity");
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "GroundSpeed");
        // a width the editor was never written for, registered the way a mod would
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Echo");
        blueprint.renameVariable(blueprint.addVariable(customVector4()), "Custom4");
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "Custom4Length");
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "MoverSpeed");
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "OwnSpeed");

        var event = blueprint.eventGraph().graphModel;
        NodeModel getSpeed = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class,
                new Vector2f(-620, 260));
        ESGameTestHelpers.setOption(getSpeed, "var", "Speed");
        NodeModel interp = ESGameTestHelpers.addNode(event, EsEventNodes.InterpTo.class,
                new Vector2f(-260, 240));
        NodeModel set = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(120, 0));
        ESGameTestHelpers.setOption(set, "var", "Blend");
        ESGameTestHelpers.wire(event, getSpeed, "out", interp, "target");
        ESGameTestHelpers.wire(event, interp, "out", set, "value");
        // the execution wire off the entry event is what makes the Set actually run
        NodeModel entry = findNode(event, EsEventNodes.Entry.class);
        if (entry != null) {
            ESGameTestHelpers.wire(event, entry, "next", set, "trigger");
        }

        // Vector variable -> Length -> scalar variable. This is the shape a locomotion graph
        // actually has, and it is also the shape that crashed: a VECTOR input pin builds a
        // constant editor, which dereferenced a default the type never declared.
        NodeModel getVelocity = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class,
                new Vector2f(-620, 560));
        ESGameTestHelpers.setOption(getVelocity, "var", "Velocity");
        NodeModel length = ESGameTestHelpers.addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Length.class,
                new Vector2f(-260, 560));
        NodeModel setSpeed = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(120, 560));
        ESGameTestHelpers.setOption(setSpeed, "var", "GroundSpeed");
        ESGameTestHelpers.wire(event, getVelocity, "out", length, "in");
        ESGameTestHelpers.wire(event, length, "out", setSpeed, "value");
        // second link in the execution chain — without it the node exists but never runs
        ESGameTestHelpers.wire(event, set, "next", setSpeed, "trigger");
        // and one deliberately UNWIRED vector node: the literal thing an author does first, and
        // the exact case that used to take the whole screen down with an NPE
        ESGameTestHelpers.addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Length.class, new Vector2f(-260, 800));

        // The same chain over the registered width-4 type. There is only ONE getter node now and it
        // types its pin from the VARIABLE, which is the whole point — and Length reads however many
        // components arrive, because the operation is width-polymorphic and the pin type is not.
        NodeModel getCustom = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class,
                new Vector2f(-620, 1040));
        ESGameTestHelpers.setOption(getCustom, "var", "Custom4");
        NodeModel custom4Length = ESGameTestHelpers.addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Length.class,
                new Vector2f(-260, 1040));
        NodeModel setCustom = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(120, 1040));
        ESGameTestHelpers.setOption(setCustom, "var", "Custom4Length");
        ESGameTestHelpers.wire(event, getCustom, "out", custom4Length, "in");
        ESGameTestHelpers.wire(event, custom4Length, "out", setCustom, "value");
        ESGameTestHelpers.wire(event, setSpeed, "next", setCustom, "trigger");

        // Get(Echo) -> Set(Echo): the one shape where a retype changes BOTH ends of a wire at once,
        // which is where the framework's park-and-revive dance can strand a wire on a red
        // placeholder that nothing ever revisits.
        NodeModel getEcho = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class,
                new Vector2f(-620, 1300));
        ESGameTestHelpers.setOption(getEcho, "var", "Echo");
        NodeModel setEcho = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(120, 1300));
        ESGameTestHelpers.setOption(setEcho, "var", "Echo");
        ESGameTestHelpers.wire(event, getEcho, "out", setEcho, "value");
        ESGameTestHelpers.wire(event, setCustom, "next", setEcho, "trigger");

        // The movement nodes, and the pin type nothing else in this project has: a wire whose
        // value is an OBJECT rather than a bundle of floats. Three separate things can only fail
        // here — minting a TypeHandle for an interface, building a node UI for a pin with no inline
        // editor behind it, and the wire surviving the asset round trip — and every one of them is
        // invisible to a GameTest, which never builds a pin.
        //
        // Also the shape an author writes: ask which mover this graph is about, then read it.
        NodeModel owningMover = GraphAuthoring.addFunction(event, AnimationBlueprintRun.class,
                "getOwningMovement", new Vector2f(520, 260));
        NodeModel moverSpeed = GraphAuthoring.addFunction(event, MovementComponent.class, "getGroundSpeed",
                new Vector2f(880, 260));
        NodeModel setMoverSpeed = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(1240, 260));
        ESGameTestHelpers.setOption(setMoverSpeed, "var", "MoverSpeed");
        ESGameTestHelpers.wire(event, owningMover, MemberNodes.RESULT, moverSpeed, ScriptTargets.PORT);
        ESGameTestHelpers.wire(event, moverSpeed, MemberNodes.RESULT, setMoverSpeed, "value");
        ESGameTestHelpers.wire(event, setEcho, "next", setMoverSpeed, "trigger");
        // and one with its target left unwired, which reads nothing — the pin has no default (doc 14 §7.4.3). Kept in
        // the fixture so the editor is exercised drawing a bare object pin, a different UI path from a wired one
        NodeModel loneSpeed = GraphAuthoring.addFunction(event, MovementComponent.class, "getGroundSpeed",
                new Vector2f(880, 560));
        NodeModel setLoneSpeed = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(1240, 560));
        ESGameTestHelpers.setOption(setLoneSpeed, "var", "OwnSpeed");
        ESGameTestHelpers.wire(event, loneSpeed, MemberNodes.RESULT, setLoneSpeed, "value");
        ESGameTestHelpers.wire(event, setMoverSpeed, "next", setLoneSpeed, "trigger");

        // And the same object pin arriving from the OTHER direction: a variable that holds a mover
        // (doc 14 §7.4). The node-derived pin above proves a TypeHandle can be minted for an
        // interface; this proves the variable table can produce one, which is a different code path
        // entirely — the pin type comes from VarType.valueClass() rather than from a field's
        // declared type, and the two have to agree or the wire below cannot be drawn at all.
        var mount = blueprint.addVariable(
                com.lowdragmc.entitystudio.runtime.animation.EsVarTypes.MOVEMENT);
        blueprint.renameVariable(mount, "Mount");
        blueprint.renameVariable(blueprint.addVariable(VarType.FLOAT), "MountSpeed");
        blueprint.refreshVariableTypedNodes();

        NodeModel getMount = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class,
                new Vector2f(520, 560));
        ESGameTestHelpers.setOption(getMount, "var", "Mount");
        NodeModel mountSpeed = GraphAuthoring.addFunction(event, MovementComponent.class, "getGroundSpeed",
                new Vector2f(880, 860));
        NodeModel setMountSpeed = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(1240, 860));
        ESGameTestHelpers.setOption(setMountSpeed, "var", "MountSpeed");
        ESGameTestHelpers.wire(event, getMount, "out", mountSpeed, ScriptTargets.PORT);
        ESGameTestHelpers.wire(event, mountSpeed, MemberNodes.RESULT, setMountSpeed, "value");
        ESGameTestHelpers.wire(event, setLoneSpeed, "next", setMountSpeed, "trigger");

        EsUiTest.addAndOpen(ctx, AnimationBlueprintResource.INSTANCE, "AutoTestEvent",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));
    }

    /** SM node → { Entry → Idle → Walk }, wired to Output Pose — the same shape the GameTests build. */
    public static void createAndOpenStateMachine(TestContext ctx) {
        AnimGraph main = new AnimGraph(true);
        var model = main.graphModel;

        AnimStateMachineGraph stateMachine = new AnimStateMachineGraph(true);
        model.addLocalSubgraph(stateMachine.graphModel);
        var smNode = model.createNodeWithType(StateMachineNodeModel.class, "Locomotion",
                new Vector2f(-40, 0), null, node -> node.setLocalSubgraph(stateMachine.graphModel),
                SpawnFlags.DEFAULT);
        smNode.defineNode();
        NodeModel output = findNode(model, OutputPoseEditorNode.class);
        if (output != null) {
            ESGameTestHelpers.wire(model, smNode, "pose", output, "result");
        }

        var smModel = (AnimStateMachineGraphModel) stateMachine.graphModel;
        // Walk sits BELOW-right of Idle on purpose: the graph inspector docks over the canvas's
        // top-right corner, and transition markers sit at the midpoint of the pair — put them up
        // there and whether a click lands is a coin flip against the panel.
        NodeModel idle = addState(smModel, "Idle", new Vector2f(-60, 20));
        NodeModel walk = addState(smModel, "Walk", new Vector2f(220, 200));
        NodeModel entry = findNode(smModel, EntryEditorNode.class);
        if (entry != null) {
            ESGameTestHelpers.wire(smModel, entry, "out", idle, "in");
        }
        // Idle→Walk once and Walk→Idle twice: the case the shared-line layout exists for — one
        // marker on one side of the line, two stepped along the other.
        ESGameTestHelpers.wire(smModel, idle, "out", walk, "in");
        ESGameTestHelpers.wire(smModel, walk, "out", idle, "in");
        ESGameTestHelpers.wire(smModel, walk, "out", idle, "in");

        EsUiTest.addAndOpen(ctx, AnimationBlueprintResource.INSTANCE, "AutoTestSM",
                AnimationBlueprintResource.INSTANCE.serializeBlueprint(new AnimationBlueprint(main)));
    }

    /**
     * Adds a state machine with one Idle→Walk transition to the blueprint that is <b>already open</b>.
     *
     * <p>Separate from {@link #createAndOpenStateMachine}, which builds a blueprint of its own: a
     * transition's blend profile is picked off the rig the blueprint is authored against, so testing
     * that pane needs a state machine in a blueprint that already HAS a rig — not a fresh one.
     */
    public static void addStateMachineToOpenBlueprint(TestContext ctx) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        if (view == null) {
            throw new IllegalStateException("no blueprint editor is open");
        }
        var model = (CustomGraphModelImpl) view.blueprint().mainGraph().graphModel;
        AnimStateMachineGraph stateMachine = new AnimStateMachineGraph(true);
        model.addLocalSubgraph(stateMachine.graphModel);
        var smNode = model.createNodeWithType(StateMachineNodeModel.class, "Locomotion",
                new Vector2f(-40, 0), null, node -> node.setLocalSubgraph(stateMachine.graphModel),
                SpawnFlags.DEFAULT);
        smNode.defineNode();

        var smModel = (AnimStateMachineGraphModel) stateMachine.graphModel;
        NodeModel idle = addState(smModel, "Idle", new Vector2f(-60, 20));
        NodeModel walk = addState(smModel, "Walk", new Vector2f(220, 200));
        NodeModel entry = findNode(smModel, EntryEditorNode.class);
        if (entry != null) {
            ESGameTestHelpers.wire(smModel, entry, "out", idle, "in");
        }
        ESGameTestHelpers.wire(smModel, idle, "out", walk, "in");
    }

    /**
     * Saves a blueprint whose Speed variable drives a walk↔run blend, so the in-world entity has
     * something whose output visibly tracks a derived parameter. Returns its reference.
     */
    public static String createWalkRunBlueprint() {
        List<String> clips = locomotionClips();
        if (clips.size() < 3) {
            throw new IllegalStateException("expected the fox's 3 locomotion clips, got " + clips);
        }
        AnimGraph main = new AnimGraph(true);
        var model = main.graphModel;
        NodeModel output = findNode(model, OutputPoseEditorNode.class);
        NodeModel blend = ESGameTestHelpers.addNode(model, BlendEditorNode.class);
        NodeModel walk = AnimAssetNodes.createSequencePlayer(model, clips.get(1), new Vector2f(-160, -40));
        NodeModel run = AnimAssetNodes.createSequencePlayer(model, clips.get(2), new Vector2f(-160, 40));

        AnimationBlueprint blueprint = new AnimationBlueprint(main);
        var speed = blueprint.addVariable(VarType.FLOAT);
        blueprint.renameVariable(speed, SPEED_VAR);
        NodeModel getSpeed = AbpVariableNodes.create(model, speed, new Vector2f(-320, 0), false);
        wire(model, walk, "pose", blend, "a");
        wire(model, run, "pose", blend, "b");
        wire(model, getSpeed, "out", blend, "alpha");
        wire(model, blend, "pose", output, "result");

        addRealisticEventGraph(blueprint);

        IResourceProvider<CompoundTag> provider = EsUiTest.fileProvider(AnimationBlueprintResource.INSTANCE);
        if (provider == null) {
            throw new IllegalStateException("no writable provider for animation blueprints");
        }
        IResourcePath path = provider.createSubPath("Locomotion");
        provider.addResource(path, AnimationBlueprintResource.INSTANCE.serializeBlueprint(blueprint));
        return path.getPathWithType();
    }

    /**
     * A locomotion Event Graph of the size a real one has.
     *
     * <p>The benchmark previously ran a blueprint with <b>no</b> Event Graph at all, so what it
     * reported was the cost of checking whether one existed: a floor, not a load. A number like that
     * is worse than no number, because it reads as evidence that the Event Graph is free.
     *
     * <p>What this computes is what a locomotion graph actually computes: speed from the velocity
     * vector, facing-relative direction, two eased values, and a branch choosing between a grounded
     * and an airborne treatment. It is also a mixed graph on purpose — ES's vector and parameter
     * nodes wired straight into KilaGraph's {@code Branch} and {@code Trig} — because that mixing is
     * the whole point of the Event Graph being a blueprint.
     */
    private static void addRealisticEventGraph(AnimationBlueprint blueprint) {
        declare(blueprint, VarType.VECTOR, "Velocity");
        declare(blueprint, VarType.FLOAT, "Facing");
        declare(blueprint, VarType.BOOL, "Grounded");
        declare(blueprint, VarType.FLOAT, "Direction");
        declare(blueprint, VarType.FLOAT, "SmoothedSpeed");
        declare(blueprint, VarType.FLOAT, "BlendSpeed");
        declare(blueprint, VarType.FLOAT, "Lean");

        var event = blueprint.eventGraph().graphModel;
        NodeModel entry = findNode(event, EsEventNodes.Entry.class);
        NodeModel readMovement = readMovementIntoVariables(event, entry);

        // speed = length(flatten(velocity))
        NodeModel getVelocity = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class,
                new Vector2f(-900, 0));
        ESGameTestHelpers.setOption(getVelocity, "var", "Velocity");
        NodeModel flatten = ESGameTestHelpers.addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Flatten.class,
                new Vector2f(-700, 0));
        ESGameTestHelpers.wire(event, getVelocity, "out", flatten, "in");
        NodeModel speedLength = ESGameTestHelpers.addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Length.class,
                new Vector2f(-520, 0));
        ESGameTestHelpers.wire(event, flatten, "out", speedLength, "in");

        NodeModel smoothSpeed = ESGameTestHelpers.addNode(event, EsEventNodes.InterpTo.class,
                new Vector2f(-340, 0));
        ESGameTestHelpers.wire(event, speedLength, "out", smoothSpeed, "target");
        NodeModel setSmoothed = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(-140, 0));
        ESGameTestHelpers.setOption(setSmoothed, "var", "SmoothedSpeed");
        ESGameTestHelpers.wire(event, smoothSpeed, "out", setSmoothed, "value");
        ESGameTestHelpers.wire(event, readMovement, "next", setSmoothed, "trigger");

        // A blueprint-owned variable, not the Speed the blend space reads. That one is written by
        // readMovementIntoVariables straight from the mover; a second, smoothed number writing over
        // it would make the world scenario's assertion test this graph instead — and silently,
        // because a smoothed speed looks entirely plausible next to a real one.
        NodeModel setSpeed = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(60, 0));
        ESGameTestHelpers.setOption(setSpeed, "var", "BlendSpeed");
        ESGameTestHelpers.wire(event, smoothSpeed, "out", setSpeed, "value");
        ESGameTestHelpers.wire(event, setSmoothed, "next", setSpeed, "trigger");

        // direction = wrap(yaw_between(facing, velocity)) — the derivation that used to be Java
        NodeModel getFacing = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class,
                new Vector2f(-1080, 220));
        ESGameTestHelpers.setOption(getFacing, "var", "Facing");
        NodeModel facingSin = GraphAuthoring.addFunction(event, MathLibrary.class, "degSin",
                new Vector2f(-980, 300));
        ESGameTestHelpers.wire(event, getFacing, "out", facingSin, "degrees");
        NodeModel facingCos = GraphAuthoring.addFunction(event, MathLibrary.class, "degCos",
                new Vector2f(-980, 360));
        ESGameTestHelpers.wire(event, getFacing, "out", facingCos, "degrees");
        NodeModel makeFacing = ESGameTestHelpers.addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.Make.class,
                new Vector2f(-900, 220));
        ESGameTestHelpers.wire(event, facingSin, MemberNodes.RESULT, makeFacing, "x");
        ESGameTestHelpers.wire(event, facingCos, MemberNodes.RESULT, makeFacing, "z");

        NodeModel yawBetween = ESGameTestHelpers.addNode(event, com.lowdragmc.kilagraph.blueprint.nodes.vector.VectorNodes.YawBetween.class,
                new Vector2f(-700, 220));
        ESGameTestHelpers.wire(event, makeFacing, "out", yawBetween, "from");
        ESGameTestHelpers.wire(event, flatten, "out", yawBetween, "to");
        NodeModel wrapped = GraphAuthoring.addFunction(event, MathLibrary.class, "normalizeAxis",
                new Vector2f(-520, 220));
        ESGameTestHelpers.wire(event, yawBetween, "out", wrapped, "angle");
        NodeModel setDirection = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(-140, 220));
        ESGameTestHelpers.setOption(setDirection, "var", "Direction");
        ESGameTestHelpers.wire(event, wrapped, MemberNodes.RESULT, setDirection, "value");
        ESGameTestHelpers.wire(event, setSpeed, "next", setDirection, "trigger");

        // grounded decides how the lean is treated: one arm eases, the other snaps to zero
        NodeModel getGrounded = ESGameTestHelpers.addNode(event, EsEventNodes.GetVariable.class,
                new Vector2f(-520, 440));
        ESGameTestHelpers.setOption(getGrounded, "var", "Grounded");
        NodeModel branch = ESGameTestHelpers.addNode(event, BranchNode.class, new Vector2f(-340, 440));
        ESGameTestHelpers.wire(event, getGrounded, "out", branch, "cond");
        ESGameTestHelpers.wire(event, setDirection, "next", branch, "in");

        NodeModel leanGround = ESGameTestHelpers.addNode(event, EsEventNodes.InterpTo.class,
                new Vector2f(-140, 400));
        ESGameTestHelpers.wire(event, wrapped, MemberNodes.RESULT, leanGround, "target");
        NodeModel setLeanGround = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(60, 400));
        ESGameTestHelpers.setOption(setLeanGround, "var", "Lean");
        ESGameTestHelpers.wire(event, leanGround, "out", setLeanGround, "value");
        ESGameTestHelpers.wire(event, branch, "trueExec", setLeanGround, "trigger");

        NodeModel setLeanAir = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(60, 500));
        ESGameTestHelpers.setOption(setLeanAir, "var", "Lean");
        ESGameTestHelpers.wire(event, branch, "falseExec", setLeanAir, "trigger");
    }

    /**
     * The variable the walk↔run blend reads. A plain name, because there is no registry of blessed
     * ones any more: what feeds it is the wiring below, in the graph, where an author can see it.
     */
    public static final String SPEED_VAR = "Speed";

    /**
     * <b>Where the graph's movement numbers come from</b>, and the reason the derived half of
     * {@code AnimContext} could be deleted.
     *
     * <p>{@code Get Owning Movement} once, feeding three readers — which is the pattern the member
     * exists for: resolve the mover as a value, and every question after it is visibly about the
     * same object. Before this, {@code Velocity} and {@code Grounded} were declared here, read by
     * the graph below, and <b>written by nothing</b>: the "realistic" event graph was easing a
     * length of the zero vector and branching on a constant false. It looked realistic and measured
     * almost nothing.
     *
     * @return the last node in the exec chain, for the caller to continue from
     */
    private static NodeModel readMovementIntoVariables(CustomGraphModelImpl event, NodeModel entry) {
        NodeModel owning = GraphAuthoring.addFunction(event, AnimationBlueprintRun.class, "getOwningMovement",
                new Vector2f(-1300, -260));

        NodeModel velocity = GraphAuthoring.addFunction(event, MovementComponent.class, "getVelocity",
                new Vector2f(-1100, -320));
        ESGameTestHelpers.wire(event, owning, MemberNodes.RESULT, velocity, ScriptTargets.PORT);
        NodeModel setVelocity = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(-900, -320));
        ESGameTestHelpers.setOption(setVelocity, "var", "Velocity");
        ESGameTestHelpers.wire(event, velocity, MemberNodes.RESULT, setVelocity, "value");
        ESGameTestHelpers.wire(event, entry, "next", setVelocity, "trigger");

        NodeModel speed = GraphAuthoring.addFunction(event, MovementComponent.class, "getGroundSpeed",
                new Vector2f(-1100, -240));
        ESGameTestHelpers.wire(event, owning, MemberNodes.RESULT, speed, ScriptTargets.PORT);
        NodeModel setSpeed = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(-900, -240));
        ESGameTestHelpers.setOption(setSpeed, "var", SPEED_VAR);
        ESGameTestHelpers.wire(event, speed, MemberNodes.RESULT, setSpeed, "value");
        ESGameTestHelpers.wire(event, setVelocity, "next", setSpeed, "trigger");

        NodeModel grounded = GraphAuthoring.addFunction(event, CharacterMovementComponent.class, "isGrounded",
                new Vector2f(-1100, -160));
        ESGameTestHelpers.wire(event, owning, MemberNodes.RESULT, grounded, ScriptTargets.PORT);
        NodeModel setGrounded = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(-900, -160));
        ESGameTestHelpers.setOption(setGrounded, "var", "Grounded");
        ESGameTestHelpers.wire(event, grounded, MemberNodes.RESULT, setGrounded, "value");
        ESGameTestHelpers.wire(event, setSpeed, "next", setGrounded, "trigger");

        NodeModel yaw = GraphAuthoring.addFunction(event, MovementComponent.class, "getActorYaw",
                new Vector2f(-1100, -80));
        ESGameTestHelpers.wire(event, owning, MemberNodes.RESULT, yaw, ScriptTargets.PORT);
        NodeModel setFacing = ESGameTestHelpers.addNode(event, EsEventNodes.SetVariable.class,
                new Vector2f(-900, -80));
        ESGameTestHelpers.setOption(setFacing, "var", "Facing");
        ESGameTestHelpers.wire(event, yaw, MemberNodes.RESULT, setFacing, "value");
        ESGameTestHelpers.wire(event, setGrounded, "next", setFacing, "trigger");
        return setFacing;
    }

    private static void declare(AnimationBlueprint blueprint, VarType type, String name) {
        blueprint.renameVariable(blueprint.addVariable(type), name);
    }

    /**
     * A clip whose root motion actually goes somewhere, preferring amy's own.
     *
     * <p>Checked rather than assumed: the extraction is an import-time step and a clip that was
     * imported with it off carries a null track. Falling back to a scan means this keeps working on
     * a library that does not have amy at all, and returning null when nothing travels lets the
     * scenario fail saying "no clip in this library travels" rather than "root motion is broken".
     */
    @Nullable
    private static String travellingClip() {
        String preferred = clipRef("Armature_mixamo.com_Layer0");
        if (preferred != null && travels(preferred)) {
            return preferred;
        }
        for (var entry : AssetLookup.listRefs(ClipResource.INSTANCE)) {
            if (travels(entry.getKey())) {
                return entry.getKey();
            }
        }
        return null;
    }

    /** Whether this clip's extracted root motion covers any ground at all. */
    private static boolean travels(String ref) {
        var clip = AssetLookup.findByRef(ClipResource.INSTANCE, ref);
        var motion = clip == null ? null : clip.rootMotion();
        if (motion == null) {
            return false;
        }
        // the whole cycle's displacement, start to end — a walk that returns to where it began
        // would be a walk with no travel to drive anything with
        var travelled = motion.samplePosition(clip.duration(), new org.joml.Vector3f())
                .sub(motion.samplePosition(0f, new org.joml.Vector3f()));
        return travelled.length() > 0.05f;
    }

    // ---- prefabs ----

    /**
     * The in-world subject: the fox's geometry plus an Animation Blueprint component naming <b>no</b>
     * blueprint.
     *
     * <p>Which blueprint it plays is left for the server to say, so the spawn exercises replication
     * component-state replication doing real work rather than restating what the asset contained.
     * It is also the authoring path a user takes: an import gives you a prefab with a clip on it, and
     * swapping that for a graph is an edit to the prefab.
     */
    public static ResourceLocation createSubjectPrefab() {
        ESObject root = importFox("Subject");
        AnimationComponent clip = root.getComponent(AnimationComponent.class);
        AnimationBlueprintComponent blueprint = new AnimationBlueprintComponent();
        if (clip != null) {
            // one pose source per object, and the graph inherits the rig the import wired the clip to
            blueprint.setSkeletonRef(clip.skeletonRef());
            blueprint.copyRigFrom(clip);
            root.removeComponent(clip);
        }
        // a crowd, which is what URO is for — opted in, as Unreal's is (off by default there and here)
        blueprint.setUpdateRateOptimization(true);
        root.addComponent(blueprint);
        // The subject moves, so its prefab carries a mover. That is the whole of "make it move
        // properly" now — there is no `/es movement <profile>` and no field on the entity to install
        // one into. Attaching this prefab is what gives the entity movement, exactly as attaching it
        // is what gives the entity a body and an animation graph.
        root.addComponent(new com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent());
        // and the stand-in for an AI, at zero until /es walk asks for a speed. It is a component on
        // the prefab because that is the only way anything drives a mover — there is no field on an
        // entity that means "walk forward" any more.
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());
        return writePrefab("Subject", root);
    }

    /** Where the scenario stashes the player-driving prefab it wrote. */
    public static final String PLAYER_PREFAB = "es.player_prefab";

    /**
     * <b>A prefab that makes whoever wears it drive themselves.</b>
     *
     * <p>Three components and nothing else: a mover, a script that says what the keys mean, and a
     * declaration of which key set is live. That is the whole of "the player is EntityStudio's now"
     * — there is no player class, no possession record and no special case in the movement code.
     * Mounting this with a policy that drives the host is the switch; taking it off gives the player
     * back to vanilla.
     *
     * <p>⚠️ <b>The script and the context are not optional.</b> An input component with no script
     * contributes nothing at all, so a prefab that has only the first two components mounts fine,
     * predicts fine, reports a mover — and never moves. That is what this fixture was for one
     * commit, and every movement assertion below it went red at once with no clue which end was
     * wrong. They come from {@link InputExample}, which is the same builder the shipped character
     * uses, so what this fixture exercises and what a player gets cannot drift apart.
     *
     * <p>No mesh and no graph on purpose: this one exists so a movement assertion cannot be blamed
     * on a rig. The character prefab that gets drawn is a different asset with the same components.
     */
    public static ResourceLocation createPlayerPrefab() {
        var input = playerControls();
        ESObject root = new ESObject("PlayerControl");
        root.addComponent(new com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent());
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent());
        // Unreal's AController: what turns the view and what holds the two input locks. The input
        // component binds actions; this is what an action asking to look is asking.
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
        var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
        script.setScriptRef(input.scriptRef());
        root.addComponent(script);
        var controls = new com.lowdragmc.entitystudio.runtime.input.InputContextComponent();
        controls.setContextRef(input.contextRef());
        root.addComponent(controls);
        return writePrefab("PlayerControl", root);
    }

    public static final String NO_FLY_PREFAB = "es.no_fly_prefab";

    /**
     * <b>The same controls with the flight toggle taken out</b> — a body that cannot fly however
     * creative the player is.
     *
     * <p>This is the fixture doc 28 §4's claim lives or dies on. Everything else about it is
     * {@link #createPlayerPrefab()}: the same mover, the same script, the same context. The one
     * difference is the binding, and if creative flight still worked with it gone then the toggle
     * would not really have moved out of vanilla.
     */
    public static ResourceLocation createNoFlyPrefab() {
        var input = playerControls();
        ESObject root = new ESObject("NoFlyControl");
        root.addComponent(new com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent());
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent());
        // Unreal's AController: what turns the view and what holds the two input locks. The input
        // component binds actions; this is what an action asking to look is asking.
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
        var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
        script.setScriptRef(input.scriptRef());
        root.addComponent(script);
        var controls = new com.lowdragmc.entitystudio.runtime.input.InputContextComponent();
        controls.setContextRef(noFlyContextRef());
        root.addComponent(controls);
        return writePrefab("NoFlyControl", root);
    }

    /** The player's context with every {@code es_toggle_fly} binding removed, written once. */
    private static String noFlyContextRef() {
        if (noFlyContext == null) {
            var context = com.lowdragmc.entitystudio.runtime.input.InputCodecs.readContext(
                    com.lowdragmc.entitystudio.runtime.input.InputCodecs.writeContext(
                            com.lowdragmc.entitystudio.runtime.input.BuiltinInputs.context(
                                    com.lowdragmc.entitystudio.runtime.input.BuiltinInputs.DEFAULT_CONTROLS)));
            context.bindings().removeIf(binding -> com.lowdragmc.entitystudio.runtime.input
                    .BuiltinInputs.TOGGLE_FLY.equals(binding.mapping().actionId()));
            noFlyContext = com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset(
                    com.lowdragmc.entitystudio.gui.editor.resource.InputContextResource.INSTANCE,
                    "NoFlyControls", context);
        }
        return noFlyContext;
    }

    @Nullable
    private static String noFlyContext;

    public static final String BODY_PREFAB = "es.body_prefab";

    /** The standing box the body-shape fixture wears — taller than any player. */
    public static final float BODY_STANDING_HEIGHT = 2.6f;
    public static final float BODY_STANDING_EYE = 2.3f;
    /** Its crouch: lower, but nothing like vanilla's 1.5, so a vanilla crouch cannot pass for ours. */
    public static final float BODY_CROUCH_HEIGHT = 2.0f;
    public static final float BODY_CROUCH_EYE = 1.8f;

    /**
     * {@link #createPlayerPrefab()} plus a {@code body_shape}: the same controls, on a body that is
     * not player-sized (doc 28 §3).
     *
     * <p>Every number here is deliberately unlike the vanilla player's table
     * ({@code Player.POSES}: 1.8 standing, 1.5 crouching), so an assertion that the player wears
     * <i>these</i> cannot be satisfied by vanilla having decided the pose on its own.
     */
    public static ResourceLocation createBodyShapePrefab() {
        var input = playerControls();
        ESObject root = new ESObject("BodyControl");
        root.addComponent(new com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent());
        root.addComponent(new com.lowdragmc.entitystudio.runtime.body.BodyShapeComponent()
                .set(com.lowdragmc.entitystudio.core.movement.Stance.STANDING, 1.0f,
                        BODY_STANDING_HEIGHT, BODY_STANDING_EYE)
                .set(com.lowdragmc.entitystudio.core.movement.Stance.CROUCHING, 1.0f,
                        BODY_CROUCH_HEIGHT, BODY_CROUCH_EYE));
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.PlayerInputComponent());
        // Unreal's AController: what turns the view and what holds the two input locks. The input
        // component binds actions; this is what an action asking to look is asking.
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.ControllerComponent());
        var script = new com.lowdragmc.entitystudio.runtime.script.ScriptComponent();
        script.setScriptRef(input.scriptRef());
        root.addComponent(script);
        var controls = new com.lowdragmc.entitystudio.runtime.input.InputContextComponent();
        controls.setContextRef(input.contextRef());
        root.addComponent(controls);
        return writePrefab("BodyControl", root);
    }

    /**
     * What {@link #createCameraPrefab} built, for the caller to author: the arm, the lens's object — a
     * child of the arm's, so it hangs off the end — and the lens.
     */
    public record CameraRig(SpringArmComponent arm, ESObject lens, CameraComponent camera) {
    }

    /**
     * A prefab whose only content is a camera — the third-person template's two parts, a
     * {@link SpringArmComponent} on an object of its own and a {@link CameraComponent} on a child of
     * it — authored by the caller.
     *
     * <p>⚠️ <b>No mover and no input on purpose.</b> The camera layer is a client-side reader of an
     * authored asset and touches nothing else; a fixture that also drove the body would let "the
     * camera moved" pass because the <i>player</i> moved, which is the one way this could look like
     * it works while doing nothing.
     */
    public static ResourceLocation createCameraPrefab(String name, Consumer<CameraRig> authored) {
        return createCameraPrefab(name, null, authored);
    }

    /**
     * @param pivot where to put the arm's object, in the prefab's own space, or null to leave it where
     *              it was made — which leaves the arm's pivot on vanilla's eyes, and is therefore what
     *              "the camera is where vanilla would put it" looks like.
     *              <p>⚠️ A camera-only prefab records no unit height, so
     *              {@code PrefabInstance.hostScale} is 1 and these numbers are blocks. A fixture
     *              that also carried a mesh would be authoring in model units.
     */
    public static ResourceLocation createCameraPrefab(String name, @Nullable Vector3f pivot,
                                                      Consumer<CameraRig> authored) {
        ESObject root = new ESObject("CameraOnly");
        ESObject boom = new ESObject("CameraBoom");
        if (pivot != null) {
            boom.transform().localPosition(new Vector3f(pivot));
        }
        root.addChild(boom);
        SpringArmComponent arm = boom.addComponent(new SpringArmComponent());
        ESObject lens = new ESObject("Camera");
        boom.addChild(lens);
        CameraComponent camera = lens.addComponent(new CameraComponent());
        authored.accept(new CameraRig(arm, lens, camera));
        return writePrefab(name, root);
    }

    /**
     * A prefab whose only content is a camera with <b>no</b> arm — on the root, or on a child at
     * {@code at} — authored by the caller: vanilla's own arm in third person, the eyes in first.
     */
    public static ResourceLocation createBareCameraPrefab(String name, @Nullable Vector3f at,
                                                          Consumer<CameraComponent> authored) {
        ESObject root = new ESObject("CameraOnly");
        ESObject carrier = root;
        if (at != null) {
            carrier = new ESObject("Camera");
            carrier.transform().localPosition(new Vector3f(at));
            root.addChild(carrier);
        }
        authored.accept(carrier.addComponent(new CameraComponent()));
        return writePrefab(name, root);
    }

    /** The actions, context and script the player prefab points at. */
    @Nullable
    private static com.lowdragmc.entitystudio.gui.editor.example.InputExample.Built playerControls;

    /**
     * Built once per process.
     *
     * <p>⚠️ <b>Every build writes fresh assets into the library</b>, under names the browser has
     * disambiguated — so a second scenario calling this would leave a second copy of five actions, a
     * context and a script behind, and the prefab would point at whichever was last. The multi-client
     * fixtures already learned this ({@code MpInputAssets}); this is the same memo for the same
     * reason, and it is also what lets {@link #playerContextRef()} name a stable asset.
     */
    private static com.lowdragmc.entitystudio.gui.editor.example.InputExample.Built playerControls() {
        if (playerControls == null) {
            playerControls = com.lowdragmc.entitystudio.gui.editor.example.InputExample
                    .build("PlayerControl");
        }
        return playerControls;
    }

    /**
     * The input context the player prefab declares — what the client's stack should be holding while
     * it is mounted, and nothing at all once it is not.
     *
     * <p>Empty before {@link #createPlayerPrefab()} has run, which a scenario asserting on it should
     * treat as a failure rather than as "no context": an empty reference matches nothing pushed, so a
     * check written against it would pass for the wrong reason.
     */
    public static String playerContextRef() {
        return playerControls == null ? "" : playerControls.contextRef();
    }

    /**
     * A prefab built from the fox, under a name of its own.
     *
     * <p>{@code PrefabTest}, not {@code Fox}, because the import already writes {@code fox.esprefab}
     * (doc 17 Q2) and this filesystem is case-insensitive: writing "Fox" replaced the real one, and
     * the next scenario then spawned entities against a test-shaped tree.
     */
    public static ResourceLocation createPrefabFromFox() {
        ESObject root = importFox("PrefabTest");
        // Driven by possession and by the prediction and swim scenarios, so it carries a mover —
        // which is now the only way an entity has one.
        root.addComponent(new com.lowdragmc.entitystudio.runtime.movement.CharacterMovementComponent());
        // and the stand-in for an AI, at zero until /es walk asks for a speed. It is a component on
        // the prefab because that is the only way anything drives a mover — there is no field on an
        // entity that means "walk forward" any more.
        root.addComponent(new com.lowdragmc.entitystudio.runtime.control.WalkForwardComponent());
        return writePrefab("PrefabTest", root);
    }

    /**
     * The fox with an FX Player on a child object, playing the user's test effect on enable and
     * looping — the in-world half of {@code es_fx_player}: a prefab the integrated server loads too.
     */
    public static ResourceLocation createFxPlayerPrefab() {
        ESObject root = importFox("FxSubject");
        ESObject emitter = new ESObject("Emitter");
        root.addChild(emitter);
        emitter.transform().localPosition().set(0f, 1f, 0f);
        var player = new PhotonFxPlayerComponent();
        player.setFx("photon:test");
        player.setLoop(true);   // fifty ticks of particles, again and again: alive whenever a check asks
        emitter.addComponent(player);
        return writePrefab("FxSubject", root);
    }

    /**
     * A body carrying <b>one of each shape</b> — a capsule, a box and a sphere.
     *
     * <p>⚠️ All three on purpose. Each is a separate piece of hand-written geometry — the capsule's
     * two rings and four cap arcs, the box's twelve edges, the sphere's three great circles — and
     * until this carried all of them the in-world outline had only ever drawn a capsule, leaving the
     * other two written and never once executed.
     *
     * <p>No model and no mover: an import brings its own scale (the fox's shrank a one-block offset
     * to two centimetres and made an assertion about the volume's height a lie), and a body that
     * walked away would make a pixel count depend on where it walked. What this is for is the lines
     * <i>we</i> draw, which need no mesh to hang off.
     */
    public static ResourceLocation createColliderPrefab() {
        ESObject root = new ESObject("ColliderSubject");
        root.addChild(volume("HurtBox", 0f, 1f, 0f, shape -> {
            shape.kind = com.lowdragmc.entitystudio.core.collision.EsShape.Kind.CAPSULE;
            shape.radius = 0.45f;
            shape.halfHeight = 0.7f;
        }));
        root.addChild(volume("HeadBox", 0.9f, 2.6f, 0f, shape -> {
            shape.kind = com.lowdragmc.entitystudio.core.collision.EsShape.Kind.BOX;
            shape.halfExtents.set(0.35f, 0.35f, 0.35f);
        }));
        root.addChild(volume("Aura", -0.9f, 2.6f, 0f, shape -> {
            shape.kind = com.lowdragmc.entitystudio.core.collision.EsShape.Kind.SPHERE;
            shape.radius = 0.5f;
        }));
        // ⚠️ One volume on the ATTACK channel, so the drawing has something that hurts to draw
        // differently from the three that can be hurt. Without it "every volume is green" would be
        // indistinguishable from "the colour says which channel it is on".
        // ⚠️ On the +Z side, which is the side {@code es_collider_outline} stands its camera on, and
        // big enough to count: behind the body it was a small ring that a frame captured a moment early
        // — before the camera had been put in place — did not contain, and "amber pixels = 0" then reads
        // as the channel's colour not working rather than as a frame arriving early.
        ESObject blade = volume("Blade", 0f, 1.6f, 0.9f, shape -> {
            shape.kind = com.lowdragmc.entitystudio.core.collision.EsShape.Kind.SPHERE;
            shape.radius = 0.5f;
        });
        // ⚠️ The type changed and the switch left on — Custom — rather than the AttackVolume preset,
        // which starts dark: this fixture is about the colour of an attack volume that is in the world.
        blade.getComponent(com.lowdragmc.entitystudio.runtime.collision.ColliderComponent.class)
                .setObjectType(com.lowdragmc.entitystudio.core.collision.CollisionChannels.ATTACK_ID);
        root.addChild(blade);
        return writePrefab("ColliderSubject", root);
    }

    /** The item this fixture puts in an {@code item_renderer}, and what a scenario looks for. */
    public static final net.minecraft.world.item.Item FIXTURE_ITEM =
            net.minecraft.world.item.Items.DIAMOND_SWORD;
    /** The state its {@code block_renderer} carries — gold, because a scenario counts its pixels. */
    public static final net.minecraft.world.level.block.Block FIXTURE_BLOCK =
            net.minecraft.world.level.block.Blocks.GOLD_BLOCK;

    /**
     * <b>One of each of the three renderers that draw the game's own geometry</b> — an item the
     * author chose, a block state, and whatever the wearer is holding.
     *
     * <p>No model and no mover, for the reason {@link #createColliderPrefab} gives: an imported rig
     * would bring a scale with it that every offset here would then be measured in.
     *
     * <p>⚠️ Spread apart, because each of these draws a unit-sized model centred on its object and
     * "the block drew" is unanswerable from a photograph of four things in the same place.
     */
    public static ResourceLocation createItemRendererPrefab() {
        ESObject root = new ESObject("ItemSubject");

        ESObject prop = new ESObject("Prop");
        prop.transform().localPosition().set(-1.2f, 1f, 0f);
        var item = new com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent();
        item.setStack(new net.minecraft.world.item.ItemStack(FIXTURE_ITEM));
        prop.addComponent(item);
        root.addChild(prop);

        ESObject carried = new ESObject("Carried");
        carried.transform().localPosition().set(1.2f, 1f, 0f);
        var block = new com.lowdragmc.entitystudio.runtime.prefab.BlockRendererComponent();
        block.setBlockState(FIXTURE_BLOCK.defaultBlockState());
        carried.addComponent(block);
        root.addChild(carried);

        ESObject hand = new ESObject("Hand");
        hand.transform().localPosition().set(0f, 2.2f, 0f);
        var worn = new com.lowdragmc.entitystudio.runtime.prefab.InventoryRendererComponent();
        worn.setSlot(com.lowdragmc.entitystudio.runtime.prefab.EntityItemSlot.MAIN_HAND);
        hand.addComponent(worn);
        root.addChild(hand);

        // ⚠️ The same item again in the OTHER display context. Everything else here is at the
        // default, so without this pair a drawer that ignored the author's choice would draw a
        // perfectly good picture.
        ESObject held = new ESObject("HeldPose");
        held.transform().localPosition().set(0f, 0.4f, 0f);
        var posed = new com.lowdragmc.entitystudio.runtime.prefab.ItemRendererComponent();
        posed.setStack(new net.minecraft.world.item.ItemStack(FIXTURE_ITEM));
        posed.setDisplayContext(net.minecraft.world.item.ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
        held.addComponent(posed);
        root.addChild(held);

        return writePrefab("ItemSubject", root);
    }

    /**
     * <b>The fox demo: locomotion, a tail that swings, and three hurt volumes.</b>
     *
     * <p>Built by {@link com.lowdragmc.entitystudio.gui.editor.example.FoxExample}, which is the
     * example an author can open rather than a fixture shape nothing else has: a blend space over
     * speed, a blueprint whose graph is {@code Blend Space → Anim Dynamics → Output Pose}, and the
     * prefab that uses them.
     *
     * <p>⚠️ A real imported rig rather than a hand-built chain, and the fox rather than anything
     * else, because the fox is the one asset in this library with a genuine chain in it:
     * {@code b_Tail01_012 → b_Tail02_013 → b_Tail03_014}. Everything a hand-built test cannot reach
     * lives in that difference — bone names with an exporter's numbering on them, a rig exported at
     * 79 units to its own height, and bones whose local axes are not the ones anybody would have
     * chosen.
     */
    public static ResourceLocation createAnimDynamicsFoxPrefab() {
        String sourceRef = EsUiTest.firstRef(SourceModelResource.INSTANCE,
                com.lowdragmc.entitystudio.gui.editor.example.FoxExample.SOURCE);
        var source = sourceRef == null ? null
                : AssetLookup.findByRef(SourceModelResource.INSTANCE, sourceRef);
        if (source == null) {
            throw new IllegalStateException("the fox source is not in the library");
        }
        return com.lowdragmc.entitystudio.gui.editor.example.FoxExample
                .install("TailSubject", source, sourceRef);
    }

    private static ESObject volume(String name, float x, float y, float z,
                                   Consumer<com.lowdragmc.entitystudio.core.collision.EsShape> shape) {
        ESObject object = new ESObject(name);
        object.transform().localPosition().set(x, y, z);
        var collider = new com.lowdragmc.entitystudio.runtime.collision.ColliderComponent();
        shape.accept(collider.shape());
        object.addComponent(collider);
        return object;
    }

    private static ESObject importFox(String name) {
        return importSource("fox", name);
    }

    /**
     * Builds the fox <b>under an existing object</b> — for a scenario that wants a skinned character
     * in the editor's open prefab, where the preview viewport will draw it.
     *
     * @return the model root that was added, so the caller can find its renderer and remove it again
     */
    public static ESObject importFoxInto(ESObject parent) {
        String sourceRef = EsUiTest.firstRef(SourceModelResource.INSTANCE, "fox");
        var source = sourceRef == null ? null
                : AssetLookup.findByRef(SourceModelResource.INSTANCE, sourceRef);
        if (source == null) {
            throw new IllegalStateException("the fox source is not in the library");
        }
        ESObject root = PrefabBuilder.instantiate(parent, source);
        if (root == null) {
            throw new IllegalStateException("PrefabBuilder produced nothing for the fox");
        }
        return root;
    }

    /** Builds a prefab tree from a source model in the library, the way an import writes one. */
    private static ESObject importSource(String sourceName, String name) {
        String sourceRef = EsUiTest.firstRef(SourceModelResource.INSTANCE, sourceName);
        var source = sourceRef == null ? null : AssetLookup.findByRef(SourceModelResource.INSTANCE, sourceRef);
        if (source == null) {
            throw new IllegalStateException("the " + sourceName + " source is not in the library");
        }
        ESObject root = PrefabBuilder.instantiate(new ESObject(name), source);
        if (root == null) {
            throw new IllegalStateException("PrefabBuilder produced nothing for " + sourceName);
        }
        // the model root IS the prefab root, exactly as an import writes it
        root.setParent(null, false);
        return root;
    }

    /**
     * <b>A high-detail character for the render bench</b>, animating in place and nothing else.
     *
     * <p>⚠️ Deliberately <i>not</i> {@link #createSubjectPrefab()}. That one carries a blend graph, a
     * realistic Event Graph, a mover and a walk driver, because it is measuring animation. This one
     * is measuring <b>drawing</b>, and a hundred-and-seventeen-bone rig evaluated through all of that
     * would make the frame CPU-bound — at which point both render paths report the same number and
     * the comparison says nothing. So it keeps exactly what the importer wired up: one looping clip
     * on the model root.
     *
     * <p>That is also enough for the thing being compared. What the two paths differ over is whether
     * the bones <i>moved</i>, not what moved them, and one clip moves them every frame.
     *
     * <p>⚠️⚠️ The clip is whichever one the importer put on the component — the first in the folder.
     * It is not checked here that it actually animates, because a fixture cannot tell a still pose
     * from a subtle one; the bench asserts it instead, by reading how many dispatches were skipped.
     * A crowd of frozen characters would make the compute path look free.
     */
    public static ResourceLocation createDetailSubjectPrefab(String sourceName, String prefabName) {
        ESObject root = importSource(sourceName, prefabName);
        if (root.getComponent(AnimationComponent.class) == null) {
            throw new IllegalStateException(sourceName + " imported without a clip to play, so a "
                    + "bench using it would measure characters standing in bind pose");
        }
        return writePrefab(prefabName, root);
    }

    /**
     * Writes a prefab into the library and hands back the id it now has.
     *
     * <p>Straight to the file the id names. It used to go through the editor's resource provider,
     * which is a browser rather than a store, and before that through LDLib2's generic file
     * provider — which does not put a resource at the path that names it but writes a small compound
     * holding the real path and follows that on read. Every reference these fixtures produced
     * therefore pointed at a <b>pointer</b>, which the client resolves and the server does not, so
     * the scenarios exercised a shape no author's prefab has.
     */
    public static ResourceLocation writePrefab(String name, ESObject root) {
        String path = PrefabLoader.nameFrom(name);
        if (path == null) {
            throw new IllegalStateException("'" + name + "' cannot name a prefab — "
                    + PrefabLoader.NAMING_RULE);
        }
        ResourceLocation id = PrefabLoader.defaultId(path);
        if (!PrefabLoader.write(id, root)) {
            throw new IllegalStateException("could not write the prefab " + id);
        }
        return id;
    }

    // ---- skeletons ----

    /**
     * Opens the fox's imported rig for edit, through the resource container an author double-clicks.
     *
     * <p>⚠️ Opened <b>read-only</b>, because that is what an imported rig is: it lives in
     * {@code cache/}, which the importer owns. A scenario that wants to author tables has to copy it
     * out first, which is the gesture worth testing.
     */
    public static IResourcePath openImportedSkeleton(TestContext ctx, String sourceName) {
        String source = EsUiTest.firstRef(SourceModelResource.INSTANCE, sourceName);
        if (source == null) {
            throw new IllegalStateException("no source model named " + sourceName);
        }
        var model = AssetLookup.findByRef(SourceModelResource.INSTANCE, source);
        String ref = model == null ? "" : PrefabBuilder.skeletonRefOf(model);
        if (ref.isEmpty()) {
            throw new IllegalStateException(sourceName + " imported no skeleton");
        }
        var provider = EsUiTest.cacheProvider(SkeletonResource.INSTANCE);
        if (provider == null) {
            throw new IllegalStateException("no cache provider for skeletons");
        }
        IResourcePath path = null;
        for (var entry : provider) {
            if (entry.getKey().getPathWithType().equals(ref)) {
                path = entry.getKey();
                break;
            }
        }
        if (path == null) {
            throw new IllegalStateException("the cache provider does not list " + ref);
        }
        // ⚠️ Through the PANEL's own container, not a freshly constructed one. A container built
        // here is not in the UI tree, and LDLib2 shows the copy dialog on the container — so the
        // toolbar's Create Copy would silently do nothing, which is the exact symptom this scenario
        // exists to catch. A test that constructs its own container cannot see it.
        if (!EsUiTest.openResourceType(ctx, SkeletonResource.INSTANCE, provider)) {
            throw new IllegalStateException("the es_skeleton panel would not open");
        }
        var container = EsUiTest.providerContainer(ctx, SkeletonResource.INSTANCE);
        if (container == null) {
            throw new IllegalStateException("the es_skeleton panel is not on screen");
        }
        container.editResource(path);
        return path;
    }

    /**
     * The writable copy of a rig, made the way LDLib2's Copy menu entry makes one, and opened.
     *
     * <p>The provider-and-name choice is what {@code copyResource} prompts for; a scenario driving
     * that dialog would be testing a tree widget, so this does what its confirm handler does.
     */
    public static IResourcePath copySkeletonOut(TestContext ctx, IResourcePath from, String name) {
        var writable = EsUiTest.fileProvider(SkeletonResource.INSTANCE);
        Skeleton original = SkeletonResource.INSTANCE.getResourceInstance().getResource(from);
        if (writable == null || original == null) {
            throw new IllegalStateException("cannot copy " + from);
        }
        IResourcePath copy = writable.createSubPath(name);
        writable.addResource(copy, original);
        SkeletonResource.INSTANCE.getResourceInstance().clearCache();
        var container = SkeletonResource.INSTANCE.createResourceProviderContainer(writable);
        container.setEditor(EsUiTest.editor(ctx));
        container.editResource(copy);
        return copy;
    }

    /**
     * A bone of the given rig worth testing a subtree edit on: it has descendants <b>and a
     * sibling</b>, so its subtree is one limb of the rig rather than most of it.
     *
     * <p>⚠️ Both conditions, and the second one is the trap. "The first bone with children" is the
     * root on every rig, whose subtree is the entire skeleton — so an "include with children" test
     * built on it can only assert that everything got included, and would pass just as happily
     * against an implementation that ignored the flag and set the whole rig. Requiring a sibling is
     * what makes {@link #boneOutsideSubtreeOf} able to answer with a genuinely different limb.
     */
    @Nullable
    public static String someBoneWithChildren(@Nullable Skeleton skeleton) {
        if (skeleton == null) {
            return null;
        }
        for (int i = 0; i < skeleton.jointCount(); i++) {
            String candidate = skeleton.joint(i).name();
            if (childOf(skeleton, candidate) != null && hasSibling(skeleton, i)
                    && boneOutsideSubtreeOf(skeleton, candidate) != null) {
                return candidate;
            }
        }
        return null;
    }

    private static boolean hasSibling(Skeleton skeleton, int joint) {
        int parent = skeleton.joint(joint).parent();
        if (parent < 0) {
            return false;
        }
        for (int i = 0; i < skeleton.jointCount(); i++) {
            if (i != joint && skeleton.joint(i).parent() == parent) {
                return true;
            }
        }
        return false;
    }

    /** The first descendant of {@code bone}, i.e. something an "include children" edit must reach. */
    @Nullable
    public static String childOf(@Nullable Skeleton skeleton, @Nullable String bone) {
        if (skeleton == null || bone == null) {
            return null;
        }
        int parent = skeleton.indexOf(bone);
        if (parent < 0) {
            // ⚠️ Not "start from 0": indexOf answers -1 for a bone this rig does not have, and the
            // scan below would then match the first joint whose parent is -1 — the ROOT. A scenario
            // asking for "a child of X" on a rig with no X got a plausible bone name back and went
            // on to assert an edit had reached it, which the root satisfies for reasons that have
            // nothing to do with X. boneOutsideSubtreeOf already returns null here.
            return null;
        }
        for (int i = parent + 1; i < skeleton.jointCount(); i++) {
            if (skeleton.joint(i).parent() == parent) {
                return skeleton.joint(i).name();
            }
        }
        return null;
    }

    /**
     * A bone on a <b>different branch</b> of the rig — something an "include with children" edit
     * must not reach.
     *
     * <p>⚠️ Ancestors are skipped deliberately. They are outside the subtree and they are a very
     * weak witness: on most rigs the only bones above a limb are one or two transport joints, so a
     * test that settles for one is asserting almost nothing about where the subtree stops.
     */
    @Nullable
    public static String boneOutsideSubtreeOf(@Nullable Skeleton skeleton, @Nullable String bone) {
        if (skeleton == null || bone == null) {
            return null;
        }
        int root = skeleton.indexOf(bone);
        if (root < 0) {
            return null;
        }
        boolean[] inSubtree = new boolean[skeleton.jointCount()];
        inSubtree[root] = true;
        for (int i = root + 1; i < skeleton.jointCount(); i++) {
            int parent = skeleton.joint(i).parent();
            inSubtree[i] = parent >= 0 && inSubtree[parent];
        }
        for (int i = 0; i < skeleton.jointCount(); i++) {
            if (!inSubtree[i] && !isAncestorOf(skeleton, i, root)) {
                return skeleton.joint(i).name();
            }
        }
        return null;
    }

    private static boolean isAncestorOf(Skeleton skeleton, int candidate, int joint) {
        for (int at = joint; at >= 0; at = skeleton.joint(at).parent()) {
            if (at == candidate) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds a Layered Blend Per Bone node to the open blueprint, in Blend Mask mode, naming
     * {@code maskName} on layer 0 — what an author picking a table off the rig ends up with.
     *
     * <p>Written through {@code setOption} rather than by constructing the node's option map,
     * because that is the same path the details pane's dropdown takes: the name lands in the packed
     * {@code masks} list, and the packing is the part that can be wrong.
     */
    public static void addLayeredBlendWithMask(TestContext ctx, String maskName) {
        ABPEditorView view = EsUiTest.blueprintView(ctx);
        if (view == null) {
            throw new IllegalStateException("no blueprint editor is open");
        }
        var graph = view.graphEditor().getCurrentView().getGraph();
        var model = (CustomGraphModelImpl) graph.graphModel;
        NodeModel node = ESGameTestHelpers.addNode(model, LayeredBlendPerBoneEditorNode.class);
        ESGameTestHelpers.setOption(node, "blendMode", LayeredBlendPerBoneEditorNode.MODE_BLEND_MASK);
        ESGameTestHelpers.setOption(node, "masks", maskName);
    }

    // ---- blend spaces ----

    /**
     * A locomotion blend space out of the fox's Survey / Walk / Run clips, opened for edit. The 2D
     * variant spreads the same clips over Speed × Direction so the triangulation path runs too.
     */
    public static void createAndOpenBlendSpace(TestContext ctx, boolean twoDimensional) {
        List<String> clips = locomotionClips();
        if (clips.size() < 3) {
            throw new IllegalStateException("expected the fox's 3 locomotion clips, got " + clips);
        }
        String survey = clips.get(0);
        String walk = clips.get(1);
        String run = clips.get(2);
        // no preview model on the space: the editor infers the fox from the clips it is made of

        // an Exponential of 0.27 s: the 0.1 s time constant this fixture always had, in Unreal's units
        // (its Smoothing Time is the constant times e — see BlendSpaceCodec.readSmoothing)
        var smoothing = BlendSpace.Smoothing.of(0.27f, BlendSpace.SmoothingType.EXPONENTIAL);
        var speed = new BlendSpace.Axis("Speed", 0f, 600f, smoothing);
        BlendSpace space;
        if (twoDimensional) {
            var direction = new BlendSpace.Axis("Direction", -180f, 180f, smoothing);
            space = new BlendSpace("Locomotion2D", speed, direction, List.of(
                    new BlendSpace.Sample(survey, 0f, 0f),
                    new BlendSpace.Sample(walk, 300f, -90f),
                    new BlendSpace.Sample(walk, 300f, 90f),
                    new BlendSpace.Sample(run, 600f, 0f)));
        } else {
            space = new BlendSpace("Locomotion", speed, null, List.of(
                    new BlendSpace.Sample(survey, 0f, 0f),
                    new BlendSpace.Sample(walk, 300f, 0f),
                    new BlendSpace.Sample(run, 600f, 0f)));
        }
        EsUiTest.addAndOpen(ctx, BlendSpaceResource.INSTANCE,
                twoDimensional ? "AutoTestBS2D" : "AutoTestBS", space);
    }

    // ---- graph plumbing ----

    private static NodeModel addState(AnimStateMachineGraphModel model, String name, Vector2f at) {
        AnimGraph body = new AnimGraph(true);
        model.addLocalSubgraph(body.graphModel);
        var state = model.createNodeWithType(StateNodeModel.class, name, at, null,
                node -> node.setLocalSubgraph(body.graphModel), SpawnFlags.DEFAULT);
        state.defineNode();
        return state;
    }

    private static void wire(CustomGraphModelImpl model, @Nullable NodeModel from, String fromPort,
                             @Nullable NodeModel to, String toPort) {
        if (from == null || to == null) {
            throw new IllegalStateException("missing node while wiring " + fromPort + " -> " + toPort);
        }
        ESGameTestHelpers.wire(model, from, fromPort, to, toPort);
    }

    @Nullable
    public static NodeModel findNode(GraphModel model, Class<?> nodeClass) {
        for (var node : model.getNodeModels()) {
            if (node instanceof NodeModel nodeModel && node instanceof ICustomNodeModel custom
                    && nodeClass.isInstance(custom.getNode())) {
                return nodeModel;
            }
        }
        return null;
    }

    // ================================================================ static geometry

    /** Where the scenario stashes the prop prefab it wrote. */
    public static final String PROP_PREFAB = "es.prop_prefab";

    /**
     * <b>A prop: geometry with no skeleton at all.</b>
     *
     * <p>Built in code rather than imported because the asset library has no static model in it —
     * every mesh in it carries joint influences, which is precisely how "a static mesh renders
     * wrong" went unnoticed. A cube is enough: what is under test is which renderer draws it and how
     * many calls a crowd of them costs, neither of which gets more true with more triangles.
     *
     * <p>Deliberately <b>not</b> a {@code SkinnedMeshRendererComponent} with nothing bound. That is
     * what an import produced for a model like this, and it draws — the bind pose, for ever, through
     * a path that quantises weights it does not have and pins every vertex to a joint that does not
     * exist.
     */
    public static ResourceLocation createPropPrefab() {
        ESObject root = new ESObject("Prop");
        var renderer = root.addComponent(
                new com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent());
        renderer.setMeshName(com.lowdragmc.entitystudio.gui.editor.example.CharacterExample
                .writeAsset(com.lowdragmc.entitystudio.gui.editor.resource.MeshResource.INSTANCE,
                        "PropCube", propCube()));
        renderer.setMaterials(new String[]{
                com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset(
                        com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource.INSTANCE,
                        "PropMaterial",
                        com.lowdragmc.entitystudio.core.material.MaterialData
                                .defaultMaterial("PropMaterial"))});
        return writePrefab("Prop", root);
    }

    /**
     * <b>A breastplate in the built-in chest armor material</b> — vanilla's chestplate geometry
     * ({@link #breastplateMesh()}), worn by whoever carries the prefab (doc 48 §5.6).
     */
    public static ResourceLocation createArmorPrefab() {
        ESObject root = new ESObject("Breastplate");
        var renderer = root.addComponent(
                new com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent());
        renderer.setMeshName(com.lowdragmc.entitystudio.gui.editor.example.CharacterExample
                .writeAsset(com.lowdragmc.entitystudio.gui.editor.resource.MeshResource.INSTANCE,
                        "Breastplate", breastplateMesh()));
        renderer.setMaterials(new String[]{com.lowdragmc.entitystudio.runtime.material.RuntimeMaterials.ARMOR
                .get(com.lowdragmc.entitystudio.runtime.material.ArmorSlot.CHEST)});
        return writePrefab("Breastplate", root);
    }

    /**
     * <b>Vanilla's chestplate</b>, as {@code HumanoidArmorModel} builds it for {@code layer_1}: the body box
     * at {@code texOffs(16, 16)} and the two arms at {@code texOffs(40, 16)}, the left one mirrored
     * ({@code HumanoidModel.createMesh}), each grown by the outer armor's pixel
     * ({@code LayerDefinitions.OUTER_ARMOR_DEFORMATION}). Every face is mapped onto the 64 × 32 sheet the
     * way {@code ModelPart.Cube} maps it, so whatever armor texture is drawn lands where vanilla puts it.
     * Facing -z, where {@code LivingEntityRenderer} puts a wearer's chest: 0.69 to 1.56 up the body.
     */
    public static com.lowdragmc.entitystudio.core.mesh.Mesh breastplateMesh() {
        float[] positions = new float[3 * 24 * 3];
        float[] normals = new float[positions.length];
        float[] uv = new float[3 * 24 * 2];
        int[] indices = new int[3 * 6 * 6];
        int[] faces = {0};
        armorBox(16, 16, -4f, 0f, -2f, 8f, 12f, 4f, false, positions, normals, uv, indices, faces);
        // the arms' boxes are (-3, -2, -2) about (-5, 2, 0) and (-1, -2, -2) about (5, 2, 0)
        armorBox(40, 16, -8f, 0f, -2f, 4f, 12f, 4f, false, positions, normals, uv, indices, faces);
        armorBox(40, 16, 4f, 0f, -2f, 4f, 12f, 4f, true, positions, normals, uv, indices, faces);
        var part = new com.lowdragmc.entitystudio.core.mesh.SubMesh(0, positions, normals, uv, null, null, null, indices);
        return new com.lowdragmc.entitystudio.core.mesh.Mesh("Breastplate", new String[0],
                new org.joml.Matrix4f[0], new com.lowdragmc.entitystudio.core.mesh.SubMesh[]{part});
    }

    /**
     * One box of a vanilla model, face for face as {@code ModelPart.Cube} builds it (1.21.1): its corners,
     * the six faces' corner order and texture rectangles, and the mirror reversing the corners. Given in
     * model pixels — y down, the front at -z — and written into mesh space with
     * {@code LivingEntityRenderer}'s {@code scale(-1, -1, 1)} and its 1.5 block lift:
     * {@code (-x, 1.5 - y, z) / 16}. A prefab's mesh faces -z as vanilla's models do — the half turn
     * after the body's yaw is {@code PrefabInstance.MODEL_HALF_TURN}.
     */
    private static void armorBox(int u, int v, float x, float y, float z, float dx, float dy, float dz,
                                 boolean mirror, float[] positions, float[] normals, float[] uv, int[] indices,
                                 int[] faces) {
        final float grow = 1f;
        float x0 = x - grow;
        float x1 = x + dx + grow;
        if (mirror) {
            float swap = x0;
            x0 = x1;
            x1 = swap;
        }
        float y0 = y - grow, y1 = y + dy + grow, z0 = z - grow, z1 = z + dz + grow;
        // ModelPart.Cube's vertex7, vertex, vertex1, vertex2, then vertex3, vertex4, vertex5, vertex6
        float[][] corners = {
                {x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0},
                {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}, {x0, y1, z1}};
        float f4 = u, f5 = u + dz, f6 = f5 + dx, f7 = f6 + dx, f8 = f6 + dz, f9 = f8 + dx;
        float f10 = v, f11 = v + dz, f12 = f11 + dy;
        // DOWN, UP, WEST, NORTH, EAST, SOUTH
        int[][] order = {{5, 4, 0, 1}, {2, 3, 7, 6}, {0, 4, 7, 3}, {1, 0, 3, 2}, {5, 1, 2, 6}, {4, 5, 6, 7}};
        float[][] rects = {{f5, f10, f6, f11}, {f6, f11, f7, f10}, {f4, f11, f5, f12}, {f5, f11, f6, f12},
                {f6, f11, f8, f12}, {f8, f11, f9, f12}};
        float[][] steps = {{0, -1, 0}, {0, 1, 0}, {-1, 0, 0}, {0, 0, -1}, {1, 0, 0}, {0, 0, 1}};
        for (int face = 0; face < 6; face++) {
            float[] r = rects[face];
            // ModelPart.Polygon: corners 0..3 take (u2, v1), (u1, v1), (u1, v2), (u2, v2)
            float[][] faceUv = {{r[2], r[1]}, {r[0], r[1]}, {r[0], r[3]}, {r[2], r[3]}};
            int base = faces[0] * 4;
            for (int k = 0; k < 4; k++) {
                // a mirrored polygon reverses its corners after they took their uvs
                int from = mirror ? 3 - k : k;
                float[] p = corners[order[face][from]];
                int at = base + k;
                positions[at * 3] = -p[0] / 16f;
                positions[at * 3 + 1] = 1.5f - p[1] / 16f;
                positions[at * 3 + 2] = p[2] / 16f;
                normals[at * 3] = mirror ? steps[face][0] : -steps[face][0];
                normals[at * 3 + 1] = -steps[face][1];
                normals[at * 3 + 2] = steps[face][2];
                uv[at * 2] = faceUv[from][0] / 64f;
                uv[at * 2 + 1] = faceUv[from][1] / 32f;
            }
            int i = faces[0] * 6;
            indices[i] = base;
            indices[i + 1] = base + 1;
            indices[i + 2] = base + 2;
            indices[i + 3] = base;
            indices[i + 4] = base + 2;
            indices[i + 5] = base + 3;
            faces[0]++;
        }
    }

    /** Where the scenario stashes the see-through prop it wrote. */
    public static final String GLASS_PROP_PREFAB = "es.glass_prop_prefab";

    /**
     * <b>The same cube, translucent and two-sided</b> — the only shape depth sorting can be seen on.
     *
     * <p>⚠️ Both properties are load-bearing. Opaque geometry is settled by the depth buffer, and a
     * culled convex cube never shows two of its own surfaces through each other however it is drawn.
     * Turn off culling and make it see-through and the far faces are visible behind the near ones,
     * which is exactly when the order they were drawn in starts to matter.
     */
    public static ResourceLocation createGlassPropPrefab() {
        ESObject root = new ESObject("GlassProp");
        var renderer = root.addComponent(
                new com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent());
        renderer.setMeshName(com.lowdragmc.entitystudio.gui.editor.example.CharacterExample
                .writeAsset(com.lowdragmc.entitystudio.gui.editor.resource.MeshResource.INSTANCE,
                        "GlassPropCube", propCube()));
        var material = com.lowdragmc.entitystudio.core.material.MaterialData
                .defaultMaterial("GlassPropMaterial")
                .withBlend(com.lowdragmc.entitystudio.core.material.BlendMode.TRANSLUCENT)
                .withTwoSided(true);
        renderer.setMaterials(new String[]{
                com.lowdragmc.entitystudio.gui.editor.example.CharacterExample.writeAsset(
                        com.lowdragmc.entitystudio.gui.editor.resource.MaterialResource.INSTANCE,
                        "GlassPropMaterial", material)});
        return writePrefab("GlassProp", root);
    }

    /**
     * <b>A skinned mesh with deliberately awkward weights</b> — for verifying a deformation against
     * an independent implementation of the same arithmetic.
     *
     * <p>Two joints, identity inverse binds (so a palette <i>is</i> the bone matrices and a test can
     * set them directly), and vertices covering the cases that separate a correct skinning kernel
     * from a plausible one: held entirely by joint 0, entirely by joint 1, split evenly — which is
     * the split that quantises to 64/64/64/63 rather than to four equal bytes — and split unevenly
     * across all four influence slots with two of them naming the same joint.
     */
    public static com.lowdragmc.entitystudio.core.mesh.Mesh skinnedTestMesh() {
        int vertices = 6;
        float[] positions = {
                0, 0, 0, 1, 0, 0, 0, 1, 0, 1, 1, 0, 0.5f, 0.5f, 1, -1, 0.25f, 0.5f};
        float[] normals = {
                0, 0, 1, 1, 0, 0, 0, 1, 0, 0, 0, -1, 0.577f, 0.577f, 0.577f, -1, 0, 0};
        float[] uv0 = {0, 0, 1, 0, 0, 1, 1, 1, 0.5f, 0.5f, 0.25f, 0.75f};
        byte[] joints = {
                0, 0, 0, 0,      // entirely joint 0
                1, 0, 0, 0,      // entirely joint 1
                0, 1, 0, 0,      // an even split between two joints
                1, 0, 1, 0,      // four slots, two of them naming the same joint
                0, 1, 0, 1,      // an uneven four-way split
                1, 1, 1, 1};     // every slot on one joint, which must still sum to one
        float[] weights = {
                1, 0, 0, 0,
                1, 0, 0, 0,
                0.5f, 0.5f, 0, 0,
                0.25f, 0.25f, 0.25f, 0.25f,
                0.1f, 0.2f, 0.3f, 0.4f,
                0.25f, 0.25f, 0.25f, 0.25f};
        int[] indices = {0, 1, 2, 1, 3, 2, 2, 4, 5};
        org.joml.Matrix4f[] inverseBind = {new org.joml.Matrix4f(), new org.joml.Matrix4f()};
        return new com.lowdragmc.entitystudio.core.mesh.Mesh("DeformTest",
                new String[]{"joint_a", "joint_b"}, inverseBind,
                new com.lowdragmc.entitystudio.core.mesh.SubMesh[]{
                        new com.lowdragmc.entitystudio.core.mesh.SubMesh(
                                0, positions, normals, uv0, null, joints, weights, indices)});
    }

    /** A unit cube at the origin, one material slot, no joints and no weights. */
    private static com.lowdragmc.entitystudio.core.mesh.Mesh propCube() {
        float[][] faces = {
                {0, 0, 1}, {0, 0, -1}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
        float[] positions = new float[6 * 4 * 3];
        float[] normals = new float[6 * 4 * 3];
        float[] uv0 = new float[6 * 4 * 2];
        int[] indices = new int[6 * 6];
        for (int f = 0; f < 6; f++) {
            float[] n = faces[f];
            // two vectors spanning the face, picked so the quad is never degenerate
            float[] u = Math.abs(n[1]) > 0.5f ? new float[]{1, 0, 0} : new float[]{0, 1, 0};
            float[] v = {n[1] * u[2] - n[2] * u[1], n[2] * u[0] - n[0] * u[2], n[0] * u[1] - n[1] * u[0]};
            for (int corner = 0; corner < 4; corner++) {
                float su = (corner == 1 || corner == 2) ? 0.5f : -0.5f;
                float sv = (corner >= 2) ? 0.5f : -0.5f;
                int p = (f * 4 + corner) * 3;
                positions[p] = n[0] * 0.5f + u[0] * su + v[0] * sv;
                positions[p + 1] = n[1] * 0.5f + u[1] * su + v[1] * sv;
                positions[p + 2] = n[2] * 0.5f + u[2] * su + v[2] * sv;
                normals[p] = n[0];
                normals[p + 1] = n[1];
                normals[p + 2] = n[2];
                int t = (f * 4 + corner) * 2;
                uv0[t] = su + 0.5f;
                uv0[t + 1] = sv + 0.5f;
            }
            int base = f * 4;
            int i = f * 6;
            indices[i] = base;
            indices[i + 1] = base + 1;
            indices[i + 2] = base + 2;
            indices[i + 3] = base + 2;
            indices[i + 4] = base + 3;
            indices[i + 5] = base;
        }
        return new com.lowdragmc.entitystudio.core.mesh.Mesh("PropCube", new String[0],
                new org.joml.Matrix4f[0],
                new com.lowdragmc.entitystudio.core.mesh.SubMesh[]{
                        new com.lowdragmc.entitystudio.core.mesh.SubMesh(
                                0, positions, normals, uv0, null, null, null, indices)});
    }
}
