package com.lowdragmc.entitystudio.core.animgraph.compile;

import com.lowdragmc.entitystudio.core.animdynamics.*;
import com.lowdragmc.entitystudio.core.animgraph.*;
import com.lowdragmc.entitystudio.core.animgraph.control.*;
import com.lowdragmc.entitystudio.core.animgraph.ir.*;
import com.lowdragmc.entitystudio.core.animgraph.nodes.*;
import com.lowdragmc.entitystudio.core.blend.AlphaBlendOption;
import com.lowdragmc.entitystudio.core.curve.RichCurve;
import com.lowdragmc.entitystudio.core.curve.RichCurveCodec;
import com.lowdragmc.entitystudio.core.montage.MontageSlotTrack;
import com.lowdragmc.entitystudio.core.notify.Notify;
import com.lowdragmc.entitystudio.core.notify.NotifyEvent;
import com.lowdragmc.entitystudio.core.notify.NotifyTypes;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import java.util.*;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * The compiler back-end: {@link IRGraph} → {@link CompiledAnimGraph}. Owns all semantic
 * validation (the front-end is a mechanical translator); errors and warnings go into the
 * {@link CompileReport}, and any error means no graph is produced. Pure core — JUnit-testable
 * with hand-built IR (design doc 07 §1/§3).
 */
public final class AnimGraphCompiler {

    /** Default crossfade duration for transitions without an explicit one (seconds). */
    public static final float DEFAULT_TRANSITION_DURATION = 0.2f;

    private final CompileReport report = new CompileReport();
    /**
     * Every index a compiled node carries — state slots, clip slots, sync groups, per-bone tables,
     * pose caches — comes from here, and so does the finished {@link CompiledAnimGraph}.
     *
     * <p>Not private to the compiler on purpose: {@link AnimGraphBuilder} is the same allocator Java
     * code uses to assemble a graph without a blueprint. Two allocators would drift, silently: a state
     * slot issued twice is two nodes sharing one playhead.
     */
    private final AnimGraphBuilder builder;

    private final ArrayDeque<Integer> cacheCompiling = new ArrayDeque<>();
    private Map<String, Integer> currentBodyCaches = new HashMap<>();
    /** The table the builder holds, kept to hand to {@link ExprCompiler}. */
    private ParameterTable params;
    /** Hands out the ids of the notifies transitions fire — see {@code compileTransitionNotifies}. */
    private int transitionNotifyIds;
    /** The document being compiled — layer bodies are looked up on it from any depth. */
    private IRGraph document;
    /** Declared layer signatures by name, filled before anything is compiled. */
    private final Map<String, IRLayer> layerSignatures = new LinkedHashMap<>();
    /**
     * How many input poses the layer body currently being compiled declares, or {@code -1} when
     * we are not inside one. Inherited by nested bodies (a state inside a layer may read the
     * layer's input), saved and restored around each layer instantiation.
     */
    private int currentLayerInputs = -1;
    /** How deep the cache stack was when the current layer body was entered (see LAYER_INPUT_POSE). */
    private int layerCacheDepth;
    /** Layer names on the instantiation stack — the recursion check. */
    private final ArrayDeque<String> layerStack = new ArrayDeque<>();
    /** The first Slot node seen for each slot name. */
    private final Map<String, UUID> slotOwners = new HashMap<>();

    private AnimGraphCompiler() {
        this.builder = new AnimGraphBuilder();
    }

    /**
     * Compiles a blueprint's graph. The result always carries the tables that map it back to the editor
     * graph ({@link com.lowdragmc.entitystudio.core.animgraph.CompiledAnimGraph.DebugInfo}); recording
     * into them is per instance and off until something debugs one.
     */
    public static CompileResult compile(IRGraph root) {
        AnimGraphCompiler compiler = new AnimGraphCompiler();
        return compiler.run(root);
    }

    /** Binds a compiled node to the editor element it came from. */
    private void registerDebugNode(UUID editorNodeUid, AnimNode node) {
        builder.assignDebugSlot(editorNodeUid, node);
    }

    private CompileResult run(IRGraph root) {
        if (!IRGraph.ANIMGRAPH.equals(root.graphType())) {
            report.error(null, "root graph must be an animgraph, got: " + root.graphType());
            return new CompileResult(null, report);
        }
        this.document = root;
        this.params = buildParameterTable(root.variables());
        builder.parameters(params);
        builder.rootMotionMode(root.rootMotionMode());
        collectLayerSignatures(root);
        OutputPoseNode main = compileAnimGraphBody(root, true);
        builder.mainRoot(main);
        // Every declared layer is ALSO compiled standalone, as a root another blueprint can link
        // to. That is a second instantiation of the same body: separate state slots, so a linked
        // caller and this blueprint's own call site never share a playhead.
        for (IRLayer layer : layerSignatures.values()) {
            builder.layer(layer);
            builder.root(layer.name(), compileLayerBody(layer, null));
        }
        if (report.hasErrors()) {
            return new CompileResult(null, report);
        }
        return new CompileResult(builder.build(), report);
    }

    /**
     * Registers every declared layer up front, so a call site can be checked against a signature
     * regardless of the order the front-end happened to emit things in.
     */
    private void collectLayerSignatures(IRGraph root) {
        for (IRLayer layer : root.layers()) {
            String name = layer.name();
            if (name.isEmpty()) {
                report.error(null, "an animation layer has no name");
                continue;
            }
            if (CompiledAnimGraph.MAIN_ROOT.equals(name)) {
                report.error(
                        null,
                        "'" + CompiledAnimGraph.MAIN_ROOT
                                + "' is reserved for the Main Anim Graph and cannot be a layer name");
                continue;
            }
            if (layerSignatures.putIfAbsent(name, layer) != null) {
                report.error(null, "duplicate animation layer name: '" + name + "'");
            }
        }
    }

    /**
     * Compiles one instantiation of a layer body.
     *
     * <p>Called once per call site (the Self implementation, inline) and once more for the
     * linkable root, so the same IR nodes are compiled several times on purpose. Two pieces of
     * compiler state are therefore scoped rather than global: the "a pose output feeds only one
     * input" set, which is about one instantiation and not about the document, and the layer
     * input arity, which the body's Input Pose nodes are validated against.
     *
     * @param callSite the node that called it, for error attribution, or {@code null} for the
     *                 standalone linkable root
     */
    private OutputPoseNode compileLayerBody(IRLayer layer, @Nullable UUID callSite) {
        String name = layer.name();
        if (layerStack.contains(name)) {
            report.error(
                    callSite,
                    "animation layer '" + name + "' calls itself (through " + String.join(" → ", layerStack) + ")");
            return new OutputPoseNode(new BindPoseNode(), -1);
        }
        IRGraph body = document.nested().get(IRGraph.layerKey(name));
        if (body == null) {
            report.error(callSite, "animation layer '" + name + "' has no body graph");
            return new OutputPoseNode(new BindPoseNode(), -1);
        }
        if (!IRGraph.LAYER.equals(body.graphType()) && !IRGraph.ANIMGRAPH.equals(body.graphType())) {
            report.error(
                    callSite, "animation layer '" + name + "' body must be a layer graph, got: " + body.graphType());
            return new OutputPoseNode(new BindPoseNode(), -1);
        }
        Set<UUID> previousCompiled = compiledPoseNodes;
        int previousInputs = currentLayerInputs;
        int previousCacheDepth = layerCacheDepth;
        compiledPoseNodes = new HashSet<>();
        currentLayerInputs = layer.inputs().size();
        layerCacheDepth = cacheCompiling.size();
        layerStack.push(name);
        try {
            return compileAnimGraphBody(body, false);
        } finally {
            layerStack.pop();
            layerCacheDepth = previousCacheDepth;
            currentLayerInputs = previousInputs;
            compiledPoseNodes = previousCompiled;
        }
    }

    private ParameterTable buildParameterTable(List<IRVariable> variables) {
        List<String> names = new ArrayList<>();
        List<VarType> types = new ArrayList<>();
        List<Float> defaults = new ArrayList<>();
        List<String> referenceDefaults = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (IRVariable variable : variables) {
            if (!seen.add(variable.name())) {
                report.error(null, "duplicate variable name: " + variable.name());
                continue;
            }
            names.add(variable.name());
            types.add(variable.type());
            // one entry per slot: a vector pushes X, Y and Z, a reference pushes nothing
            for (float component : variable.defaults()) {
                defaults.add(component);
            }
            // one per VARIABLE, so the two lists are not the same shape — a reference's default is
            // an asset path, which has no slot in the float block to live in
            referenceDefaults.add(variable.referenceDefault());
        }
        float[] defaultArray = new float[defaults.size()];
        for (int i = 0; i < defaultArray.length; i++) {
            defaultArray[i] = defaults.get(i);
        }
        return new ParameterTable(
                names.toArray(new String[0]),
                types.toArray(new VarType[0]),
                defaultArray,
                referenceDefaults.toArray(new String[0]));
    }

    // ---- ANIMGRAPH bodies (the root graph and every state's graph)

