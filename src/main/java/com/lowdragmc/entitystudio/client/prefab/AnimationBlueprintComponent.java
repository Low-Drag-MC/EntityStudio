package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.client.configurator.VarTypeRows;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.compile.AnimGraphCompiler;
import com.lowdragmc.entitystudio.core.animgraph.compile.CompileResult;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.animation.AnimContext;
import com.lowdragmc.entitystudio.runtime.animation.EntityAnimator;
import com.lowdragmc.entitystudio.runtime.animation.SharedBindings;
import com.lowdragmc.entitystudio.runtime.asset.AnimGraphIRCodec;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.AssetRetry;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.ITransportTarget;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorFields;
import com.lowdragmc.entitystudio.runtime.prefab.InspectorRefresh;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabAssets;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.BooleanConfigurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import com.lowdragmc.lowdraglib2.configurator.ui.NumberConfigurator;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Runs an Animation Blueprint and <b>outputs a {@link ModelPose}</b> (design doc 17 D4, §5).
 *
 * <p>One implementation, editor and world alike. {@link EntityAnimator} is its kernel — the
 * per-entity graph instance and the pose buffers — while binding sharing stays here, through
 * {@link com.lowdragmc.entitystudio.runtime.animation.SharedBindings}, so a thousand entities
 * playing one blueprint compile it once.
 *
 * <p>Consumers take the pose from {@link IPoseSource}: skinned renderers build their palette from
 * it, and the rig's bone objects read their world matrix out of it ({@code ESObject.bindToJoint}),
 * so anything parented under a bone follows it with no extra concept.
 */
public class AnimationBlueprintComponent extends PoseSourceComponent implements ITransportTarget {

    private String blueprintRef = "";
    private String skeletonRef = "";
    /**
     * Blueprints whose animation layers override this one's — Unreal's {@code Link Anim Class
     * Layers} (design doc 06 §5.15). A list because two blueprints can each implement part of the
     * set; the inspector edits the first entry, which is the "one weapon overlay" case.
     */
    private final List<String> layerRefs = new ArrayList<>();
    @Configurable(name = "speed")
    private float speed = 1f;

    // ---- playback state (never serialized) ----
    private boolean playing = true;
    private long lastNanos;

    /** The kernel: binding + graph instance + local/model pose. Null until the assets resolve. */
    @Nullable
    private EntityAnimator animator;
    private int poseVersion;

    // ---- editor preview hooks; all transient, a prefab component uses none of them ----
    /**
     * Compiles what the blueprint editor currently has on screen instead of the saved asset, so the
     * preview follows unsaved edits — which is the entire point of a preview (Unreal's Persona
     * viewport does the same). A supplier of IR rather than the editor document, so this component
     * does not have to know the editor's model exists.
     */
    @Nullable
    private transient Supplier<CompoundTag> liveIr;
    @Nullable
    private transient CompoundTag lastLiveIr;
    /**
     * The Event Graph of an open editor document, when there is one.
     *
     * <p>Its own supplier rather than a second field inside the IR: the Event Graph is not in the
     * IR any more (it is a KilaGraph blueprint, not EntityStudio's compiled form), so an editor
     * preview that only followed the IR would show pose-graph edits instantly and Event Graph edits
     * never — the sort of asymmetry an author reads as "my node does nothing".
     */
    @Nullable
    private transient Supplier<CompoundTag> liveEventGraph;
    @Nullable
    private transient CompoundTag lastLiveEventGraph;
    /** Non-null answers blend space lookups from an unsaved editor document. */
    @Nullable
    private transient Function<String, BlendSpace> liveBlendSpaces;
    /**
     * Whether root motion moves the owner. The blueprint editor's preview turns this off and
     * compiles in-place instead (Unreal Persona's "Process Root Motion"), so authoring a walk cycle
     * does not mean chasing the model across the viewport.
     */
    private transient boolean applyRootMotion = true;
    @Nullable
    private transient RootMotionMode rootMotionOverride;
    /** Scratch for {@code [dx, dy, dz, dyaw]} — the accumulator hands out into it every frame. */
    private final float[] rootMotionDelta = new float[4];

