package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.ApplyAdditiveNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BlendSpaceNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.MakeDynamicAdditiveNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.SequencePlayerNode;
import com.lowdragmc.entitystudio.core.clip.AdditiveSampler;
import com.lowdragmc.entitystudio.core.clip.AdditiveType;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.BlendSpaceBinding;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.retarget.IKRetargetResolver;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfile;
import com.lowdragmc.entitystudio.core.skeleton.BlendProfileMode;
import com.lowdragmc.entitystudio.core.skeleton.BranchFilterWeights;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.skeleton.SkeletonResolver;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.Nullable;

/**
 * A compiled graph bound to a concrete skeleton: clip slots resolved (via the injected
 * {@link ClipResolver}), clip-to-skeleton bindings built, branch filters expanded to
 * per-joint weight tables. Immutable and shareable across instances of the same
 * (graph, skeleton) pair. Resolution problems (missing clip, unknown bone) are collected
 * as diagnostics, never thrown — the affected node degrades to bind pose / no-op.
 */
public final class AnimGraphBinding {
    private final CompiledAnimGraph graph;
    private final Skeleton skeleton;
    private final Clip[] clips;
    private final ClipBinding[] clipBindings;
    /**
     * Per clip slot: how to turn that clip into a delta pose, or {@code null} for the ordinary absolute kind (doc 30
     * §3.2). Immutable and shared by every instance of this binding.
     */
    private final AdditiveSampler[] additiveSamplers;
    /** Every {@link BlendProfileSlot} of the graph, expanded against this skeleton. */
    private final float[][] profileWeights;
    /**
     * The mode each expanded table was written in: expanding loses it, and a transition needs it to know whether its
     * numbers are times or weights.
     */
    private final BlendProfileMode[] profileModes;

    private final Map<String, BlendSpaceBinding> blendSpaces;
    private final List<String> diagnostics;
    /**
     * Every named curve any clip in this graph carries, deduplicated, in first-seen order. The index into this array
     * is what the runtime uses for a curve (a player accumulates into it, {@code Get Curve Value} reads it), so the
     * per-frame path is array arithmetic and the string only appears when something is first resolved.
     */
    private final String[] curveNames;
    /**
     * Each resolved clip's own curve order mapped onto {@link #curveNames}. Keyed by clip identity: two slots naming
     * the same asset resolve to the same immutable {@link Clip}, so they share one map, and a crowd sharing this
     * binding shares the arrays too. A node caches its own {@code int[]} at state creation, so the hot path never
     * touches this table.
     */
    private final IdentityHashMap<Clip, int[]> curveSlots;

    private static final int[] NO_CURVE_SLOTS = new int[0];

    /**
     * Kept past bind time only for a driven asset pin — see {@link #dynamicClip(String)}. A binding is cached and
     * shared, so a resolver handed to {@link #bind} must not capture per-entity state, or it pins that entity for as
     * long as the cache holds this.
     */
    private final ClipResolver resolver;
    /**
     * Clips named by a variable at run time, bound on first use; one that resolves to nothing too, so it is not looked
     * up again every frame.
     *
     * <p>Concurrent because a binding is shared by a crowd that updates in parallel (doc 23 §4). Bounded and cleared
     * wholesale — the same rule and number as a Slot node's clip cache.
     */
    private final ConcurrentHashMap<String, Dynamic<BoundClip>> dynamicClips = new ConcurrentHashMap<>();
    /** The same, for a Blend Space Player whose asset pin is driven — see {@link #dynamicBlendSpace}. */
    private final ConcurrentHashMap<String, Dynamic<BlendSpaceBinding>> dynamicSpaces = new ConcurrentHashMap<>();

    private final BlendSpaceResolver blendSpaceResolver;
    private final SkeletonResolver skeletonResolver;
    private final IKRetargetResolver retargetResolver;
    private final AssetsRead assetsRead;
    private static final int MAX_DYNAMIC_CLIPS = 16;

    /** Something bound at run time, null when its name resolves to nothing, and what it was built from. */
    private record Dynamic<T>(@Nullable T bound, AssetsRead read) {}

    /**
     * A clip the graph did not know about at bind time, bound to this skeleton.
     *
     * <p>{@code curveSlots} maps onto the table this binding already has; a name not in it gets {@code -1} and the
     * player skips it. The table is fixed at bind time, so a run-time clip can raise a known curve and cannot invent a
     * new one.
     */
    public record BoundClip(Clip clip, ClipBinding binding, @Nullable AdditiveSampler additive, int[] curveSlots) {}