    /** Compiles one ANIMGRAPH body down to its OutputPose root. Never returns null. */
    private OutputPoseNode compileAnimGraphBody(IRGraph graph, boolean isRoot) {
        GraphIndex index = new GraphIndex(graph, report);
        if (!isRoot && !graph.variables().isEmpty()) {
            report.warning(null, "variables on a nested graph are ignored (the variable table is blueprint-level)");
        }
        IRNode output = null;
        for (IRNode node : graph.nodes()) {
            if (NodeTypeIds.OUTPUT_POSE.equals(node.typeId())) {
                if (output != null) {
                    report.error(node.id(), "more than one Output Pose node");
                } else {
                    output = node;
                }
            }
        }
        if (output == null) {
            report.error(null, "graph has no Output Pose node");
            return new OutputPoseNode(null, -1);
        }
        Set<UUID> visited = new HashSet<>();
        visited.add(output.id());

        // pose caches: reserve every save's index first (uses may reference later declarations),
        // then compile the cache subtrees, then the main tree. Name scope = this body.
        Map<String, Integer> previousBodyCaches = currentBodyCaches;
        currentBodyCaches = new HashMap<>();
        List<IRNode> saveNodes = new ArrayList<>();
        for (IRNode node : graph.nodes()) {
            if (NodeTypeIds.SAVE_CACHED_POSE.equals(node.typeId())) {
                String name = node.stringOption("name", "");
                if (name.isEmpty()) {
                    report.error(node.id(), "Save Cached Pose has no name");
                    continue;
                }
                if (currentBodyCaches.containsKey(name)) {
                    report.error(node.id(), "duplicate cached pose name: '" + name + "'");
                    continue;
                }
                currentBodyCaches.put(name, builder.reserveCache(name));
                saveNodes.add(node);
            }
        }
        for (IRNode save : saveNodes) {
            int cacheIndex = currentBodyCaches.get(save.stringOption("name", ""));
            visited.add(save.id());
            cacheCompiling.push(cacheIndex);
            builder.cacheRoot(cacheIndex, poseInput(index, save, "pose", visited, new HashSet<>(), true));
            cacheCompiling.pop();
        }

        AnimNode input = poseInput(index, output, "result", visited, new HashSet<>(), false);
        for (IRNode node : graph.nodes()) {
            if (!visited.contains(node.id())) {
                // the diagnostic is pinned to the node, which the editor names; the IR has only its type id
                report.warning(node.id(), "unreachable: nothing connects this node to Output Pose, so it never runs");
            }
        }
        currentBodyCaches = previousBodyCaches;
        return new OutputPoseNode(input, -1);
    }

    /**
     * Resolves a pose input port: unconnected → {@link BindPoseNode} substitute
     * ({@code warnUnconnected} controls the diagnostic — the root Output may legitimately
     * be empty while a graph is a draft).
     */
    private AnimNode poseInput(
            GraphIndex index,
            IRNode node,
            String port,
            Set<UUID> visited,
            Set<UUID> building,
            boolean warnUnconnected) {
        IRWire wire = index.singleIncoming(node.id(), port, report);
        if (wire == null) {
            if (warnUnconnected) {
                report.warning(node.id(), "pose input '" + port + "' is not connected (bind pose substituted)");
            }
            return new BindPoseNode();
        }
        IRNode source = index.byId.get(wire.fromNode());
        if (source == null) {
            report.error(node.id(), "wire into '" + port + "' comes from a missing node");
            return new BindPoseNode();
        }
        return poseNode(index, source, visited, building);
    }

    /**
     * The IR nodes already pulled into a pose tree in the CURRENT instantiation. Not final: a
     * layer body is instantiated more than once (inline per call site, plus the linkable root),
     * and each instantiation is its own tree — sharing one set across them would report the
     * second instantiation as "this pose feeds two inputs".
     */
    private Set<UUID> compiledPoseNodes = new HashSet<>();