    // ---- resolution bookkeeping ----
    @Nullable
    private String resolvedBlueprint;
    @Nullable
    private String resolvedSkeleton;
    @Nullable
    private CompoundTag resolvedIr;
    /** The Event Graph tag this component last built from — the re-save check compares identity. */
    @Nullable
    private transient CompoundTag resolvedEventGraph;
    /**
     * Set by {@link #invalidate()}, read only on the live-preview path.
     *
     * <p>{@code invalidate()} clears {@code resolvedBlueprint}, and nothing on the live path ever
     * reads it — that path compares document content instead. So toggling something that is baked
     * into the binding rather than into the document (In Place root motion, a live blend-space
     * resolver) marked the component dirty and then changed nothing: the button lit up and the
     * character carried on exactly as before.
     */
    private transient boolean rebuildRequested;
    /** Cache key of the skeleton actually bound — see {@link #bindingCacheKey}. */
    private String resolvedSkeletonKey = "";
    private final AssetRetry retry = new AssetRetry();
    /** The live path polls the open document instead, on its own fixed cadence. */
    private int liveRetryCooldown;
    private int assetCheckCooldown;
    private String lastParamSignature = "";
    @Nullable
    private String lastFailureSignature;
    /** Set when the layer set changed; applied on the next frame without rebuilding the base. */
    private boolean layersDirty;
    /** One instance per layer blueprint, kept while its reference is still in {@link #layerRefs}. */
    private final java.util.Map<String, AnimGraphInstance> layerInstances = new java.util.LinkedHashMap<>();
    /** The ir tag each cached overlay was built from — identity changes when the asset is re-saved. */
    private final java.util.Map<String, CompoundTag> layerIr = new java.util.LinkedHashMap<>();
    private int layerCheckCooldown;
    /** Spaces out link retries while a reference cannot be resolved (see {@link #updateFrame}). */
    private int layerRetryCooldown;
    @Nullable
    private String lastEmptyLayerRef;

    @Override
    public String type() {
        return "animation_blueprint";
    }

    // ---- IPoseSource ----

    @Nullable
    @Override
    public Skeleton poseSkeleton() {
        return animator == null ? null : animator.skeleton();
    }

    @Nullable
    @Override
    public ModelPose modelPose() {
        return animator == null ? null : animator.modelPose();
    }

    @Override
    public int poseVersion() {
        return poseVersion;
    }

    /** The values gameplay feeds the graph — the one seam between the world and animation. */
    @Nullable
    public AnimContext animContext() {
        return animator == null ? null : animator.context();
    }

    // ---- playback API (preview transport) ----

    public void play() {
        playing = true;
        lastNanos = 0;
    }

    public void pause() {
        playing = false;
    }

    /** Stops and rewinds: players to start position, state machines back to Entry. */
    public void stop() {
        playing = false;
        if (animator != null) {
            animator.instance().resetToInitial();
        }
    }

    public boolean isPlaying() {
        return playing;
    }

    // ---- ITransportTarget (graphs are not scrubbable — no random access into a state machine)

    @Override
    public boolean isScrubbable() {
        return false;
    }

    @Override
    public float duration() {
        return 0;
    }

    @Override
    public float time() {
        return 0;
    }

    @Override
    public void seek(float time) {
    }

    @Override
    public String displayLabel() {
        return PrefabAssets.displayName(blueprintRef);
    }

    /** The live evaluation instance (parameter panel / transport); null until assets resolve. */
    @Nullable
    public AnimGraphInstance instance() {
        return animator == null ? null : animator.instance();
    }

    public void setBlueprintRef(String ref) {
        String value = ref == null ? "" : ref;
        if (value.equals(blueprintRef)) {
            return;   // replicated state re-arrives every frame; rebuilding on it would reset
        }             // every playhead and state machine 60 times a second
        blueprintRef = value;
        invalidate();
    }

    public void setSkeletonRef(String ref) {
        String value = ref == null ? "" : ref;
        if (value.equals(skeletonRef)) {
            return;
        }
        skeletonRef = value;
        invalidate();
    }

    public void invalidate() {
        resolvedBlueprint = null;
        rebuildRequested = true;
    }

    // ---- animation layers (design doc 06 §5.15)