    private AnimGraphBinding(
            CompiledAnimGraph graph,
            Skeleton skeleton,
            Clip[] clips,
            ClipBinding[] clipBindings,
            AdditiveSampler[] additiveSamplers,
            float[][] profileWeights,
            BlendProfileMode[] profileModes,
            Map<String, BlendSpaceBinding> blendSpaces,
            List<String> diagnostics,
            String[] curveNames,
            IdentityHashMap<Clip, int[]> curveSlots,
            ClipResolver resolver,
            BlendSpaceResolver blendSpaceResolver,
            SkeletonResolver skeletonResolver,
            IKRetargetResolver retargetResolver,
            AssetsRead assetsRead) {
        this.assetsRead = assetsRead;
        this.resolver = resolver;
        this.blendSpaceResolver = blendSpaceResolver;
        this.skeletonResolver = skeletonResolver;
        this.retargetResolver = retargetResolver;
        this.graph = graph;
        this.skeleton = skeleton;
        this.clips = clips;
        this.clipBindings = clipBindings;
        this.additiveSamplers = additiveSamplers;
        this.profileWeights = profileWeights;
        this.profileModes = profileModes;
        this.blendSpaces = Map.copyOf(blendSpaces);
        this.diagnostics = List.copyOf(diagnostics);
        this.curveNames = curveNames;
        this.curveSlots = curveSlots;
    }

    /** With no blend space resolver, for a graph with no blend space nodes. */
    public static AnimGraphBinding bind(CompiledAnimGraph graph, Skeleton skeleton, ClipResolver resolver) {
        return bind(graph, skeleton, resolver, name -> null, SkeletonResolver.NONE, IKRetargetResolver.NONE);
    }

    public static AnimGraphBinding bind(
            CompiledAnimGraph graph, Skeleton skeleton, ClipResolver resolver, BlendSpaceResolver blendSpaceResolver) {
        return bind(graph, skeleton, resolver, blendSpaceResolver, SkeletonResolver.NONE, IKRetargetResolver.NONE);
    }

    public static AnimGraphBinding bind(
            CompiledAnimGraph graph,
            Skeleton skeleton,
            ClipResolver resolver,
            BlendSpaceResolver blendSpaceResolver,
            @Nullable SkeletonResolver skeletonResolver) {
        return bind(graph, skeleton, resolver, blendSpaceResolver, skeletonResolver, IKRetargetResolver.NONE);
    }