    private AnimNode poseNode(GraphIndex index, IRNode node, Set<UUID> visited, Set<UUID> building) {
        if (building.contains(node.id())) {
            report.error(node.id(), "pose cycle");
            return new BindPoseNode();
        }
        if (!compiledPoseNodes.add(node.id())) {
            // the pose flow must stay a tree — a shared subtree would silently duplicate playback state
            report.error(
                    node.id(),
                    "pose output feeds more than one input (pose wires are single-connection; "
                            + "use Save/Use Cached Pose to share a pose)");
            return new BindPoseNode();
        }
        building.add(node.id());
        visited.add(node.id());
        AnimNode result =
                switch (node.typeId()) {
                    case NodeTypeIds.SEQUENCE_PLAYER -> compileSequencePlayer(index, node, visited);
                    case NodeTypeIds.RETARGET_CLIP -> {
                        String retargeterRef = node.stringOption("retargeter", "");
                        String clipName = node.stringOption("clip", "");
                        int clipSlot = builder.clipSlot(clipName);
                        ValuePin playRate = valuePin(index, node, "playRate", 1f, visited);
                        LoopMode loop = LoopMode.parse(node.stringOption("loop", "UseClip"), LoopMode.USE_CLIP);
                        yield new RetargetClipNode(retargeterRef, clipSlot, playRate, loop, nextStateSlot());
                    }
                    case NodeTypeIds.BLEND -> {
                        AnimNode a = poseInput(index, node, "a", visited, building, true);
                        AnimNode b = poseInput(index, node, "b", visited, building, true);
                        // Unreal's FAnimNode_TwoWayBlend: Alpha 0 and bAlphaBoolEnabled true by default
                        ValuePin alpha = valuePin(index, node, "alpha", 0f, visited);
                        ValuePin enabled = valuePin(index, node, "enabled", 1f, visited);
                        var settings = new TwoWayBlendSettings();
                        SettingsOptions.read(node, "", settings);
                        yield new BlendNode(
                                a,
                                b,
                                settings,
                                settingsPins(index, node, settings, visited),
                                alpha,
                                enabled,
                                nextStateSlot());
                    }
                    case NodeTypeIds.APPLY_ADDITIVE, NodeTypeIds.APPLY_MESH_SPACE_ADDITIVE -> {
                        AnimNode base = poseInput(index, node, "base", visited, building, true);
                        AnimNode additive = poseInput(index, node, "additive", visited, building, true);
                        // 1 by default, unlike a blend's 0: an additive with nothing wired to its alpha is
                        // meant to be on, and the base pose is what comes out when it is off either way
                        ValuePin alpha = valuePin(index, node, "alpha", 1f, visited);
                        yield new ApplyAdditiveNode(
                                base,
                                additive,
                                alpha,
                                NodeTypeIds.APPLY_MESH_SPACE_ADDITIVE.equals(node.typeId()),
                                nextStateSlot());
                    }
                    case NodeTypeIds.MAKE_DYNAMIC_ADDITIVE -> {
                        AnimNode base = poseInput(index, node, "base", visited, building, true);
                        AnimNode source = poseInput(index, node, "source", visited, building, true);
                        yield new MakeDynamicAdditiveNode(base, source, node.boolOption("meshSpace", false));
                    }
                    case NodeTypeIds.AIM_OFFSET -> {
                        int assetRef = assetReferenceLane(
                                index, node, "blendSpace", "an Aim Offset's Blend Space pin", visited);
                        String asset = node.stringOption("blendSpace", "");
                        if (assetRef < 0 && asset.isEmpty()) {
                            report.error(node.id(), "Aim Offset has no blend space assigned");
                            // its Base compiled all the same: left out, that branch was reported unreachable on top of
                            // the one real error
                            yield poseInput(index, node, "base", visited, building, true);
                        }
                        AnimNode base = poseInput(index, node, "base", visited, building, true);
                        ValuePin xPin = valuePin(index, node, "x", 0f, visited);
                        ValuePin yPin = valuePin(index, node, "y", 0f, visited);
                        ValuePin alpha = valuePin(index, node, "alpha", 1f, visited);
                        // One authored node, the two runtime nodes it means. Unreal fuses them into
                        // FAnimNode_RotationOffsetBlendSpace, a blend space player with a base pose pin;
                        // building it from the pieces we have keeps one implementation of each half.
                        // Rate 1 and no pin for it: the samples are poses at angles, not cycles, so "play
                        // it faster" means nothing. Unreal's node exposes no play rate either.
                        AnimNode samples = new BlendSpaceNode(
                                asset,
                                assetRef,
                                xPin,
                                yPin,
                                ValuePin.constant(1f),
                                syncGroupOf(node),
                                syncRoleOf(node),
                                nextStateSlot());
                        yield new ApplyAdditiveNode(base, samples, alpha, true, nextStateSlot());
                    }
                    case NodeTypeIds.BLEND_SPACE -> {
                        int assetRef = assetReferenceLane(
                                index, node, "blendSpace", "a Blend Space Player's Blend Space pin", visited);
                        String asset = node.stringOption("blendSpace", "");
                        if (assetRef < 0 && asset.isEmpty()) {
                            report.error(node.id(), "Blend Space has no asset assigned");
                            yield new BindPoseNode();
                        }
                        // the asset is resolved at bind time, not here: it is shared, and baking its samples
                        // into every graph that references it would mean re-saving them all after an edit
                        // (doc 06 Q5)
                        ValuePin xPin = valuePin(index, node, "x", 0f, visited);
                        ValuePin yPin = valuePin(index, node, "y", 0f, visited);
                        ValuePin ratePin = valuePin(index, node, "playRate", 1f, visited);
                        yield new BlendSpaceNode(
                                asset,
                                assetRef,
                                xPin,
                                yPin,
                                ratePin,
                                syncGroupOf(node),
                                syncRoleOf(node),
                                nextStateSlot());
                    }
                    case NodeTypeIds.SLOT -> {
                        AnimNode source = poseInput(index, node, "source", visited, building, true);
                        String slotName = node.stringOption("slotName", "");
                        String slot = slotName.isEmpty() ? MontageSlotTrack.DEFAULT_SLOT : slotName;
                        warnDuplicateSlot(node.id(), slot);
                        yield new SlotNode(
                                slot,
                                source,
                                node.boolOption("montagesFromMain", false),
                                node.boolOption("alwaysUpdateSourcePose", false),
                                nextStateSlot());
                    }
                    case NodeTypeIds.ANIM_DYNAMICS -> {
                        AnimNode source = poseInput(index, node, "source", visited, building, true);
                        ValuePin alphaPin = valuePin(index, node, "alpha", 1f, visited);
                        ValuePin enabledPin = valuePin(index, node, "enabled", 1f, visited);
                        var alpha = new SkeletalControlAlpha();
                        SettingsOptions.read(node, "", alpha);
                        // the option ids are Unreal's property names — see AnimDynamicsSettings for the table
                        var settings = new AnimDynamicsSettings();
                        settings.chain = node.boolOption("chain", settings.chain);
                        settings.simulationSpace = enumOption(
                                node, "simulationSpace", AnimPhysSimSpaceType.class, settings.simulationSpace);
                        settings.relativeSpaceBone = BoneName.of(node.stringOption("relativeSpaceBone", ""));
                        settings.doUpdate = node.boolOption("doUpdate", settings.doUpdate);
                        settings.doEval = node.boolOption("doEval", settings.doEval);
                        settings.gravityScale = node.floatOption("gravityScale", settings.gravityScale);
                        settings.useGravityOverride =
                                node.boolOption("useGravityOverride", settings.useGravityOverride);
                        vectorOption(node, "gravityOverride", settings.gravityOverride);
                        settings.gravityOverrideInSimSpace =
                                node.boolOption("gravityOverrideInSimSpace", settings.gravityOverrideInSimSpace);
                        settings.angularSpringConstant =
                                node.floatOption("angularSpringConstant", settings.angularSpringConstant);
                        settings.linearSpringConstant =
                                node.floatOption("linearSpringConstant", settings.linearSpringConstant);
                        settings.linearDamping = node.floatOption("linearDamping", settings.linearDamping);
                        settings.angularDamping = node.floatOption("angularDamping", settings.angularDamping);
                        vectorOption(node, "externalForce", settings.externalForce);
                        settings.enableWind = node.boolOption("enableWind", settings.enableWind);
                        settings.windScale = node.floatOption("windScale", settings.windScale);
                        settings.componentLinearAccScale =
                                node.floatOption("componentLinearAccScale", settings.componentLinearAccScale);
                        settings.componentLinearVelScale =
                                node.floatOption("componentLinearVelScale", settings.componentLinearVelScale);
                        settings.componentAppliedLinearAccClamp = node.floatOption(
                                "componentAppliedLinearAccClamp", settings.componentAppliedLinearAccClamp);
                        settings.simSpaceAngularAlpha =
                                node.floatOption("simSpaceAngularAlpha", settings.simSpaceAngularAlpha);
                        vectorOption(node, "externalAngularVelocity", settings.externalAngularVelocity);
                        settings.maxAngularVelocity =
                                node.floatOption("maxAngularVelocity", settings.maxAngularVelocity);
                        settings.maxAngularAcceleration =
                                node.floatOption("maxAngularAcceleration", settings.maxAngularAcceleration);
                        settings.angularBiasOverride =
                                node.floatOption("angularBiasOverride", settings.angularBiasOverride);
                        settings.resetDistance = node.floatOption("resetDistance", settings.resetDistance);
                        settings.numSolverIterationsPreUpdate =
                                node.intOption("numSolverIterationsPreUpdate", settings.numSolverIterationsPreUpdate);
                        settings.numSolverIterationsPostUpdate =
                                node.intOption("numSolverIterationsPostUpdate", settings.numSolverIterationsPostUpdate);
                        settings.substepHz = node.intOption("substepHz", settings.substepHz);
                        // each list is one string of rows separated by ';' — see AnimDynamicsEditorNode.ROW_SEPARATOR
                        var bodies = rowsOption(node, "bodies", AnimPhysBodyDefinition::parse);
                        var spheres = rowsOption(node, "sphericalLimits", AnimPhysSphericalLimit::parse);
                        var planes = rowsOption(node, "planarLimits", AnimPhysPlanarLimit::parse);
                        yield new AnimDynamicsNode(
                                source,
                                alpha,
                                alphaPin,
                                enabledPin,
                                node.stringOption("rootBone", ""),
                                node.stringOption("tipBone", ""),
                                settings,
                                bodies,
                                spheres,
                                planes,
                                nextStateSlot());
                    }
                    case NodeTypeIds.OBSERVE_BONE -> {
                        var settings = new ObserveBoneSettings();
                        SettingsOptions.read(node, "", settings);
                        yield new ObserveBoneNode(
                                skeletalControlLinks(index, node, visited, building),
                                node.stringOption("bone", ""),
                                settings,
                                nextStateSlot());
                    }
                    case NodeTypeIds.MODIFY_BONE -> {
                        var settings = new ModifyBoneSettings();
                        SettingsOptions.read(node, "", settings);
                        yield new ModifyBoneNode(
                                skeletalControlLinks(index, node, visited, building),
                                node.stringOption("bone", ""),
                                settings,
                                vectorPin(index, node, "translation", 0f, 0f, 0f, visited),
                                vectorPin(index, node, "rotation", 0f, 0f, 0f, visited),
                                vectorPin(index, node, "scale", 1f, 1f, 1f, visited),
                                nextStateSlot());
                    }
                    case NodeTypeIds.TWO_BONE_IK -> {
                        var settings = new TwoBoneIKSettings();
                        SettingsOptions.read(node, "", settings);
                        yield new TwoBoneIKNode(
                                skeletalControlLinks(index, node, visited, building),
                                node.stringOption("ikBone", ""),
                                node.stringOption("lowerBone", ""),
                                settings,
                                vectorPin(index, node, "effectorLocation", 0f, 0f, 0f, visited),
                                vectorPin(index, node, "jointTargetLocation", 0f, 0f, 0f, visited),
                                nextStateSlot());
                    }
                    case NodeTypeIds.FABRIK -> {
                        var settings = new FabrikSettings();
                        SettingsOptions.read(node, "", settings);
                        yield new FabrikNode(
                                skeletalControlLinks(index, node, visited, building),
                                node.stringOption("tipBone", ""),
                                node.stringOption("rootBone", ""),
                                settings,
                                vectorPin(index, node, "effectorLocation", 0f, 0f, 0f, visited),
                                nextStateSlot());
                    }
                    case NodeTypeIds.CCDIK -> {
                        var settings = new CcdIkSettings();
                        SettingsOptions.read(node, "", settings);
                        yield new CcdIkNode(
                                skeletalControlLinks(index, node, visited, building),
                                node.stringOption("tipBone", ""),
                                node.stringOption("rootBone", ""),
                                settings,
                                vectorPin(index, node, "effectorLocation", 0f, 0f, 0f, visited),
                                nextStateSlot());
                    }
                    case NodeTypeIds.APPLY_LIMITS -> {
                        var rows = rowsOption(node, "limits", AngularRangeLimit::parse);
                        yield new ApplyLimitsNode(
                                skeletalControlLinks(index, node, visited, building), rows, nextStateSlot());
                    }
                    case NodeTypeIds.SPLINE_IK -> {
                        var settings = new SplineIkSettings();
                        SettingsOptions.read(node, "", settings);
                        var points = rowsOption(node, "controlPoints", SplineControlPoint::parse);
                        yield new SplineIkNode(
                                skeletalControlLinks(index, node, visited, building),
                                node.stringOption("startBone", ""),
                                node.stringOption("endBone", ""),
                                settings,
                                settingsPins(index, node, settings, visited),
                                points,
                                nextStateSlot());
                    }
                    case NodeTypeIds.LEG_IK -> {
                        var settings = new LegIKSettings();
                        SettingsOptions.read(node, "", settings);
                        var legs = rowsOption(node, "legs", LegIKDefinition::parse);
                        yield new LegIKNode(
                                skeletalControlLinks(index, node, visited, building),
                                settings,
                                settingsPins(index, node, settings, visited),
                                legs,
                                nextStateSlot());
                    }
                    case NodeTypeIds.FOOT_PLACEMENT -> {
                        var settings = new FootPlacementSettings();
                        SettingsOptions.read(node, "", settings);
                        var legs = rowsOption(node, "legs", FootPlacementLegDefinition::parse);
                        yield new FootPlacementNode(
                                skeletalControlLinks(index, node, visited, building), settings, legs, nextStateSlot());
                    }
                    case NodeTypeIds.STRIDE_WARPING -> {
                        var settings = new StrideWarpingSettings();
                        SettingsOptions.read(node, "", settings);
                        var warpFeet = rowsOption(node, "feet", StrideWarpingFootDefinition::parse);
                        yield new StrideWarpingNode(
                                skeletalControlLinks(index, node, visited, building),
                                settings,
                                settingsPins(index, node, settings, visited),
                                warpFeet,
                                vectorPin(index, node, "strideDirection", 0f, 0f, -1f, visited),
                                valuePin(index, node, "strideScale", 1f, visited),
                                valuePin(index, node, "locomotionSpeed", 0f, visited),
                                nextStateSlot());
                    }
                    case NodeTypeIds.ORIENTATION_WARPING -> {
                        var settings = new OrientationWarpingSettings();
                        SettingsOptions.read(node, "", settings);
                        // what OrientationWarpingNode.isValidToEvaluate needs before it does anything at all
                        if (settings.spineBones.replace(';', ' ').isBlank()) {
                            report.warning(node.id(), "no spine bones: the node does nothing");
                        }
                        if (settings.ikFootRootBone.name().isEmpty()) {
                            report.warning(node.id(), "no IK foot root bone: the node does nothing");
                        }
                        if (settings.ikFootBones.replace(';', ' ').isBlank()) {
                            report.warning(node.id(), "no IK foot bones: the node does nothing");
                        }
                        // Optional, -1 when unset rather than an error: the clip is only for the look-ahead,
                        // and a node without one still warps, it just cannot see past this frame. Unreal's
                        // null CurrentAnimAsset likewise skips the prediction and nothing else. Wired, the
                        // clip comes from a variable each frame, as a Sequence Player's does.
                        int aheadLane = assetReferenceLane(
                                index, node, "currentClip", "an Orientation Warping's Current Clip pin", visited);
                        String ahead = node.stringOption("currentClip", "");
                        int aheadSlot = aheadLane >= 0 || ahead.isEmpty() ? -1 : builder.clipSlot(ahead);
                        yield new OrientationWarpingNode(
                                skeletalControlLinks(index, node, visited, building),
                                settings,
                                settingsPins(index, node, settings, visited),
                                valuePin(index, node, "orientationAngle", 0f, visited),
                                valuePin(index, node, "locomotionAngle", 0f, visited),
                                vectorPin(index, node, "locomotionDirection", 0f, 0f, 0f, visited),
                                vectorPin(index, node, "manualRootMotionVelocity", 0f, 0f, 0f, visited),
                                aheadSlot,
                                aheadLane,
                                valuePin(index, node, "clipTime", 0f, visited),
                                nextStateSlot());
                    }
                    case NodeTypeIds.LOOK_AT -> {
                        var settings = new LookAtSettings();
                        SettingsOptions.read(node, "", settings);
                        yield new LookAtNode(
                                skeletalControlLinks(index, node, visited, building),
                                node.stringOption("bone", ""),
                                settings,
                                settingsPins(index, node, settings, visited),
                                vectorPin(index, node, "lookAtLocation", 1f, 0f, 0f, visited),
                                nextStateSlot());
                    }
                    case NodeTypeIds.RIGID_BODY -> {
                        var settings = new RigidBodySettings();
                        SettingsOptions.read(node, "", settings);
                        int overrideLane = assetReferenceLane(
                                index,
                                node,
                                "overridePhysicsAsset",
                                "a Rigid Body's Override Physics Asset pin",
                                visited);
                        yield new RigidBodyNode(
                                skeletalControlLinks(index, node, visited, building),
                                settings,
                                settingsPins(index, node, settings, visited),
                                overrideLane >= 0 ? "" : node.stringOption("overridePhysicsAsset", ""),
                                overrideLane,
                                nextStateSlot());
                    }
                    case NodeTypeIds.CONTROL_RIG -> {
                        var settings = new ControlRigNodeSettings();
                        SettingsOptions.read(node, "", settings);
                        int rigLane = assetReferenceLane(
                                index, node, "controlRig", "a Control Rig node's Control Rig pin", visited);
                        yield new ControlRigNode(
                                skeletalControlLinks(index, node, visited, building),
                                settings,
                                controlRigBindings(index, node, visited),
                                rigLane >= 0 ? "" : node.stringOption("controlRig", ""),
                                rigLane,
                                nextStateSlot());
                    }
                    case NodeTypeIds.LAYERED_BLEND_PER_BONE -> compileLayeredBlend(index, node, visited, building);
                    case NodeTypeIds.STATE_MACHINE -> compileStateMachineNode(index, node, visited);
                    case NodeTypeIds.BLEND_BOOL -> {
                        AnimNode truePose = poseInput(index, node, "true", visited, building, true);
                        AnimNode falsePose = poseInput(index, node, "false", visited, building, true);
                        ValuePin active = valuePin(index, node, "active", 0f, visited);
                        int profile = blendListProfile(node, "blendProfile");
                        // Unreal's bUseSeperateBlendProfileForFalse: unticked, false fades with the same profile as
                        // true
                        int falseProfile = node.boolOption("useSeparateBlendProfileForFalse", false)
                                ? blendListProfile(node, "blendProfileForFalse")
                                : profile;
                        yield new BlendPosesByBoolNode(
                                truePose,
                                falsePose,
                                active,
                                pinnableValuePin(index, node, "trueBlendTime", BLEND_LIST_TIME, visited),
                                pinnableValuePin(index, node, "falseBlendTime", BLEND_LIST_TIME, visited),
                                blendListSettings(node),
                                profile,
                                falseProfile,
                                nextStateSlot());
                    }
                    case NodeTypeIds.BLEND_INT -> {
                        int count = Math.max(1, Math.min(BlendPosesByIntNode.MAX_POSES, node.intOption("count", 2)));
                        AnimNode[] poses = new AnimNode[count];
                        ValuePin[] blendTimes = new ValuePin[count];
                        for (int i = 0; i < count; i++) {
                            poses[i] = poseInput(index, node, "pose" + i, visited, building, true);
                            blendTimes[i] = pinnableValuePin(index, node, "blendTime" + i, BLEND_LIST_TIME, visited);
                        }
                        ValuePin indexPin = valuePin(index, node, "index", 0f, visited);
                        yield new BlendPosesByIntNode(
                                poses,
                                indexPin,
                                blendTimes,
                                blendListSettings(node),
                                blendListProfile(node, "blendProfile"),
                                nextStateSlot());
                    }
                    case NodeTypeIds.INERTIALIZATION -> {
                        var settings = new InertializationSettings();
                        SettingsOptions.read(node, "", settings);
                        yield new InertializationNode(
                                poseInput(index, node, "source", visited, building, true),
                                blendListProfile(node, "defaultBlendProfile"),
                                WarpBoneRow.names(node.stringOption("filteredBones", "")),
                                CurveNameRow.names(node.stringOption("filteredCurves", "")),
                                settings,
                                nextStateSlot());
                    }
                    case NodeTypeIds.DEAD_BLENDING -> {
                        var settings = new DeadBlendingSettings();
                        SettingsOptions.read(node, "", settings);
                        String problem = settings.defaultBlendMode == AlphaBlendOption.CUSTOM
                                ? customCurveProblem(settings.defaultCustomBlendCurve)
                                : null;
                        if (problem != null) {
                            report.warning(node.id(), "default blend mode is Custom but " + problem);
                        }
                        yield new DeadBlendingNode(
                                poseInput(index, node, "source", visited, building, true),
                                blendListProfile(node, "defaultBlendProfile"),
                                WarpBoneRow.names(node.stringOption("filteredBones", "")),
                                CurveNameRow.names(node.stringOption("filteredCurves", "")),
                                CurveNameRow.names(node.stringOption("extrapolationFilteredCurves", "")),
                                settings,
                                nextStateSlot());
                    }
                    case NodeTypeIds.USE_CACHED_POSE -> {
                        String name = node.stringOption("name", "");
                        Integer cacheIndex = currentBodyCaches.get(name);
                        if (cacheIndex == null) {
                            report.error(node.id(), "unknown cached pose: '" + name + "'");
                            yield new BindPoseNode();
                        }
                        if (cacheCompiling.contains(cacheIndex)) {
                            report.error(node.id(), "cached pose cycle through '" + name + "'");
                            yield new BindPoseNode();
                        }
                        yield new UseCachedPoseNode(cacheIndex);
                    }
                    case NodeTypeIds.SAVE_CACHED_POSE -> {
                        report.error(node.id(), "Save Cached Pose has no pose output — read it with Use Cached Pose");
                        yield new BindPoseNode();
                    }
                    case NodeTypeIds.LINKED_ANIM_LAYER -> compileLinkedAnimLayer(index, node, visited, building);
                    case NodeTypeIds.LAYER_INPUT_POSE -> {
                        if (currentLayerInputs < 0) {
                            report.error(node.id(), "Input Pose is only available inside an animation layer");
                            yield new BindPoseNode();
                        }
                        if (cacheCompiling.size() > layerCacheDepth) {
                            // A cache declared INSIDE this layer body is evaluated by the instance's own
                            // cache pass, outside any layer call, so the input pose would not be published
                            // yet — bind pose with no explanation.
                            //
                            // Depth, not emptiness: a cache the CALLER is inside is a different matter. The
                            // call site is evaluated as part of that cache's subtree, which means the layer
                            // publishes its inputs exactly as it would anywhere else. Rejecting that case
                            // too was a false error on a graph that works.
                            report.error(node.id(), "Input Pose cannot be read inside a Save Cached Pose subtree");
                            yield new BindPoseNode();
                        }
                        int inputIndex = node.intOption("index", 0);
                        if (inputIndex < 0) {
                            // the front-end could not resolve the input this node names against the
                            // layer's current signature — it was renamed out from under it, or removed
                            report.error(node.id(), "Input Pose reads an input this layer no longer declares");
                            yield new BindPoseNode();
                        }
                        if (inputIndex >= currentLayerInputs) {
                            report.error(
                                    node.id(),
                                    "Input Pose " + inputIndex + " is out of range: this layer declares "
                                            + currentLayerInputs + " input pose(s)");
                            yield new BindPoseNode();
                        }
                        yield new LayerInputPoseNode(inputIndex);
                    }
                    case NodeTypeIds.POSE_SNAPSHOT -> new PoseSnapshotNode(node.stringOption("snapshotName", ""));
                    case NodeTypeIds.COPY_POSE_FROM_MESH ->
                        new CopyPoseFromMeshNode(
                                assetReferenceLane(
                                        index, node, "source", "a Copy Pose From Mesh's Source pin", visited),
                                node.boolOption("useAttachedParent", false),
                                node.boolOption("copyCurves", false),
                                node.boolOption("useMeshPose", false),
                                node.stringOption("rootBoneToCopy", ""),
                                nextStateSlot());
                    default -> {
                        PoseNodeCompiler added = PoseNodeCompilers.get(node.typeId());
                        if (added == null) {
                            report.error(node.id(), "not a pose node: " + node.typeId());
                            yield new BindPoseNode();
                        }
                        yield compileAdded(added, index, node, visited, building);
                    }
                };
        building.remove(node.id());
        // the one place every pose node of every body (main graph, state bodies, cache subtrees)
        // passes through — so one call here covers the whole document
        registerDebugNode(node.id(), result);
        return result;
    }