    /**
     * The read half of {@link #setLayerRefs}. Nothing inside this project calls it — kept because
     * it is the only way to see what a component is currently wearing, and a setter with no getter
     * forces a caller that wants to add one overlay to remember what the others were.
     */
    public List<String> layerRefs() {
        return java.util.Collections.unmodifiableList(layerRefs);
    }

    /**
     * Points this graph's {@code Linked Anim Layer} call sites at other blueprints' implementations.
     *
     * <p><b>Deliberately not an {@link #invalidate()}.</b> Rebuilding would hand the entity a fresh
     * {@code AnimGraphInstance} — state machines back at Entry, every playhead at zero — and the
     * whole point of a layer link is that changing weapon mid-stride keeps the stride. So this only
     * marks the LINKS dirty; the base instance is never touched.
     */
    public void setLayerRefs(List<String> refs) {
        List<String> cleaned = new ArrayList<>();
        for (String ref : refs) {
            if (ref != null && !ref.isEmpty() && !cleaned.contains(ref)) {
                cleaned.add(ref);
            }
        }
        if (cleaned.equals(layerRefs)) {
            return;   // replicated state re-arrives every frame; relinking on it would churn
        }
        layerRefs.clear();
        layerRefs.addAll(cleaned);
        layersDirty = true;
    }

    /**
     * Editor preview: keep driving the pose but leave the owner where it is, and force the graph to
     * play in place. Together these are Unreal Persona's "Process Root Motion" turned off.
     */
    public void setPreviewInPlace(boolean inPlace) {
        RootMotionMode wanted = inPlace ? RootMotionMode.IGNORE_ROOT_MOTION : null;
        boolean apply = !inPlace;
        if (wanted == rootMotionOverride && apply == applyRootMotion) {
            return;
        }
        rootMotionOverride = wanted;
        applyRootMotion = apply;
        invalidate();   // the mode is compiled in, so it takes a rebuild
    }

    public boolean isPreviewInPlace() {
        return rootMotionOverride != null;
    }

    /**
     * Blend spaces normally come from the asset library, but the blend space editor previews an
     * UNSAVED document — the same reason {@link #setLiveIr} exists.
     */
    public void setLiveBlendSpaces(@Nullable Function<String, BlendSpace> resolver) {
        this.liveBlendSpaces = resolver;
        invalidate();
    }

    /** Drives this component off an open editor document's IR instead of the saved asset. */
    public void setLiveIr(@Nullable Supplier<CompoundTag> supplier) {
        this.liveIr = supplier;
        this.lastLiveIr = null;
        invalidate();
    }

    /** The same for the Event Graph half, which does not travel in the IR. */
    public void setLiveEventGraph(@Nullable Supplier<CompoundTag> supplier) {
        this.liveEventGraph = supplier;
        this.lastLiveEventGraph = null;
        invalidate();
    }

    @Nullable
    private BlendSpace resolveBlendSpace(String ref) {
        if (liveBlendSpaces != null) {
            BlendSpace live = liveBlendSpaces.apply(ref);
            if (live != null) {
                return live;
            }
        }
        return PrefabAssets.blendSpace(ref);
    }

    // ---- frame update ----

    @Override
    public void updateFrame(float partialTicks) {
        resolve();
        if (animator != null) {
            if (--layerCheckCooldown <= 0) {
                layerCheckCooldown = 60;
                refreshLayerAssets();
            }
            // Retried on a cooldown, not every frame. An overlay that is still loading must not be
            // written off on the strength of one frame — but re-running the link every frame would
            // unlink and relink every call site sixty times a second for as long as the reference
            // stays broken, which is worse than the problem.
            if (layersDirty && --layerRetryCooldown <= 0) {
                layerRetryCooldown = 20;
                if (applyLayerLinks()) {
                    layersDirty = false;
                }
            }
        }
        EntityAnimator current = animator;
        if (current == null || owner == null) {
            return;
        }
        long now = System.nanoTime();
        float dt = 0f;
        boolean running = playing && owner.context().isPlaying();
        if (lastNanos != 0 && running) {
            dt = (now - lastNanos) / 1_000_000_000f * speed;
        }
        lastNanos = now;
        // a stalled frame (asset load, window drag) must not teleport every playhead
        dt = Math.min(dt, 0.25f);
        current.update(dt);
        poseVersion++;
        applyRootMotion();
    }