    public static AnimGraphBinding bind(
            CompiledAnimGraph graph,
            Skeleton skeleton,
            ClipResolver resolver,
            BlendSpaceResolver blendSpaceResolver,
            @Nullable SkeletonResolver skeletonResolver,
            @Nullable IKRetargetResolver retargetResolver) {
        SkeletonResolver skeletons = skeletonResolver == null ? SkeletonResolver.NONE : skeletonResolver;
        IKRetargetResolver retargets = retargetResolver == null ? IKRetargetResolver.NONE : retargetResolver;
        AssetsRead read = new AssetsRead(resolver, blendSpaceResolver);
        List<String> diagnostics = new ArrayList<>();
        int clipCount = graph.clipCount();
        Clip[] clips = new Clip[clipCount];
        ClipBinding[] bindings = new ClipBinding[clipCount];
        AdditiveSampler[] samplers = new AdditiveSampler[clipCount];
        for (int i = 0; i < clipCount; i++) {
            String name = graph.clipName(i);
            Clip clip = read.clip(name);
            if (clip == null) {
                diagnostics.add("clip not found: " + name);
                continue;
            }
            clips[i] = clip;
            bindings[i] = ClipBinding.bind(clip, skeleton, skeletons);
            for (String joint : bindings[i].unresolvedJoints()) {
                diagnostics.add("clip " + name + ": joint not in skeleton: " + joint);
            }
            // an additive clip's base pose is resolved here, through the same resolver, so a mistyped
            // reference is reported with every other binding diagnostic rather than surfacing as a
            // character folded in half
            if (clip.additive().isAdditive()) {
                Clip base = clip.additive().baseClipRef().isEmpty()
                        ? null
                        : read.clip(clip.additive().baseClipRef());
                samplers[i] = AdditiveSampler.of(clip, bindings[i], skeleton, base);
                if (samplers[i] != null && !samplers[i].issue().isEmpty()) {
                    diagnostics.add(samplers[i].issue());
                }
            }
        }
        int profileCount = graph.profileCount();
        float[][] profileWeights = new float[profileCount][];
        BlendProfileMode[] profileModes = new BlendProfileMode[profileCount];
        for (int i = 0; i < profileCount; i++) {
            BlendProfileSlot slot = graph.profileSlot(i);
            // Two mechanisms, two sets of arithmetic. An inline branch filter is Unreal's
            // CreateMaskWeights: a falloff per entry, accumulating where entries overlap. A named
            // table is a BlendProfile: one value per bone, later entries winning. Running the
            // filter through the profile's expansion silently threw its depths away.
            if (slot.inline() != null) {
                profileWeights[i] = BranchFilterWeights.compute(
                        skeleton, slot.inline().bones(), slot.inline().depths(), diagnostics::add);
                profileModes[i] = BlendProfileMode.BLEND_MASK;
                continue;
            }
            BlendProfile profile = resolveProfile(slot, skeleton, skeletons, diagnostics);
            profileWeights[i] = profile.expand(skeleton, diagnostics::add);
            profileModes[i] = profile.mode();
        }
        Map<String, BlendSpaceBinding> blendSpaces = bindBlendSpaces(graph, skeleton, read, skeletons, diagnostics);
        List<String> curveNames = new ArrayList<>();
        IdentityHashMap<Clip, int[]> curveSlots = new IdentityHashMap<>();
        for (Clip clip : clips) {
            indexCurves(clip, curveNames, curveSlots);
        }
        // blend space samples too: a walk↔run blend whose clips carry a FootIK curve has to produce
        // one, or the curve silently exists everywhere except where the character actually is
        for (BlendSpaceBinding space : blendSpaces.values()) {
            for (int i = 0; i < space.sampleCount(); i++) {
                indexCurves(space.clip(i), curveNames, curveSlots);
            }
        }
        checkAdditiveSources(graph, clips, samplers, blendSpaces, diagnostics);
        return new AnimGraphBinding(
                graph,
                skeleton,
                clips,
                bindings,
                samplers,
                profileWeights,
                profileModes,
                blendSpaces,
                diagnostics,
                curveNames.toArray(new String[0]),
                curveSlots,
                resolver,
                blendSpaceResolver,
                skeletons,
                retargets,
                read);
    }

    /**
     * Whether a clip or blend space this plays, one named at run time included, has been saved again since it was bound:
     * then only a new binding plays it as it is now.
     */
    public boolean isOutdated() {
        return assetsRead.savedAgain() || anySavedAgain(dynamicClips) || anySavedAgain(dynamicSpaces);
    }

    private static <T> boolean anySavedAgain(Map<String, Dynamic<T>> bound) {
        for (Dynamic<T> each : bound.values()) {
            if (each.read.savedAgain()) {
                return true;
            }
        }
        return false;
    }

    /** Resolver for compatible source skeletons, used by dynamic clips and montage slots. */
    public SkeletonResolver skeletonResolver() {
        return skeletonResolver;
    }

    /** Resolver for Tier 2 {@code IKRetargeter} and {@code IKRig} assets, used by {@code RetargetClipNode}. */
    public IKRetargetResolver retargetResolver() {
        return retargetResolver;
    }

    /**
     * Binds a clip named at run time — a Sequence Player whose clip pin is driven by a Clip variable (design doc 39
     * §8). The result is still shared (the binding, sampler and curve map are immutable), so a crowd pointing one
     * variable at one clip binds it once; the per-player {@code SampleCursors} are state, and not here.
     *
     * @return the bound clip, or {@code null} for a blank name or one that resolves to nothing
     */
    @Nullable
    public BoundClip dynamicClip(@Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        Dynamic<BoundClip> cached = dynamicClips.get(ref);
        if (cached != null) {
            return cached.bound;
        }
        AssetsRead read = new AssetsRead(resolver, blendSpaceResolver);
        Clip clip = read.clip(ref);
        if (clip == null) {
            // remembered as a miss: a variable holding a deleted reference must not re-run the
            // library lookup on every frame of every entity
            store(dynamicClips, ref, null, read);
            WarnOnce.warn("dynamic-clip:" + ref, "a graph variable names a clip that does not resolve: {}", ref);
            return null;
        }
        ClipBinding clipBinding = ClipBinding.bind(clip, skeleton, skeletonResolver);
        // what bind() reports for a clip the graph named itself: one chosen at run time can be as
        // wrong for this rig, and silence there is a character that just stops moving
        for (String joint : clipBinding.unresolvedJoints()) {
            WarnOnce.warn("dynamic-clip-joint:" + ref + ":" + joint, "clip {}: joint not in skeleton: {}", ref, joint);
        }
        AdditiveSampler additive = null;
        if (clip.additive().isAdditive()) {
            Clip base = clip.additive().baseClipRef().isEmpty()
                    ? null
                    : read.clip(clip.additive().baseClipRef());
            additive = AdditiveSampler.of(clip, clipBinding, skeleton, base);
            if (additive != null && !additive.issue().isEmpty()) {
                WarnOnce.warn("dynamic-additive:" + ref, "{}", additive.issue());
            }
        }
        BoundClip bound = new BoundClip(clip, clipBinding, additive, mapCurvesOntoTable(clip));
        store(dynamicClips, ref, bound, read);
        return bound;
    }