    /**
     * A pose node another mod added ({@link PoseNodeCompilers}), handed what ES's own nodes are compiled with. A
     * compiler that throws fails this blueprint's compile with what it threw, not the load of everything after it.
     */
    private AnimNode compileAdded(
            PoseNodeCompiler added, GraphIndex index, IRNode node, Set<UUID> visited, Set<UUID> building) {
        PoseNodeCompiler.Context context = new PoseNodeCompiler.Context() {
            @Override
            public IRNode node() {
                return node;
            }

            @Override
            public AnimNode poseInput(String port) {
                return AnimGraphCompiler.this.poseInput(index, node, port, visited, building, true);
            }

            @Override
            public ValuePin valuePin(String port, float fallback) {
                return AnimGraphCompiler.this.valuePin(index, node, port, fallback, visited);
            }

            @Override
            public VectorPin vectorPin(String port, float x, float y, float z) {
                return AnimGraphCompiler.this.vectorPin(index, node, port, x, y, z, visited);
            }

            @Override
            public SkeletalControlNode.Links skeletalControlLinks() {
                return AnimGraphCompiler.this.skeletalControlLinks(index, node, visited, building);
            }

            @Override
            public int nextStateSlot() {
                return AnimGraphCompiler.this.nextStateSlot();
            }

            @Override
            public void error(String text) {
                report.error(node.id(), text);
            }

            @Override
            public void warning(String text) {
                report.warning(node.id(), text);
            }
        };
        try {
            AnimNode compiled = added.compile(context);
            if (compiled != null) {
                return compiled;
            }
            report.error(node.id(), node.typeId() + " compiled to nothing");
        } catch (RuntimeException e) {
            report.error(node.id(), node.typeId() + " failed to compile: " + e);
        }
        return new BindPoseNode();
    }