    /**
     * Moves the owner by the root motion the graph produced this frame (design doc 05 §4).
     *
     * <p>Only the horizontal components travel: a jump's height is how the character is posed, not
     * where it stands. The displacement is authored in the character's own frame, so it is rotated
     * by the owner's orientation before being added.
     */
    private void applyRootMotion() {
        EntityAnimator current = animator;
        if (current == null || owner == null || !applyRootMotion
                || !current.instance().consumeRootMotion(rootMotionDelta)) {
            return;
        }
        Quaternionf rotation = new Quaternionf(owner.localRotation());
        Vector3f step = new Vector3f(rootMotionDelta[0], 0f, rootMotionDelta[2]).rotate(rotation);
        owner.localPosition().add(step);   // the accessor is the live vector, by contract
        if (rootMotionDelta[3] != 0f) {
            owner.setLocalRotation(rotation.rotateY(rootMotionDelta[3]));
        }
    }

    // ---- resolution (asset lookup → compile → bind) ----

    private void resolve() {
        if (liveIr != null) {
            if (rebuildRequested) {
                rebuildRequested = false;
                rebuild();
                return;
            }
            resolveLive();
            return;
        }
        boolean same = blueprintRef.equals(resolvedBlueprint) && skeletonRef.equals(resolvedSkeleton);
        if (same && animator != null) {
            // cheap periodic check: was the blueprint asset re-saved? (identity changes on save)
            if (--assetCheckCooldown <= 0) {
                assetCheckCooldown = 60;
                // Both halves are checked, and NEITHER returns early. Saving rebuilds the whole
                // asset tag, so an edit to the pose graph moves the event tag too — an early return
                // on the event check therefore skipped the IR branch every time, and with it the
                // only production call to invalidateIfChanged. The entity would visibly restart
                // (a fresh EntityAnimator resets playheads) while still holding the binding
                // compiled from the previous save: it looks like the edit landed, and it did not.
                CompoundTag currentEvent = PrefabAssets.blueprintEventGraph(blueprintRef);
                CompoundTag current = PrefabAssets.blueprintIr(blueprintRef);
                boolean eventMoved = currentEvent != resolvedEventGraph;
                boolean irMoved = current != null && current != resolvedIr;
                if (irMoved) {
                    // every entity in a crowd notices this on the same frame; only the first of
                    // them may drop the shared binding, or one edit costs N compiles
                    SharedBindings.invalidateIfChanged(blueprintRef, resolvedSkeletonKey, current);
                }
                if (eventMoved || irMoved) {
                    rebuild();
                }
            }
            return;
        }
        if (same && retry.waiting()) {
            return;
        }
        rebuild();
        if (animator == null) {
            retry.failed();
        } else {
            retry.resolved();
        }
    }

    private void resolveLive() {
        if (animator == null) {
            if (--liveRetryCooldown <= 0) {
                liveRetryCooldown = 20;
                rebuild();
            }
            return;
        }
        // follow edits: the cheapest honest signal is the IR the front-end currently produces
        if (--assetCheckCooldown <= 0) {
            assetCheckCooldown = 20;
            CompoundTag ir = liveIr == null ? null : liveIr.get();
            CompoundTag event = liveEventGraph == null ? null : liveEventGraph.get();
            boolean irMoved = ir != null && !ir.equals(lastLiveIr);
            boolean eventMoved = !java.util.Objects.equals(event, lastLiveEventGraph);
            if (irMoved || eventMoved) {
                rebuild();
            }
        }
    }