    private static <T> void store(Map<String, Dynamic<T>> into, String ref, @Nullable T bound, AssetsRead read) {
        if (into.size() >= MAX_DYNAMIC_CLIPS) {
            into.clear();
        }
        into.put(ref, new Dynamic<>(bound, read));
    }

    /**
     * A run-time clip's own curve order mapped onto this binding's fixed table, {@code -1} where the
     * graph has no such curve. Zero-length when none of them land, so the hot path can skip early.
     */
    private int[] mapCurvesOntoTable(Clip clip) {
        int n = clip.curveCount();
        if (n == 0) {
            return NO_CURVE_SLOTS;
        }
        int[] map = new int[n];
        boolean any = false;
        for (int i = 0; i < n; i++) {
            map[i] = -1;
            String name = clip.curve(i).name();
            for (int at = 0; at < curveNames.length; at++) {
                if (curveNames[at].equals(name)) {
                    map[i] = at;
                    any = true;
                    break;
                }
            }
        }
        return any ? map : NO_CURVE_SLOTS;
    }

    /**
     * Says so when what feeds an Apply Additive is not an additive of that kind (doc 30 §3.3).
     *
     * <p>Here rather than in the compiler because whether a clip is additive is a fact about the asset, and assets
     * resolve at bind time. Unreal has only a debug-only check on the pose context
     * ({@code FScopedExpectsAdditiveOverride}); a diagnostic is worth more, because the symptom — a character folded
     * in half, or an aim offset that does nothing — says nothing about which clip was mismarked.
     */
    private static void checkAdditiveSources(
            CompiledAnimGraph graph,
            Clip[] clips,
            AdditiveSampler[] samplers,
            Map<String, BlendSpaceBinding> blendSpaces,
            List<String> diagnostics) {
        for (AnimNode root : graph.allRoots()) {
            root.visitSubtree(node -> {
                if (!(node instanceof ApplyAdditiveNode apply)) {
                    return;
                }
                boolean wantsMeshSpace = apply.meshSpaceRotation();
                apply.visitAdditiveSources(source -> {
                    if (source instanceof SequencePlayerNode player) {
                        // a player whose clip comes from a variable has no slot to look at, and
                        // what it will be handed is not knowable until the graph is running
                        if (player.isClipDriven()) {
                            return;
                        }
                        checkAdditiveClip(clips[player.clipSlot()], wantsMeshSpace, diagnostics);
                    } else if (source instanceof BlendSpaceNode space) {
                        BlendSpaceBinding bound = blendSpaces.get(space.blendSpaceName());
                        if (bound == null) {
                            return;
                        }
                        for (int i = 0; i < bound.sampleCount(); i++) {
                            checkAdditiveClip(bound.clip(i), wantsMeshSpace, diagnostics);
                        }
                    } else if (source instanceof MakeDynamicAdditiveNode made
                            && made.meshSpaceRotation() != wantsMeshSpace) {
                        diagnostics.add("Make Dynamic Additive produces "
                                + kindOf(made.meshSpaceRotation()) + " deltas but feeds an "
                                + (wantsMeshSpace ? "Apply Mesh Space Additive" : "Apply Additive"));
                    }
                });
            });
        }
    }

    private static void checkAdditiveClip(@Nullable Clip clip, boolean wantsMeshSpace, List<String> diagnostics) {
        if (clip == null) {
            return;
        }
        AdditiveType type = clip.additive().type();
        if (!type.isAdditive()) {
            diagnostics.add("clip " + clip.name() + " feeds an additive input but is not marked additive"
                    + " — it will be added to the base pose as if it were a delta");
            return;
        }
        if (type.isMeshSpaceRotation() != wantsMeshSpace) {
            diagnostics.add("clip " + clip.name() + " is a " + kindOf(type.isMeshSpaceRotation())
                    + " additive but feeds an "
                    + (wantsMeshSpace ? "Apply Mesh Space Additive" : "Apply Additive"));
        }
    }