    /**
     * A call to an animation layer. The Self implementation is compiled inline right here, so a
     * layer called from two places gets two independent sets of state slots — which is what makes
     * it a function rather than a shared singleton.
     */
    private AnimNode compileLinkedAnimLayer(GraphIndex index, IRNode node, Set<UUID> visited, Set<UUID> building) {
        String name = node.stringOption("layer", "");
        if (name.isEmpty()) {
            report.error(node.id(), "Linked Anim Layer has no layer assigned");
            return new BindPoseNode();
        }
        IRLayer layer = layerSignatures.get(name);
        if (layer == null) {
            report.error(
                    node.id(),
                    "unknown animation layer: '" + name + "'"
                            + (layerSignatures.isEmpty()
                                    ? " (this blueprint declares none)"
                                    : " (declared: " + String.join(", ", layerSignatures.keySet()) + ")"));
            return new BindPoseNode();
        }
        List<String> inputNames = layer.inputs();
        AnimNode[] inputs = new AnimNode[inputNames.size()];
        for (int i = 0; i < inputs.length; i++) {
            // unconnected is legal and common: a full-body layer ignores its input, and warning
            // about it would train authors to ignore warnings
            inputs[i] = poseInput(index, node, "in" + i, visited, building, false);
        }
        AnimNode self = compileLayerBody(layer, node.id());
        return new LinkedAnimLayerNode(name, inputNames.toArray(new String[0]), inputs, self, nextStateSlot());
    }

    private AnimNode compileSequencePlayer(GraphIndex index, IRNode node, Set<UUID> visited) {
        int clipRef = assetReferenceLane(index, node, "clip", "a Sequence Player's Clip pin", visited);
        int slot = -1;
        if (clipRef < 0) {
            String clip = node.stringOption("clip", "");
            if (clip.isEmpty()) {
                report.error(node.id(), "Sequence Player has no clip assigned");
                return new BindPoseNode();
            }
            slot = builder.clipSlot(clip);
        }
        ValuePin playRate = valuePin(index, node, "playRate", 1f, visited);
        LoopMode loop = LoopMode.parse(node.stringOption("loop", "UseClip"), LoopMode.USE_CLIP);
        ValuePin loopPin = loopPin(index, node, loop, visited);
        // pinnableValuePin, not floatOption: a setting the author may promote to a pin has to be read
        // as a pin, or promoting it gives a port whose wire the compiler never looks at (the clip pin
        // once had exactly that bug). Unwired, it reads the setting, so an unpinned node is unchanged.
        ValuePin startPosition = pinnableValuePin(index, node, "startPosition", 0f, visited);
        return new SequencePlayerNode(
                slot,
                clipRef,
                playRate,
                loop,
                loopPin,
                startPosition,
                syncGroupOf(node),
                syncRoleOf(node),
                nextStateSlot());
    }

    /**
     * The Sequence Player's Loop, when the author promoted it — Unreal's {@code bLoopAnimation},
     * a pin there too. {@code null} while it is an ordinary setting.
     *
     * <p>Its own case because the pin's type is not the setting's: three answers as a setting ("follow
     * the clip" is one), two as a wire. So the setting keeps its string and the pin's value is read
     * from {@code pin.loop} rather than through it.
     */
    @Nullable
    private ValuePin loopPin(GraphIndex index, IRNode node, LoopMode authored, Set<UUID> visited) {
        float authoredAsPin = authored == LoopMode.LOOP ? 1f : 0f;
        if (index.singleIncoming(node.id(), "loop", report) != null) {
            return valuePin(index, node, "loop", authoredAsPin, visited);
        }
        Object unwired = node.options().get("pin.loop");
        return unwired instanceof Boolean forced ? ValuePin.constant(forced ? 1f : 0f) : null;
    }

    /**
     * A numeric setting an author may promote to a pin, read whichever way it currently is.
     *
     * <p>Three states: not pinned, so there is no port and the setting is the value; pinned and
     * unwired, where the front-end has already copied the port's constant over the setting; pinned
     * and wired, an ordinary expression pin.
     *
     * <p>The difference from {@link #valuePin} is the fallback: that one falls back to the caller's
     * literal rather than the setting, so an unpinned node would compile as if the author had never
     * touched it.
     */
    private ValuePin pinnableValuePin(GraphIndex index, IRNode node, String id, float fallback, Set<UUID> visited) {
        float authored = node.floatOption(id, fallback);
        if (index.singleIncoming(node.id(), id, report) == null) {
            return ValuePin.constant(authored);
        }
        return valuePin(index, node, id, authored, visited);
    }

    /**
     * The settings-table fields an author pinned and wired, for the node to write into its
     * instance's copy each update ({@link SettingsPins}). Call after {@link SettingsOptions#read}:
     * the table's values are what a pin falls back to.
     *
     * <p>A pinned field with no wire is not here and needs nothing — the front-end copied its port's
     * constant over the option, so the read already has it.
     */
    private SettingsPins settingsPins(GraphIndex index, IRNode node, Object settings, Set<UUID> visited) {
        List<SettingsPins.Entry> entries = new ArrayList<>();
        for (java.lang.reflect.Field field : settings.getClass().getFields()) {
            if (!SettingsOptions.isPinnable(field)
                    || index.singleIncoming(node.id(), field.getName(), report) == null) {
                continue;
            }
            try {
                if (field.getType() == Vector3f.class) {
                    Vector3f authored = (Vector3f) field.get(settings);
                    entries.add(new SettingsPins.Entry(
                            vectorPin(index, node, field.getName(), authored.x, authored.y, authored.z, visited),
                            field));
                    continue;
                }
                float authored = field.getType() == boolean.class
                        ? (field.getBoolean(settings) ? 1f : 0f)
                        : field.getFloat(settings);
                entries.add(new SettingsPins.Entry(valuePin(index, node, field.getName(), authored, visited), field));
            } catch (IllegalAccessException e) {
                throw new IllegalStateException("cannot read " + field.getName(), e);
            }
        }
        return entries.isEmpty() ? SettingsPins.NONE : new SettingsPins(entries);
    }