    private void rebuild() {
        resolvedBlueprint = blueprintRef;
        resolvedSkeleton = skeletonRef;
        if (owner == null) {
            animator = null;
            return;
        }
        CompoundTag irTag;
        if (liveIr != null) {
            irTag = liveIr.get();
            if (irTag == null) {
                return;   // a half-built graph is normal while editing — keep the last good instance
            }
            lastLiveIr = irTag;
        } else {
            if (blueprintRef.isEmpty()) {
                animator = null;
                return;
            }
            irTag = PrefabAssets.blueprintIr(blueprintRef);
            if (irTag == null) {
                animator = null;
                return;
            }
            resolvedIr = irTag;
        }
        // stated, never guessed: which skeleton a graph is played on decides every joint index in
        // the binding, and a rig that picks its own by name-matching picks a different one the day
        // a second character is imported
        Skeleton skeleton = PrefabAssets.skeleton(skeletonRef);
        if (skeleton == null) {
            animator = null;
            releaseBones();
            return;
        }
        // a preview compiles its own private variant (debug slots, in-place root motion), so only
        // the plain case may share a binding with every other entity playing the same blueprint
        boolean shareable = liveIr == null && rootMotionOverride == null;
        resolvedSkeletonKey = skeletonRef;
        AnimGraphBinding binding = shareable
                ? SharedBindings.get(blueprintRef, resolvedSkeletonKey,
                        () -> buildBinding(irTag, skeleton, false))
                : buildBinding(irTag, skeleton, true);
        if (binding == null) {
            return;   // keep the last good instance (Stale); the failure was logged once
        }
        lastFailureSignature = null;
        animator = new EntityAnimator(binding);
        installEventGraph(binding);
        // the links lived on the OLD instance's node states, and the cached implementations were
        // bound to the old skeleton; both have to be redone against what we just built
        layerInstances.clear();
        layerIr.clear();
        layersDirty = !layerRefs.isEmpty();
        poseVersion++;
        bindBones();
        if (liveIr != null) {
            animator.instance().enableDebug();
        }
        // parameter rows follow the blueprint's variable table: rebuild the inspector on a shape change
        StringBuilder signature = new StringBuilder();
        ParameterTable params = binding.graph().params();
        for (int i = 0; i < params.variableCount(); i++) {
            signature.append(params.name(i)).append(':').append(params.type(i)).append(';');
        }
        if (!signature.toString().equals(lastParamSignature)) {
            lastParamSignature = signature.toString();
            InspectorRefresh.request();
        }
        lastNanos = 0;
    }

    /**
     * Gives the fresh instance its Event Graph.
     *
     * <p><b>Per instance, never shared.</b> The binding is shared across a crowd, but the runner
     * holds this entity's executor — its value slots, its memo generation, its damped values'
     * memory. Sharing one would make a thousand foxes agree on a single smoothed speed.
     *
     * <p>Frozen only off the saved asset: a preview edits the graph it is running, and a frozen
     * graph that gets edited produces wrong answers rather than an error.
     */
    private void installEventGraph(AnimGraphBinding binding) {
        CompoundTag tag = liveEventGraph != null ? liveEventGraph.get()
                : PrefabAssets.blueprintEventGraph(blueprintRef);
        if (liveEventGraph != null) {
            lastLiveEventGraph = tag;
        } else {
            resolvedEventGraph = tag;
        }
        if (tag == null) {
            animator.instance().setEventGraph(null);
            return;
        }
        boolean live = liveEventGraph != null;
        // a live document is one graph per open editor, so it is not worth sharing; a saved asset
        // is one graph for the whole crowd, which is what makes the prepared structure shared
        var graph = live
                ? com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs
                        .deserializeStandalone(tag, binding.graph().params())
                : com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs
                        .get(blueprintRef, tag, binding.graph().params());
        animator.instance().setEventGraph(
                com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution.create(graph, !live));
    }