    private static String kindOf(boolean meshSpace) {
        return meshSpace ? "mesh-space rotation" : "local-space";
    }

    /**
     * The profile behind one slot: the node's own inline table, or the asset it names.
     *
     * <p>Never null. A name the rig does not carry degrades to an empty profile in the usage's own natural mode, so a
     * missing mask contributes nothing and a missing transition profile leaves the crossfade as it was: "as if the
     * author had not set one", the only degradation that cannot be mistaken for an authored intent.
     */
    private static BlendProfile resolveProfile(
            BlendProfileSlot slot, Skeleton skeleton, SkeletonResolver skeletons, List<String> diagnostics) {
        BlendProfileMode neutral = slot.usage() == BlendProfileSlot.Usage.MASK
                ? BlendProfileMode.BLEND_MASK
                : BlendProfileMode.TIME_FACTOR;
        if (slot.name().isEmpty()) {
            return BlendProfile.empty("", neutral);
        }
        BlendProfile resolved = skeleton.profile(slot.name());
        if (resolved == null) {
            for (String compatRef : skeleton.compatibleWith()) {
                Skeleton compat = skeletons.resolve(compatRef);
                if (compat != null) {
                    resolved = compat.profile(slot.name());
                    if (resolved != null) {
                        break;
                    }
                }
            }
        }
        if (resolved == null) {
            diagnostics.add("blend profile not on this skeleton: " + slot.name());
            return BlendProfile.empty(slot.name(), neutral);
        }
        if (!slot.accepts(resolved.mode())) {
            // Not a degradation to neutral: the author picked this asset on purpose, so a profile
            // in the wrong role is reported (see BlendProfileSlot.Usage) and then honoured.
            //
            // The two directions do not behave the same, and the message has to say which this is.
            // A TIME_FACTOR table on a mask layer really is read, so its default applies. A
            // BLEND_MASK on a transition is not: BlendProfileWeights.boneAlpha answers the
            // transition's own alpha for every bone, so the table has no effect. (One message for
            // both used to promise unlisted bones would take 0, over an ordinary crossfade.)
            diagnostics.add(
                    resolved.mode() == BlendProfileMode.BLEND_MASK
                            ? "blend profile '" + slot.name() + "' is a BLEND_MASK used as a "
                                    + slot.usage() + "; it is IGNORED — the transition is an ordinary "
                                    + "whole-skeleton crossfade. Use a TIME_FACTOR or WEIGHT_FACTOR table."
                            : "blend profile '" + slot.name() + "' is a " + resolved.mode()
                                    + " profile used as a " + slot.usage()
                                    + "; unlisted bones will take "
                                    + resolved.mode().defaultScale());
        }
        return resolved;
    }

    /** Interns one clip's curve names and records its own order → binding order map. */
    private static void indexCurves(Clip clip, List<String> names, IdentityHashMap<Clip, int[]> slots) {
        if (clip == null || slots.containsKey(clip)) {
            return;
        }
        int[] map = new int[clip.curveCount()];
        for (int i = 0; i < map.length; i++) {
            String name = clip.curve(i).name();
            int at = names.indexOf(name);
            if (at < 0) {
                at = names.size();
                names.add(name);
            }
            map[i] = at;
        }
        slots.put(clip, map);
    }

    /**
     * Resolves every blend space the compiled tree references, found by walking the nodes rather than from a
     * compile-time table: the tree is what will run, so reading it cannot fall out of sync with it.
     */
    private static Map<String, BlendSpaceBinding> bindBlendSpaces(
            CompiledAnimGraph graph,
            Skeleton skeleton,
            AssetsRead read,
            SkeletonResolver skeletons,
            List<String> diagnostics) {
        // insertion-ordered: the curve name table is built by walking this, and an index order that
        // depended on hash iteration would differ between two runs of the same build
        Map<String, BlendSpaceBinding> bound = new LinkedHashMap<>();
        // every root, not just Main: a blend space only inside an animation layer (evaluated for
        // whichever blueprint links to it) or a pose cache is still evaluated
        for (AnimNode root : graph.allRoots()) {
            root.visitSubtree(node -> {
                if (!(node instanceof BlendSpaceNode blendSpace)) {
                    return;
                }
                // a driven player's asset is the variable, not the name it still holds; resolving
                // that would report "not found" for an asset the graph never asks for
                if (blendSpace.isAssetDriven()) {
                    return;
                }
                String name = blendSpace.blendSpaceName();
                if (name == null || name.isEmpty() || bound.containsKey(name)) {
                    return;
                }
                BlendSpace space = read.space(name);
                if (space == null) {
                    diagnostics.add("blend space not found: " + name);
                    return;
                }
                BlendSpaceBinding binding = BlendSpaceBinding.bind(space, skeleton, read::clip, skeletons);
                diagnostics.addAll(binding.diagnostics());
                bound.put(name, binding);
            });
        }
        return bound;
    }