    /**
     * The reference lane a wired asset pin reads from, or {@code -1} when the pin is not wired —
     * the ordinary case, where the node's own setting names the asset (design doc 39 §8).
     *
     * <p>Only a variable's getter can drive one, by necessity: every other pin on a pose node compiles
     * to an {@code ExprProgram}, a register machine over floats, and no register can hold an asset
     * ({@code ExprCompiler#compileVarGet}). A getter's value is a lane on the instance with a
     * compile-time index. Anything else is reported rather than compiled into a player that keeps its
     * old asset.
     *
     * <p>Which kind of asset is not checked here: the pin carries the kind's own {@code TypeHandle},
     * so the editor refuses a mismatched wire. Core knows nothing about asset kinds.
     *
     * @param what how to name this pin in an error, e.g. {@code "a Sequence Player's Clip pin"}
     */
    private int assetReferenceLane(GraphIndex index, IRNode node, String port, String what, Set<UUID> visited) {
        IRWire wire = index.singleIncoming(node.id(), port, report);
        if (wire == null) {
            return -1;
        }
        IRNode source = index.byId.get(wire.fromNode());
        if (source == null) {
            report.error(node.id(), "the wire into '" + port + "' comes from a missing node");
            return -1;
        }
        if (!"var.get".equals(source.typeId())) {
            report.error(
                    node.id(),
                    what + " can only be driven by a variable of that asset type —"
                            + " unwire it and set the asset in the Inspector, or drag the variable in"
                            + " from the Blueprint tab");
            return -1;
        }
        // Marked reached here: other pins mark their source inside the expression compiler, which this
        // path skips, so otherwise the getter is reported as an unreachable node.
        visited.add(source.id());
        String name = source.stringOption("var", "");
        int variable = params.indexOf(name);
        if (variable < 0) {
            report.error(source.id(), "unknown variable: '" + name + "'");
            return -1;
        }
        if (!params.type(variable).isReference()) {
            report.error(
                    node.id(),
                    "'" + name + "' is a " + params.type(variable).displayName() + ", and " + what
                            + " needs an asset variable");
            return -1;
        }
        int lane = params.refIndexOf(name);
        if (lane < 0) {
            report.error(node.id(), "'" + name + "' has no reference lane on the instance");
            return -1;
        }
        return lane;
    }

    /** Players naming the same group share a phase (design doc 06 §7); blank = unsynced. */
    private int syncGroupOf(IRNode node) {
        return builder.syncGroup(node.stringOption("syncGroup", ""));
    }

    private static SyncRole syncRoleOf(IRNode node) {
        return SyncRole.parse(node.stringOption("syncRole", ""));
    }

    /**
     * One Slot node per slot name in a blueprint, as Unreal warns ("SLOTNODE … already exists. Remove duplicates",
     * {@code FAnimInstanceProxy::RegisterSlotNodeWithAnimInstance}). Two of them both play the slot's montages, so where
     * both are in the pose a montage counts twice. By node, not by visit: a layer body is compiled once per call site
     * and once more on its own.
     */
    private void warnDuplicateSlot(UUID node, String slot) {
        UUID first = slotOwners.putIfAbsent(slot, node);
        if (first != null && !first.equals(node)) {
            report.warning(
                    node,
                    "another Slot node already plays slot '" + slot + "': where both are in the pose, a montage on it"
                            + " counts twice (an additive one is added twice, its curves summed twice). Keep one");
        }
    }

    private AnimNode compileLayeredBlend(GraphIndex index, IRNode node, Set<UUID> visited, Set<UUID> building) {
        int layerCount = node.intOption("layers", 0);
        if (layerCount <= 0) {
            report.error(node.id(), "Layered Blend Per Bone needs at least one layer");
            return new BindPoseNode();
        }
        // Unreal's ELayeredBoneBlendMode: the filter written on the node, or a shared Blend Mask asset
        // per layer. Both, for the reason Unreal keeps both: a one-off "everything above the spine" is
        // not worth an asset, and an upper-body mask used by four layers must not be written out four
        // times.
        boolean useMasks = "BlendMask".equalsIgnoreCase(node.stringOption("blendMode", "BranchFilter"));
        AnimNode base = poseInput(index, node, "base", visited, building, true);
        AnimNode[] layers = new AnimNode[layerCount];
        ValuePin[] weights = new ValuePin[layerCount];
        int[] maskIndices = new int[layerCount];
        for (int i = 0; i < layerCount; i++) {
            layers[i] = poseInput(index, node, "blend" + i, visited, building, true);
            weights[i] = valuePin(index, node, "weight" + i, 1f, visited);
            maskIndices[i] = builder.profileSlot(useMasks ? maskAssetSlot(node, i) : branchFilterSlot(node, i));
        }
        // absent on a graph saved before the option existed: Unreal's default, Override
        CurveBlendOption curveBlend = CurveBlendOption.parse(node.stringOption("curveBlendOption", ""));
        // absent on a graph saved before they existed: the defaults, which are how the node always played
        var settings = new LayeredBlendSettings();
        SettingsOptions.read(node, "", settings);
        if (settings.rootSpaceRotationBlend && !settings.meshSpaceRotationBlend) {
            report.warning(node.id(), "root space rotation blend does nothing without mesh space rotation blend");
        }
        return new LayeredBlendPerBoneNode(base, layers, weights, maskIndices, curveBlend, settings, nextStateSlot());
    }

    /** A blend list's blend time when the IR carries none — Unreal's {@code AddPose}, {@code BlendTime.Add(0.1f)}. */
    private static final float BLEND_LIST_TIME = 0.1f;

    /**
     * A blend list's settings table. An unknown blend type or update mode falls back to the default and an unreadable
     * curve to none — linear — as a transition's do: a fade is a look, and a graph written by a newer build must still
     * play.
     */
    private BlendListSettings blendListSettings(IRNode node) {
        var settings = new BlendListSettings();
        SettingsOptions.read(node, "", settings);
        String problem =
                settings.blendType == AlphaBlendOption.CUSTOM ? customCurveProblem(settings.customBlendCurve) : null;
        if (problem != null) {
            report.warning(node.id(), "blend type is Custom but " + problem);
        }
        return settings;
    }

    /**
     * What is wrong with a Custom blend's curve, as the end of a warning, or null. No keys (the Linear it is shown
     * as, never edited) is legal and linear, but almost certainly an author who picked the mode and never drew
     * anything. Keys all at one time give the blend no range to read across, so it holds one value the whole way;
     * Unreal reads it so too.
     */
    @Nullable
    private static String customCurveProblem(RichCurve curve) {
        if (curve.isEmpty()) {
            return "its curve was never drawn, so the blend is linear";
        }
        if (curve.firstKey().time == curve.lastKey().time) {
            return String.format(
                    Locale.ROOT,
                    "its curve's keys are all at one time, so the blend holds at %.2f "
                            + "the whole way instead of blending",
                    AlphaBlendOption.CUSTOM.apply(0f, curve));
        }
        return null;
    }

    /** A blend list's blend profile slot, or −1 for none: a slot is registered only when one is named. */
    private int blendListProfile(IRNode node, String option) {
        String name = node.stringOption(option, "");
        return name.isEmpty()
                ? -1
                : builder.profileSlot(BlendProfileSlot.named(name, BlendProfileSlot.Usage.TRANSITION));
    }

    /** A layer's Blend Mask, named on the node and looked up on the bound skeleton. */
    private BlendProfileSlot maskAssetSlot(IRNode node, int layer) {
        String name = node.stringOption("layer" + layer + ".mask", "");
        if (name.isEmpty()) {
            report.warning(node.id(), "layer " + layer + " has no blend mask (layer has no effect)");
        }
        return BlendProfileSlot.named(name, BlendProfileSlot.Usage.MASK);
    }

    /**
     * A layer's inline branch filter, as a profile. Depths go through as written: the binding runs
     * Unreal's falloff ({@code BranchFilterWeights}), so {@code spine_01:3} ramps in over three bones
     * as it does in Unreal.
     */
    private BlendProfileSlot branchFilterSlot(IRNode node, int layer) {
        Object bones = node.options().get("layer" + layer + ".bones");
        Object depths = node.options().get("layer" + layer + ".depths");
        if (!(bones instanceof String[] boneArray)
                || !(depths instanceof int[] depthArray)
                || boneArray.length != depthArray.length) {
            report.warning(node.id(), "layer " + layer + " has no branch filter (layer has no effect)");
            return BlendProfileSlot.inline(new String[0], new int[0], BlendProfileSlot.Usage.MASK);
        }
        if (boneArray.length == 0) {
            report.warning(node.id(), "layer " + layer + " has an empty branch filter (layer has no effect)");
        }
        return BlendProfileSlot.inline(boneArray, depthArray, BlendProfileSlot.Usage.MASK);
    }