    /**
     * Builds (or reuses) an instance per layer blueprint and links it into the running graph.
     *
     * <p>Instances are cached by reference for as long as that reference stays in the set, so the
     * frame after a re-link is not spent recompiling. Dropping the ones that left matches Unreal,
     * where unlinking a layer class destroys its linked instance — and it is the honest behaviour:
     * a layer nobody is running is not being updated, so "resuming" it would resume a frozen clock.
     */
    /**
     * @return true when every reference resolved; false leaves {@link #layersDirty} set so the
     *         next pass tries again — an overlay asset that has not finished loading yet must not
     *         be written off forever on the strength of one frame
     */
    private boolean applyLayerLinks() {
        AnimGraphInstance base = instance();
        if (base == null) {
            return false;
        }
        layerInstances.keySet().removeIf(ref -> !layerRefs.contains(ref));
        base.linkLayers(null);   // back to Self first, so a removed overlay really goes away
        if (layerRefs.isEmpty()) {
            return true;
        }
        Skeleton skeleton = base.binding().skeleton();
        boolean complete = true;
        for (String ref : layerRefs) {
            AnimGraphInstance impl = layerInstances.get(ref);
            if (impl == null) {
                impl = buildLayerInstance(ref, skeleton);
                if (impl == null) {
                    complete = false;
                    continue;
                }
                layerInstances.put(ref, impl);
            }
            int linked;
            try {
                linked = base.linkLayers(impl);
            } catch (IllegalArgumentException e) {
                // a skeleton mismatch is an authoring mistake, not a reason to take the frame — and
                // this runs inside updateFrame, so throwing here would stop the entity rendering
                layerInstances.remove(ref);
                if (!ref.equals(lastEmptyLayerRef)) {
                    lastEmptyLayerRef = ref;
                    EntityStudio.LOGGER.warn("blueprint '{}': layer overlay '{}' cannot be linked: {}",
                            blueprintRef, ref, e.getMessage());
                }
                continue;
            }
            if (linked == 0) {
                if (!ref.equals(lastEmptyLayerRef)) {
                    // silence here reads as "the overlay does nothing"; the cause is almost always
                    // a signature mismatch, which the author cannot see from the viewport
                    lastEmptyLayerRef = ref;
                    EntityStudio.LOGGER.warn("blueprint '{}': layer overlay '{}' implements none of the "
                            + "layers this graph calls (names and input poses must match)", blueprintRef, ref);
                }
            } else if (ref.equals(lastEmptyLayerRef)) {
                // it works now, so the NEXT failure is news again — a latch that only ever sets
                // makes the second mistake of a session silent
                lastEmptyLayerRef = null;
            }
        }
        return complete;
    }

    /**
     * Drops a cached overlay instance whose asset was re-saved, so the next pass rebuilds it.
     *
     * <p>The base blueprint already gets this treatment; an overlay had no equivalent, so editing
     * a weapon layer and saving changed nothing on any entity already wearing it — the classic
     * "it looks like the edit landed, and it did not".
     */
    private void refreshLayerAssets() {
        for (var entry : layerIr.entrySet()) {
            CompoundTag current = PrefabAssets.blueprintIr(entry.getKey());
            if (current != null && current != entry.getValue()) {
                SharedBindings.invalidateIfChanged(entry.getKey(), resolvedSkeletonKey, current);
                layerInstances.remove(entry.getKey());
                layersDirty = true;
                layerRetryCooldown = 0;
            }
        }
        // Keyed on the CURRENT reference set, not on which of them built successfully. An overlay
        // whose ir failed to compile has no instance, and dropping its tag here would stop us
        // watching it — so fixing the blueprint and saving would change nothing until a restart.
        layerIr.keySet().removeIf(ref -> !layerRefs.contains(ref));
    }

    @Nullable
    private AnimGraphInstance buildLayerInstance(String ref, Skeleton skeleton) {
        CompoundTag irTag = PrefabAssets.blueprintIr(ref);
        if (irTag == null) {
            return null;
        }
        layerIr.put(ref, irTag);
        // Shared like any other binding — a crowd all wearing the same sword compiles it once —
        // EXCEPT under a preview's private settings, which is the same rule the base obeys: the
        // in-place override is baked into the binding, so a shared one would send the overlay
        // travelling across the viewport while the blueprint's own implementation stays put.
        AnimGraphBinding binding = rootMotionOverride == null && liveIr == null
                ? SharedBindings.get(ref, resolvedSkeletonKey, () -> buildLayerBinding(ref, irTag, skeleton))
                : buildLayerBinding(ref, irTag, skeleton);
        if (binding == null) {
            return null;
        }
        AnimGraphInstance impl = binding.newInstance();
        CompoundTag eventTag = PrefabAssets.blueprintEventGraph(ref);
        if (eventTag != null) {
            // a linked blueprint runs its OWN Event Graph, against its own variable table — that is
            // how a weapon overlay derives its own parameters without the base knowing they exist
            var graph = com.lowdragmc.entitystudio.runtime.eventgraph.SharedEventGraphs
                    .get(ref, eventTag, binding.graph().params());
            impl.setEventGraph(
                    com.lowdragmc.entitystudio.runtime.eventgraph.EventGraphExecution.create(graph, true));
        }
        return impl;
    }