    /** @return the bound blend space for that asset name, or null (node degrades to bind pose). */
    public BlendSpaceBinding blendSpace(String name) {
        return blendSpaces.get(name);
    }

    /**
     * The same for a name that only exists once the graph is running — a Blend Space Player whose asset pin is driven
     * by a Blend Space variable (design doc 39 §8). A name the graph already referenced comes out of the bind-time
     * table; anything else is bound on first use under {@link #dynamicClip(String)}'s cap and clear rule, and a
     * sample's curve the graph's table has no column for is skipped.
     */
    @Nullable
    public BlendSpaceBinding dynamicBlendSpace(@Nullable String ref) {
        if (ref == null || ref.isEmpty()) {
            return null;
        }
        BlendSpaceBinding known = blendSpaces.get(ref);
        if (known != null) {
            return known;
        }
        Dynamic<BlendSpaceBinding> cached = dynamicSpaces.get(ref);
        if (cached != null) {
            return cached.bound;
        }
        AssetsRead read = new AssetsRead(resolver, blendSpaceResolver);
        BlendSpace space = read.space(ref);
        if (space == null) {
            store(dynamicSpaces, ref, null, read);
            WarnOnce.warn(
                    "dynamic-space:" + ref, "a graph variable names a blend space that does not resolve: {}", ref);
            return null;
        }
        BlendSpaceBinding binding = BlendSpaceBinding.bind(space, skeleton, read::clip, skeletonResolver);
        store(dynamicSpaces, ref, binding, read);
        return binding;
    }

    /**
     * A sample clip's curve order mapped onto this binding's fixed table, for a blend space bound at run time. Public
     * because the node caches it per sample, as it does {@link #curveSlotsFor(Clip)} for a bind-time one.
     */
    public int[] runtimeCurveSlotsFor(@Nullable Clip clip) {
        if (clip == null) {
            return NO_CURVE_SLOTS;
        }
        int[] known = curveSlots.get(clip);
        return known != null ? known : mapCurvesOntoTable(clip);
    }

    public CompiledAnimGraph graph() {
        return graph;
    }

    public Skeleton skeleton() {
        return skeleton;
    }

    /** @return the resolved clip for the slot, or {@code null} (node degrades to bind pose). */
    public Clip clip(int slot) {
        return clips[slot];
    }

    public ClipBinding clipBinding(int slot) {
        return clipBindings[slot];
    }

    /** How to sample the slot's clip as a delta, or {@code null} for an ordinary clip (take the absolute path). */
    @Nullable
    public AdditiveSampler additiveSampler(int slot) {
        return additiveSamplers[slot];
    }

    /** One expanded per-bone table, indexed by the graph's slot order. Never null, never resized. */
    public float[] profileWeights(int index) {
        return profileWeights[index];
    }

    /** How to read {@link #profileWeights(int)} — see {@link BlendProfileWeights}. */
    public BlendProfileMode profileMode(int index) {
        return profileModes[index];
    }

    /** How many distinct named curves this graph's clips carry between them. */
    public int curveCount() {
        return curveNames.length;
    }

    public String curveName(int index) {
        return curveNames[index];
    }

    /**
     * Where a clip's own curve order lands in this binding's table. Zero-length for a clip with no curves and for an
     * unresolved slot, so a caller can loop over it without a null check.
     */
    public int[] curveSlotsFor(Clip clip) {
        int[] slots = clip == null ? null : curveSlots.get(clip);
        return slots == null ? NO_CURVE_SLOTS : slots;
    }

    public List<String> diagnostics() {
        return diagnostics;
    }

    public AnimGraphInstance newInstance() {
        return new AnimGraphInstance(this);
    }
}