    private AnimNode compileStateMachineNode(GraphIndex index, IRNode node, Set<UUID> visited) {
        IRGraph nested = index.ir.nested().get(node.id().toString());
        if (nested == null) {
            report.error(node.id(), "state machine has no nested graph");
            return new BindPoseNode();
        }
        if (!IRGraph.STATE_MACHINE.equals(nested.graphType())) {
            report.error(node.id(), "nested graph of a state machine node must be a state_machine graph");
            return new BindPoseNode();
        }
        CompiledStateMachine machine =
                compileStateMachine(nested, node.id(), node.stringOption("name", "State Machine"));
        if (machine == null) {
            return new BindPoseNode();
        }
        StateMachineNode compiled = new StateMachineNode(machine, nextStateSlot());
        // so a state machine canvas finds its machine from any state it draws
        for (int i = 0; i < machine.stateCount(); i++) {
            UUID uid = machine.state(i).uid();
            if (uid != null) {
                builder.assignDebugMachine(uid, compiled);
            }
        }
        return compiled;
    }

    // ---- state machine graphs

    private CompiledStateMachine compileStateMachine(IRGraph graph, UUID ownerNode, String machineName) {
        GraphIndex index = new GraphIndex(graph, report);
        List<IRNode> stateNodes = new ArrayList<>();
        IRNode entry = null;
        for (IRNode node : graph.nodes()) {
            switch (node.typeId()) {
                case NodeTypeIds.STATE -> stateNodes.add(node);
                case NodeTypeIds.ENTRY -> {
                    if (entry != null) {
                        report.error(node.id(), "more than one Entry node");
                    } else {
                        entry = node;
                    }
                }
                default -> report.warning(node.id(), "unexpected node in state machine graph: " + node.typeId());
            }
        }
        if (stateNodes.isEmpty()) {
            report.error(ownerNode, "state machine has no states");
            return null;
        }
        if (entry == null) {
            report.error(ownerNode, "state machine has no Entry node");
            return null;
        }
        Map<UUID, Integer> stateIndex = new HashMap<>();
        for (int i = 0; i < stateNodes.size(); i++) {
            stateIndex.put(stateNodes.get(i).id(), i);
        }
        // entry wire
        int entryTarget = -1;
        for (IRWire wire : graph.wires()) {
            if (wire.fromNode().equals(entry.id())) {
                Integer target = stateIndex.get(wire.toNode());
                if (target == null) {
                    report.error(entry.id(), "Entry is wired to something that is not a state");
                } else if (entryTarget >= 0) {
                    report.error(entry.id(), "Entry has more than one outgoing wire");
                } else {
                    entryTarget = target;
                }
            }
        }
        if (entryTarget < 0) {
            report.error(ownerNode, "Entry is not connected to a state");
            return null;
        }
        // transitions grouped per source state, in wire order
        List<List<TransitionDraft>> perState = new ArrayList<>();
        for (int i = 0; i < stateNodes.size(); i++) {
            perState.add(new ArrayList<>());
        }
        for (IRWire wire : graph.wires()) {
            if (wire.fromNode().equals(entry.id())) {
                continue;
            }
            Integer from = stateIndex.get(wire.fromNode());
            Integer to = stateIndex.get(wire.toNode());
            if (from == null || to == null) {
                report.warning(wire.fromNode(), "ignoring wire that does not connect two states");
                continue;
            }
            // Unreal's bDisabled: the transition is not baked, as Unreal's state machine compiler
            // skips it. Skipped here rather than flagged on the compiled transition, so a disabled one
            // costs nothing at runtime and cannot be half-considered by a future rule.
            if (wire.boolAttr("disabled", false)) {
                continue;
            }
            perState.get(from).add(compileTransition(graph, wire, to));
        }
        // states
        CompiledState[] states = new CompiledState[stateNodes.size()];
        for (int i = 0; i < stateNodes.size(); i++) {
            IRNode stateNode = stateNodes.get(i);
            String name = stateNode.stringOption("name", "State");
            IRGraph body = graph.nested().get(stateNode.id().toString());
            AnimNode poseRoot;
            if (body == null) {
                report.error(stateNode.id(), "state '" + name + "' has no nested graph");
                poseRoot = new BindPoseNode();
            } else if (!IRGraph.ANIMGRAPH.equals(body.graphType())) {
                report.error(stateNode.id(), "state '" + name + "' nested graph must be an animgraph");
                poseRoot = new BindPoseNode();
            } else {
                poseRoot = compileAnimGraphBody(body, false);
            }
            // a state's body root is updated with the state's own weight in the machine, which is
            // exactly what "is this state active / how far is the crossfade" needs
            registerDebugNode(stateNode.id(), poseRoot);
            List<TransitionDraft> drafts = perState.get(i);
            drafts.sort(Comparator.comparingInt(d -> d.priority)); // stable: ties keep wire order
            CompiledTransition[] transitions = new CompiledTransition[drafts.size()];
            for (int t = 0; t < transitions.length; t++) {
                transitions[t] = drafts.get(t).transition;
            }
            // Sequence Players AND Blend Spaces anchor exit time / Playback Ratio (doc 06 §6.2)
            List<PhasedPlayer> players = new ArrayList<>();
            poseRoot.visitSubtree(child -> {
                if (child instanceof PhasedPlayer player) {
                    players.add(player);
                }
            });
            states[i] = new CompiledState(
                    name,
                    poseRoot,
                    transitions,
                    players.toArray(new PhasedPlayer[0]),
                    stateNode.id(),
                    compileStateNotifies(stateNode));
        }
        return new CompiledStateMachine(states, entryTarget, machineName);
    }

    private record TransitionDraft(int priority, CompiledTransition transition) {}

    private TransitionDraft compileTransition(IRGraph smGraph, IRWire wire, int target) {
        float duration = wire.floatAttr("duration", DEFAULT_TRANSITION_DURATION);
        boolean hasExitTime = wire.boolAttr("hasExitTime", false);
        float exitTime = wire.floatAttr("exitTime", 1f);
        int priority = wire.intAttr("priority", 0);
        ExprCompiler.Result rule = null;
        if (wire.nestedKey() != null) {
            IRGraph ruleGraph = smGraph.nested().get(wire.nestedKey());
            if (ruleGraph == null) {
                report.error(wire.fromNode(), "transition references a missing rule graph: " + wire.nestedKey());
            } else if (!IRGraph.TRANSITION_RULE.equals(ruleGraph.graphType())) {
                report.error(wire.fromNode(), "transition nested graph must be a transition_rule graph");
            } else {
                rule = compileRule(ruleGraph);
            }
        }
        if (rule == null && !hasExitTime) {
            report.warning(wire.fromNode(), "transition has no rule and no exit time: it will never fire");
        }
        // Unreal's per-bone transition. A slot is only registered when one is named: otherwise the
        // binding would expand a full-length weight array per transition per skeleton for nothing.
        String profileRef = wire.stringAttr("blendProfile", "");
        int profileIndex = -1;
        if (!profileRef.isEmpty()) {
            if (duration <= 0f) {
                report.warning(
                        wire.fromNode(),
                        "transition has a blend profile but a duration of 0,"
                                + " so it is a hard cut and the profile can change nothing");
            }
            profileIndex = builder.profileSlot(BlendProfileSlot.named(profileRef, BlendProfileSlot.Usage.TRANSITION));
        }
        // by name, and an unknown one falls back to Unreal's default rather than failing the
        // compile: a blend mode is a look, and a graph written by a newer build must still play
        AlphaBlendOption blendMode = AlphaBlendOption.parse(
                wire.stringAttr("blendMode", AlphaBlendOption.DEFAULT.name()), AlphaBlendOption.DEFAULT);
        float minTimeBeforeReentry = wire.floatAttr("minTimeBeforeReentry", -1f);
        // the drawn Custom curve (Unreal's CustomBlendCurve slot). Anything unreadable — a curve
        // from a newer build, a truncated line — reads as no keys, linear, rather than failing a
        // compile: a blend shape is a look.
        RichCurve blendCurve = RichCurveCodec.fromText(wire.stringAttr("curve", ""));
        String curveProblem = blendMode == AlphaBlendOption.CUSTOM ? customCurveProblem(blendCurve) : null;
        if (curveProblem != null) {
            report.warning(wire.fromNode(), "transition blend mode is Custom but " + curveProblem);
        }
        CompiledTransition transition = new CompiledTransition(
                target,
                rule == null ? null : ValuePin.expression(rule.program(), 0f),
                duration,
                hasExitTime,
                exitTime,
                profileIndex,
                blendMode,
                minTimeBeforeReentry,
                blendCurve,
                compileTransitionNotifies(wire));
        if (rule != null) {
            builder.noteExprRegisters(rule.program().regCount());
        }
        return new TransitionDraft(priority, transition);
    }

    /**
     * The named notifies a transition fires, baked once — Unreal's {@code TransitionStart},
     * {@code TransitionEnd} and {@code TransitionInterrupt}, which likewise end up in the generated
     * class rather than being looked up per crossing.
     *
     * <p>A blank name is no notify; an unregistered notify type is no notify either, and no
     * diagnostic — see {@link com.lowdragmc.entitystudio.core.notify.NotifyTypes#named}.
     */
    private CompiledTransition.Notifies compileTransitionNotifies(IRWire wire) {
        NotifyEvent start = transitionNotify(wire.stringAttr("startNotify", ""));
        NotifyEvent end = transitionNotify(wire.stringAttr("endNotify", ""));
        NotifyEvent interrupt = transitionNotify(wire.stringAttr("interruptNotify", ""));
        return start == null && end == null && interrupt == null
                ? CompiledTransition.Notifies.NONE
                : new CompiledTransition.Notifies(start, end, interrupt);
    }