    @Nullable
    private AnimGraphBinding buildLayerBinding(String ref, CompoundTag irTag, Skeleton skeleton) {
        try {
            IRGraph layerIrGraph = AnimGraphIRCodec.read(irTag);
            if (rootMotionOverride != null) {
                layerIrGraph = layerIrGraph.withRootMotionMode(rootMotionOverride);
            }
            CompileResult result = AnimGraphCompiler.compile(layerIrGraph);
            if (!result.success()) {
                EntityStudio.LOGGER.warn("layer overlay '{}' failed to compile: {}", ref,
                        result.report().errors());
                return null;
            }
            AnimGraphBinding binding = AnimGraphBinding.bind(result.graph(), skeleton,
                    PrefabAssets::clip, this::resolveBlendSpace);
            for (String diagnostic : binding.diagnostics()) {
                EntityStudio.LOGGER.warn("layer overlay '{}': {}", ref, diagnostic);
            }
            return binding;
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("layer overlay '{}' failed to load", ref, e);
            return null;
        }
    }

    @Nullable
    private AnimGraphBinding buildBinding(CompoundTag irTag, Skeleton skeleton, boolean debug) {
        IRGraph ir;
        CompileResult result;
        try {
            ir = AnimGraphIRCodec.read(irTag);
            if (rootMotionOverride != null) {
                ir = ir.withRootMotionMode(rootMotionOverride);
            }
            // debug info (per-node weight slots) only for the blueprint editor's own preview — it
            // is what drives the data-flow overlay on the wires; a prefab component pays nothing
            result = AnimGraphCompiler.compile(ir, debug);
        } catch (Exception e) {
            EntityStudio.LOGGER.warn("blueprint '{}' failed to load", blueprintRef, e);
            return null;
        }
        if (!result.success()) {
            // rebuild retries on a cooldown — log each distinct failure once, not once a second
            String signature = blueprintRef + "|" + result.report().errors();
            if (!signature.equals(lastFailureSignature)) {
                lastFailureSignature = signature;
                EntityStudio.LOGGER.warn("blueprint '{}' failed to compile: {}",
                        blueprintRef, result.report().errors());
            }
            return null;
        }
        AnimGraphBinding binding = AnimGraphBinding.bind(result.graph(), skeleton,
                PrefabAssets::clip, this::resolveBlendSpace);
        for (String diagnostic : binding.diagnostics()) {
            // visible at default log level — "clip not found" / "joint not in skeleton" are the two
            // most common reasons a blueprint silently plays bind pose
            EntityStudio.LOGGER.warn("blueprint '{}': {}", blueprintRef, diagnostic);
        }
        return binding;
    }

    // ---- inspector / serialization ----

    @Override
    public void buildConfigurator(ConfiguratorGroup father) {
        father.addConfigurators(InspectorFields.assetRef("es.abp.blueprint",
                InspectorFields.AssetKind.BLUEPRINT,
                () -> blueprintRef,
                ref -> {
                    setBlueprintRef(ref);
                    InspectorRefresh.request();
                }));
        father.addConfigurators(InspectorFields.assetRef("es.abp.skeleton",
                InspectorFields.AssetKind.SKELETON,
                () -> skeletonRef,
                this::setSkeletonRef));
        // one row for the one-overlay case; setLayerRefs takes as many as you like
        father.addConfigurators(InspectorFields.assetRef("es.abp.layer_overlay",
                InspectorFields.AssetKind.BLUEPRINT,
                () -> layerRefs.isEmpty() ? "" : layerRefs.getFirst(),
                ref -> setLayerRefs(ref == null || ref.isEmpty() ? List.of() : List.of(ref))));
        buildRootBoneRow(father);
        super.buildConfigurator(father);   // @Configurable fields (speed)
        buildParameterRows(father);
    }

