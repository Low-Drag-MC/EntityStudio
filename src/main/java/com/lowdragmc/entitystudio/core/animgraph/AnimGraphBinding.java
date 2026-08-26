package com.lowdragmc.entitystudio.core.animgraph;

import com.lowdragmc.entitystudio.core.animgraph.nodes.AnimNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BlendSpaceNode;
import com.lowdragmc.entitystudio.core.clip.BlendSpace;
import com.lowdragmc.entitystudio.core.clip.BlendSpaceBinding;
import com.lowdragmc.entitystudio.core.clip.Clip;
import com.lowdragmc.entitystudio.core.clip.ClipBinding;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
    private final float[][] layerMasks;
    private final Map<String, BlendSpaceBinding> blendSpaces;
    private final List<String> diagnostics;
    /**
     * Every named curve any clip in this graph carries, deduplicated, in first-seen order.
     *
     * <p>The index into this array is what the whole runtime uses for a curve — a player accumulates
     * into it and {@code Get Curve Value} reads out of it — so that the per-frame path is array
     * arithmetic and the string only appears when something is first resolved.
     */
    private final String[] curveNames;
    /**
     * Each resolved clip's own curve order mapped onto {@link #curveNames}.
     *
     * <p>Keyed by clip <b>identity</b>: two slots naming the same asset resolve to the same
     * immutable {@link Clip}, so they share one map and a crowd sharing this binding shares the
     * arrays too. A node caches its own {@code int[]} once at state creation, which is why the hot
     * path never touches this table.
     */
    private final java.util.IdentityHashMap<Clip, int[]> curveSlots;

    private static final int[] NO_CURVE_SLOTS = new int[0];

    private AnimGraphBinding(CompiledAnimGraph graph, Skeleton skeleton, Clip[] clips,
                             ClipBinding[] clipBindings, float[][] layerMasks,
                             Map<String, BlendSpaceBinding> blendSpaces, List<String> diagnostics,
                             String[] curveNames, java.util.IdentityHashMap<Clip, int[]> curveSlots) {
        this.graph = graph;
        this.skeleton = skeleton;
        this.clips = clips;
        this.clipBindings = clipBindings;
        this.layerMasks = layerMasks;
        this.blendSpaces = Map.copyOf(blendSpaces);
        this.diagnostics = List.copyOf(diagnostics);
        this.curveNames = curveNames;
        this.curveSlots = curveSlots;
    }

    /** Graphs with no blend space nodes bind exactly as before. */
    public static AnimGraphBinding bind(CompiledAnimGraph graph, Skeleton skeleton, ClipResolver resolver) {
        return bind(graph, skeleton, resolver, name -> null);
    }

    public static AnimGraphBinding bind(CompiledAnimGraph graph, Skeleton skeleton, ClipResolver resolver,
                                        BlendSpaceResolver blendSpaceResolver) {
        List<String> diagnostics = new ArrayList<>();
        int clipCount = graph.clipCount();
        Clip[] clips = new Clip[clipCount];
        ClipBinding[] bindings = new ClipBinding[clipCount];
        for (int i = 0; i < clipCount; i++) {
            String name = graph.clipName(i);
            Clip clip = resolver.resolve(name);
            if (clip == null) {
                diagnostics.add("clip not found: " + name);
                continue;
            }
            clips[i] = clip;
            bindings[i] = ClipBinding.bind(clip, skeleton);
            for (String joint : bindings[i].unresolvedJoints()) {
                diagnostics.add("clip " + name + ": joint not in skeleton: " + joint);
            }
        }
        float[][] masks = new float[graph.maskDefCount()][];
        for (int i = 0; i < masks.length; i++) {
            masks[i] = expandMask(graph.maskDef(i), skeleton, diagnostics);
        }
        Map<String, BlendSpaceBinding> blendSpaces = bindBlendSpaces(graph, skeleton, resolver,
                blendSpaceResolver, diagnostics);
        List<String> curveNames = new ArrayList<>();
        java.util.IdentityHashMap<Clip, int[]> curveSlots = new java.util.IdentityHashMap<>();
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
        return new AnimGraphBinding(graph, skeleton, clips, bindings, masks, blendSpaces, diagnostics,
                curveNames.toArray(new String[0]), curveSlots);
    }

    /** Interns one clip's curve names and records its own order → binding order map. */
    private static void indexCurves(Clip clip, List<String> names,
                                    java.util.IdentityHashMap<Clip, int[]> slots) {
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
     * Resolves every blend space the compiled tree references. The names are discovered by walking
     * the nodes rather than carried in a compile-time table: the tree is the only thing that can
     * actually be out of date, so reading it directly cannot fall out of sync with what the graph
     * really contains.
     */
    private static Map<String, BlendSpaceBinding> bindBlendSpaces(CompiledAnimGraph graph, Skeleton skeleton,
                                                                  ClipResolver clipResolver,
                                                                  BlendSpaceResolver resolver,
                                                                  List<String> diagnostics) {
        // insertion-ordered: the curve name table is built by walking this, and an index order that
        // depended on hash iteration would differ between two runs of the same build
        Map<String, BlendSpaceBinding> bound = new java.util.LinkedHashMap<>();
        // every root, not just Main: a blend space used only inside an animation layer is still
        // going to be evaluated — by whichever blueprint links to that layer
        List<AnimNode> roots = new ArrayList<>(graph.roots());
        for (int i = 0; i < graph.cacheCount(); i++) {
            roots.add(graph.cache(i).root());
        }
        for (AnimNode root : roots) {
            root.visitSubtree(node -> {
                if (!(node instanceof BlendSpaceNode blendSpace)) {
                    return;
                }
                String name = blendSpace.blendSpaceName();
                if (name == null || name.isEmpty() || bound.containsKey(name)) {
                    return;
                }
                BlendSpace space = resolver.resolve(name);
                if (space == null) {
                    diagnostics.add("blend space not found: " + name);
                    return;
                }
                BlendSpaceBinding binding = BlendSpaceBinding.bind(space, skeleton, clipResolver::resolve);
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
     * Expands a branch filter into per-joint weights. Entries apply in order (later wins on
     * overlap): depth ≥ 0 sets the bone's subtree to 1, depth -1 sets it to 0 (v1a — graded
     * depths are v1b).
     */
    private static float[] expandMask(LayerMaskDef def, Skeleton skeleton, List<String> diagnostics) {
        int n = skeleton.jointCount();
        float[] weights = new float[n];
        String[] bones = def.bones();
        int[] depths = def.depths();
        boolean[] mark = new boolean[n];
        for (int k = 0; k < bones.length; k++) {
            int bone = skeleton.indexOf(bones[k]);
            if (bone < 0) {
                diagnostics.add("branch filter: bone not in skeleton: " + bones[k]);
                continue;
            }
            java.util.Arrays.fill(mark, false);
            mark[bone] = true;
            for (int i = bone + 1; i < n; i++) {
                int parent = skeleton.joint(i).parent();
                if (parent >= 0 && mark[parent]) {
                    mark[i] = true;
                }
            }
            float value = depths[k] >= 0 ? 1f : 0f;
            for (int i = bone; i < n; i++) {
                if (mark[i]) {
                    weights[i] = value;
                }
            }
        }
        return weights;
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

    public float[] layerMask(int index) {
        return layerMasks[index];
    }

    /** How many distinct named curves this graph's clips carry between them. */
    public int curveCount() {
        return curveNames.length;
    }

    public String curveName(int index) {
        return curveNames[index];
    }

    /**
     * Where a clip's own curve order lands in this binding's table.
     *
     * <p>Zero-length for a clip with no curves and for an unresolved slot, so a caller can loop
     * over it without a null check.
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