    /** A state's — Unreal's {@code StateEntered}, {@code StateLeft}, {@code StateFullyBlended}, baked as a transition's are. */
    private CompiledState.Notifies compileStateNotifies(IRNode state) {
        NotifyEvent entered = transitionNotify(state.stringOption("enteredNotify", ""));
        NotifyEvent left = transitionNotify(state.stringOption("leftNotify", ""));
        NotifyEvent fullyBlended = transitionNotify(state.stringOption("fullyBlendedNotify", ""));
        return entered == null && left == null && fullyBlended == null
                ? CompiledState.Notifies.NONE
                : new CompiledState.Notifies(entered, left, fullyBlended);
    }

    @Nullable
    private NotifyEvent transitionNotify(String name) {
        if (name.isBlank()) {
            return null;
        }
        Notify notify = NotifyTypes.named(name.trim());
        if (notify == null) {
            return null;
        }
        // time 0 and track 0: it is not placed on a timeline at all, and the id only has to be
        // unique among this graph's own events for the dispatcher's window table — which these
        // never enter, being instants. Counted anyway so two transitions are never one event.
        return NotifyEvent.of(transitionNotifyIds++, 0f, 0f, 0, notify);
    }

    /** @return the compiled rule, or {@code null} for an unconnected Result (exit-time-only transition). */
    private ExprCompiler.Result compileRule(IRGraph ruleGraph) {
        GraphIndex index = new GraphIndex(ruleGraph, report);
        IRNode result = null;
        for (IRNode node : ruleGraph.nodes()) {
            if (NodeTypeIds.RESULT.equals(node.typeId())) {
                if (result != null) {
                    report.error(node.id(), "more than one Result node in rule graph");
                } else {
                    result = node;
                }
            }
        }
        if (result == null) {
            report.error(null, "rule graph has no Result node");
            return null;
        }
        IRWire wire = index.singleIncoming(result.id(), "in", report);
        if (wire == null) {
            return null; // unconnected result: transition relies on exit time alone
        }
        IRNode source = index.byId.get(wire.fromNode());
        if (source == null) {
            report.error(result.id(), "rule result wire comes from a missing node");
            return null;
        }
        ExprCompiler compiler = new ExprCompiler(index, params, report, true, new HashSet<>());
        // fromPort, or reading Break Vector's Y from a rule silently yields X
        return compiler.compile(source, wire.fromPort());
    }

    // ---- structured options (Anim Dynamics)

    /** An enum option, exported by name; a value the enum no longer has falls back rather than failing the graph. */
    private static <E extends Enum<E>> E enumOption(IRNode node, String key, Class<E> type, E fallback) {
        String name = node.stringOption(key, "");
        if (name.isEmpty()) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, name);
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    /** A vector option, exported as three floats; anything else leaves {@code into} as it was. */
    private static void vectorOption(IRNode node, String key, Vector3f into) {
        float[] xyz = node.floatArrayOption(key);
        if (xyz.length == 3) {
            into.set(xyz[0], xyz[1], xyz[2]);
        }
    }

    /** A list option: one string of rows separated by ';' — see AnimDynamicsEditorNode.ROW_SEPARATOR. */
    private static <T> List<T> rowsOption(IRNode node, String key, Function<String, T> parse) {
        List<T> rows = new ArrayList<>();
        for (String row : node.stringOption(key, "").split(";")) {
            if (!row.isBlank()) {
                rows.add(parse.apply(row.trim()));
            }
        }
        return rows;
    }

    /**
     * What every skeletal control node shares — see
     * {@link com.lowdragmc.entitystudio.core.animgraph.nodes.SkeletalControlNode}: the source pose,
     * the two alpha pins (only the one the input type reads is ever evaluated), and the alpha
     * settings read off the options by field name.
     *
     * <p>Both pins default to "on": an alpha nobody wired is 1 and an enabled nobody wired is
     * true, so a freshly placed control does what it says rather than nothing.
     */
    private SkeletalControlNode.Links skeletalControlLinks(
            GraphIndex index, IRNode node, Set<UUID> visited, Set<UUID> building) {
        AnimNode source = poseInput(index, node, "source", visited, building, true);
        ValuePin alphaPin = valuePin(index, node, "alpha", 1f, visited);
        ValuePin enabledPin = valuePin(index, node, "enabled", 1f, visited);
        var alpha = new SkeletalControlAlpha();
        SettingsOptions.read(node, "", alpha);
        return new SkeletalControlNode.Links(source, alpha, alphaPin, enabledPin);
    }

    // ---- value pins

    private ValuePin valuePin(GraphIndex index, IRNode node, String port, float fallback, Set<UUID> visited) {
        IRWire wire = index.singleIncoming(node.id(), port, report);
        if (wire == null) {
            return ValuePin.constant(node.floatOption("pin." + port, fallback));
        }
        IRNode source = index.byId.get(wire.fromNode());
        if (source == null) {
            report.error(node.id(), "wire into '" + port + "' comes from a missing node");
            return ValuePin.constant(fallback);
        }
        ExprCompiler compiler = new ExprCompiler(index, params, report, false, visited);
        // which OUTPUT pin the wire left from decides which component of a wide value this reads;
        // dropping it made every Break Vector output resolve to X
        ExprCompiler.Result result = compiler.compile(source, wire.fromPort());
        if (result == null) {
            return ValuePin.constant(fallback);
        }
        // Unreal's Fast Path, here and not inside ValuePin because only the compiler knows the program
        // is finished. A pin wired straight to a variable compiles to a single LOAD_PARAM; reading the
        // array directly skips the register VM for the same value. `singleParamSlot` is -1 for any
        // other shape, including a wide one, whose result is a span.
        int fastSlot = result.program().singleParamSlot();
        if (fastSlot >= 0) {
            return ValuePin.param(fastSlot);
        }
        builder.noteExprRegisters(result.program().regCount());
        return ValuePin.expression(result.program(), fallback);
    }

    /**
     * A three-wide value pin: the port's own vector when unwired (exported as three floats under
     * {@code pin.<port>}), or an expression whose result is a vector. A number wired into it is an
     * error rather than a vector with one component filled, as the vector nodes rule for their own
     * pins.
     */
    /**
     * What a Control Rig node carries across besides the pose: a pin for each variable or control it declares
     * ({@link ControlRigBindings#OPTION_PINS}, in port order), the curve mappings, and its event queue. Which rig
     * they are for is not known here, and need not be: they are found by name in whatever rig the node runs.
     */
    private ControlRigBindings controlRigBindings(GraphIndex index, IRNode node, Set<UUID> visited) {
        List<ControlRigBindings.Input> inputs = new ArrayList<>();
        List<ControlRigBindings.PinSpec> pins =
                ControlRigBindings.parsePins(node.stringOption(ControlRigBindings.OPTION_PINS, ""));
        for (ControlRigBindings.PinSpec pin : pins) {
            String port = ControlRigBindings.pinPort(pin);
            inputs.add(
                    pin.vector()
                            ? new ControlRigBindings.Input(
                                    pin.target(), pin.name(), null, vectorPin(index, node, port, 0f, 0f, 0f, visited))
                            : new ControlRigBindings.Input(
                                    pin.target(), pin.name(), valuePin(index, node, port, 0f, visited), null));
        }
        return new ControlRigBindings(
                inputs,
                ControlRigBindings.parseCurveInputs(node.stringOption(ControlRigBindings.OPTION_CURVE_INPUTS, "")),
                ControlRigBindings.parseCurveOutputs(node.stringOption(ControlRigBindings.OPTION_CURVE_OUTPUTS, "")),
                ControlRigBindings.parseEventQueue(node.stringOption(ControlRigBindings.OPTION_EVENT_QUEUE, "")));
    }

    private VectorPin vectorPin(
            GraphIndex index, IRNode node, String port, float x, float y, float z, Set<UUID> visited) {
        IRWire wire = index.singleIncoming(node.id(), port, report);
        if (wire == null) {
            float[] xyz = node.floatArrayOption("pin." + port);
            return xyz.length == 3 ? VectorPin.constant(xyz[0], xyz[1], xyz[2]) : VectorPin.constant(x, y, z);
        }
        IRNode source = index.byId.get(wire.fromNode());
        if (source == null) {
            report.error(node.id(), "wire into '" + port + "' comes from a missing node");
            return VectorPin.constant(x, y, z);
        }
        ExprCompiler compiler = new ExprCompiler(index, params, report, false, visited);
        ExprCompiler.Result result = compiler.compile(source, wire.fromPort());
        if (result == null) {
            return VectorPin.constant(x, y, z);
        }
        if (result.program().resultWidth() != 3) {
            report.error(node.id(), "'" + port + "' takes a vector but a number is wired into it — use Make Vector");
            return VectorPin.constant(x, y, z);
        }
        builder.noteExprRegisters(result.program().regCount());
        return new VectorPin(result.program(), x, y, z);
    }

    private int nextStateSlot() {
        return builder.nextStateSlot();
    }
}