    /**
     * One row per blueprint variable, writing straight into the live instance — the "drag a
     * parameter, watch the blend" workflow (M4 exit criterion). Triggers show as momentary
     * checkboxes: ticking arms the trigger, which un-ticks itself once a transition consumes it.
     */
    private void buildParameterRows(ConfiguratorGroup father) {
        AnimGraphInstance inst = instance();
        if (inst == null) {
            return;
        }
        ParameterTable params = inst.binding().graph().params();
        for (int i = 0; i < params.variableCount(); i++) {
            final int slot = params.slotOf(i);
            String label = params.name(i);
            // Rows come from the type itself, so a variable of a type this class has never
            // heard of still gets an editable row.
            VarTypeRows.build(father, label, params.type(i),
                    new VarTypeRows.Access() {
                        @Override
                        public float get(int component) {
                            return paramOr(slot + component, 0f);
                        }

                        @Override
                        public void set(int component, float value) {
                            withInstance(inst2 -> inst2.setFloat(slot + component, value));
                        }
                    },
                    defaultsOf(params, i), true);
        }
    }

    private static float[] defaultsOf(ParameterTable params, int variableIndex) {
        float[] defaults = new float[params.width(variableIndex)];
        for (int c = 0; c < defaults.length; c++) {
            defaults[c] = params.defaultValue(variableIndex, c);
        }
        return defaults;
    }

    private void withInstance(java.util.function.Consumer<AnimGraphInstance> action) {
        AnimGraphInstance inst = instance();
        if (inst != null) {
            action.accept(inst);
        }
    }

    private float paramOr(int slot, float fallback) {
        AnimGraphInstance inst = instance();
        return inst == null ? fallback : inst.getParam(slot);
    }

    @Override
    public CompoundTag serialize() {
        CompoundTag tag = new CompoundTag();
        tag.putString("blueprint", blueprintRef);
        tag.putString("skeleton", skeletonRef);
        writeRig(tag);
        tag.putFloat("speed", speed);
        writeLayerRefs(tag, true);
        return tag;
    }

    @Override
    public void deserialize(CompoundTag tag) {
        blueprintRef = tag.getString("blueprint");
        skeletonRef = tag.getString("skeleton");
        readRig(tag);
        speed = tag.contains("speed") ? tag.getFloat("speed") : 1f;
        readLayerRefs(tag);
        invalidate();
    }

    /**
     * @param omitWhenEmpty on the prefab (where absent has always meant "no overlay"), but NOT on
     *                      the replicated state: there the key has to be present even when the set
     *                      is empty, or taking a weapon away would be a message that says nothing
     *                      and the client would keep wearing it
     */
    private void writeLayerRefs(CompoundTag tag, boolean omitWhenEmpty) {
        if (omitWhenEmpty && layerRefs.isEmpty()) {
            return;
        }
        net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
        for (String ref : layerRefs) {
            list.add(net.minecraft.nbt.StringTag.valueOf(ref));
        }
        tag.put("layers", list);
    }

    /** Only when the key is there — an absent key means "not stated", never "none" (see above). */
    private void readLayerRefs(CompoundTag tag) {
        if (!tag.contains("layers", net.minecraft.nbt.Tag.TAG_LIST)) {
            return;
        }
        var list = tag.getList("layers", net.minecraft.nbt.Tag.TAG_STRING);
        List<String> refs = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            refs.add(list.getString(i));
        }
        setLayerRefs(refs);
    }

    // ---- replicated state (doc 17 §3'.3) ----

    /**
     * Which blueprint an entity plays is a gameplay decision the server is entitled to make
     * ("this mob is enraged now"), and no client can derive it — so this component is one of the
     * few that opts in. The pose itself is never replicated: every client recomputes it from the
     * same graph and the same context (doc 16 §4).
     */
    @Override
    public boolean replicatesState() {
        return true;
    }

    @Nullable
    @Override
    public CompoundTag serializeState() {
        if (blueprintRef.isEmpty()) {
            return null;
        }
        CompoundTag tag = new CompoundTag();
        tag.putString("blueprint", blueprintRef);
        tag.putFloat("speed", speed);
        // which weapon layer is on is exactly the same kind of decision as which blueprint is on:
        // gameplay's to make, the client's to render, and nothing the client can derive
        writeLayerRefs(tag, false);
        return tag;
    }

    @Override
    public void deserializeState(CompoundTag tag) {
        if (tag.contains("blueprint")) {
            setBlueprintRef(tag.getString("blueprint"));
        }
        if (tag.contains("speed")) {
            speed = tag.getFloat("speed");
        }
        readLayerRefs(tag);
    }
}
