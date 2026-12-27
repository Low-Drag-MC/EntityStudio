package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.client.prefab.DrawnLevels;
import com.lowdragmc.entitystudio.client.prefab.EditorHidden;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabGroup;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.ToLongFunction;
import org.jetbrains.annotations.Nullable;

/**
 * What is in a preview viewport, counted, and the lines that say so — Persona's Mesh Info: the triangles and vertices
 * of everything being drawn, the bones driving them, and the frame cost beside them.
 *
 * <p>No UI in it, so it can be tested headless; {@link PreviewStatsOverlay}, a {@code UIElement} no headless test can
 * load, only draws the result.
 *
 * <p>Drawn triangles, not unique ones: two objects sharing a mesh count twice, because the GPU draws it twice. The
 * question is "what is this frame costing", not "how big is the asset". Unreal's own stat counts the same way.
 */
public final class PreviewStats {

    /**
     * @param triangles drawn triangles across every visible mesh renderer
     * @param vertices  their vertices, likewise counted per draw
     * @param meshes    how many mesh renderers contributed
     * @param bones     joints of the rig the pose is evaluated for, 0 when nothing is skinned
     */
    public record Counts(int triangles, int vertices, int meshes, int bones) {
        public static final Counts NONE = new Counts(0, 0, 0, 0);

        Counts plus(int triangles, int vertices) {
            return new Counts(this.triangles + triangles, this.vertices + vertices, meshes + 1, bones);
        }

        Counts and(Counts other) {
            return new Counts(
                    triangles + other.triangles, vertices + other.vertices, meshes + other.meshes, bones + other.bones);
        }

        public Counts withBones(int bones) {
            return new Counts(triangles, vertices, meshes, bones);
        }
    }

    private PreviewStats() {}

    /**
     * Everything drawn under {@code root}, itself included, and in the trees drawn beside its tree (a prefab previewed
     * with its Pre-mounts), every mesh at its finest level. Null, or a tree with nothing in it, is zero.
     *
     * @param hidden what the editor hides for the session, as the view drawing it is told; null for nothing
     */
    public static Counts of(@Nullable ESObject root, @Nullable EditorHidden hidden) {
        Counts counts = Counts.NONE;
        for (ESObject each : drawn(root)) {
            counts = count(each, counts, hidden, null);
        }
        return counts;
    }

    /** {@code root}, or the root of every tree of its group. */
    private static List<ESObject> drawn(@Nullable ESObject root) {
        if (root == null) {
            return List.of();
        }
        PrefabInstance tree = root.tree();
        PrefabGroup group = tree == null || tree.root() != root ? null : tree.group();
        if (group == null) {
            return List.of(root);
        }
        List<ESObject> roots = new ArrayList<>();
        for (PrefabInstance each : group.trees()) {
            if (!each.isDestroyed()) {
                roots.add(each.root());
            }
        }
        return roots;
    }

    private static Counts count(
            ESObject object, Counts counts, @Nullable EditorHidden hidden, @Nullable DrawnLevels levels) {
        // hidden, by the object's own flag or the editor's eye, is not drawn, and covers the subtree. Switched off is
        // the component's gate: isActive() is "switched on, and so is everything above me", so a switched-off object
        // takes its subtree out without a check here
        if (!object.isVisible() || hidden != null && hidden.test(object)) {
            return counts;
        }
        for (var component : object.components()) {
            if (component instanceof MeshRendererBase renderer && renderer.isActive()) {
                counts = add(counts, renderer.mesh(), levels == null ? 0 : levels.of(renderer));
            }
        }
        for (ESObject child : object.childObjects()) {
            counts = count(child, counts, hidden, levels);
        }
        return counts;
    }

    private static Counts add(Counts counts, @Nullable Mesh mesh, int level) {
        if (mesh == null) {
            return counts; // a renderer whose mesh has not resolved draws nothing
        }
        int vertices = 0;
        for (int i = 0; i < mesh.submeshCount(); i++) {
            vertices += mesh.submesh(i).vertexCount();
        }
        // the level is of the mesh last drawn, which this one may have replaced since
        return counts.plus(mesh.triangleCount(Math.min(level, mesh.lodCount())), vertices);
    }

    /**
     * Counts held between frames, each tree of a group on its own (doc 79 §6.15, §6.18.2). A tree is counted again
     * when its shape ({@link ESObject#structureEpoch}) or the editor's eye ({@link EditorHidden#version}) changed; never
     * while a view finds it still under the number it was counted at ({@code RenderBounds#stillInEditorAs}) and draws
     * every mesh at the level it did ({@link DrawnLevels#version}), which covers everything else a count reads; and
     * otherwise every {@link #RECOUNT_NANOS}.
     */
    public static final class Kept {
        /** A quarter of a second: as fresh as a reading has to be for an author to watch it move. */
        static final long RECOUNT_NANOS = 250_000_000L;

        /** What {@code still} answers for a tree no view found still this frame, as {@code RenderBounds} does. */
        public static final long NOT_STILL = 0;

        /** Weakly: a viewport whose readout is switched off is not asked again, and would hold a closed tree. */
        private final Map<ESObject, Held> held = new WeakHashMap<>();

        @Nullable
        private final DrawnLevels levels;

        /** @param levels what the view draws each mesh at; null to count every mesh at its finest */
        public Kept(@Nullable DrawnLevels levels) {
            this.levels = levels;
        }

        /**
         * The counts for {@code root} at {@code nanoTime}; {@code still} numbers a tree found still, see above, and
         * {@code hidden} is as {@link #of} takes it.
         */
        public Counts get(
                @Nullable ESObject root, long nanoTime, ToLongFunction<ESObject> still, @Nullable EditorHidden hidden) {
            List<ESObject> roots = drawn(root);
            Counts counts = Counts.NONE;
            for (ESObject each : roots) {
                Held tree = held.computeIfAbsent(each, unused -> new Held());
                counts = counts.and(tree.get(each, nanoTime, still.applyAsLong(each), hidden, levels));
            }
            if (held.size() > roots.size()) {
                held.keySet().retainAll(roots);
            }
            return counts;
        }
    }

    private static final class Held {
        private boolean counted;
        private int structure;
        private long still;
        private int hiddenVersion;
        private int levelsVersion;
        private long countedAt;
        private Counts counts = Counts.NONE;

        Counts get(
                ESObject root, long nanoTime, long still, @Nullable EditorHidden hidden, @Nullable DrawnLevels levels) {
            int structure = root.structureEpoch();
            int hiddenVersion = hidden == null ? 0 : hidden.version();
            int levelsVersion = levels == null ? 0 : levels.version();
            boolean held = counted
                    && structure == this.structure
                    && hiddenVersion == this.hiddenVersion
                    && (still != Kept.NOT_STILL && still == this.still && levelsVersion == this.levelsVersion
                            || nanoTime - countedAt < Kept.RECOUNT_NANOS);
            if (!held) {
                counts = count(root, Counts.NONE, hidden, levels);
                this.structure = structure;
                this.still = still;
                this.hiddenVersion = hiddenVersion;
                this.levelsVersion = levelsVersion;
                countedAt = nanoTime;
                counted = true;
            }
            return counts;
        }
    }

    /**
     * The joints of every active rig under a root, a prefab can carry several, each evaluated on its own: asked every
     * frame, with the rigs found again only when the root is another or its shape changed.
     */
    public static final class Rigs {
        private WeakReference<ESObject> root = new WeakReference<>(null);
        private int structure;
        /** Weakly, as {@link Kept}: a closed tree's rigs are not held by a readout no longer asked. */
        private List<WeakReference<AnimationComponent>> rigs = List.of();

        public int bones(@Nullable ESObject root) {
            if (root == null) {
                return 0;
            }
            if (this.root.get() != root || structure != root.structureEpoch()) {
                List<WeakReference<AnimationComponent>> found = new ArrayList<>();
                collect(root, found);
                rigs = found;
                this.root = new WeakReference<>(root);
                structure = root.structureEpoch();
            }
            int bones = 0;
            for (WeakReference<AnimationComponent> held : rigs) {
                AnimationComponent rig = held.get();
                if (rig != null && rig.isActive()) {
                    Skeleton skeleton = rig.poseSkeleton();
                    bones += skeleton == null ? 0 : skeleton.jointCount();
                }
            }
            return bones;
        }

        private static void collect(ESObject object, List<WeakReference<AnimationComponent>> into) {
            for (var component : object.components()) {
                if (component instanceof AnimationComponent rig) {
                    into.add(new WeakReference<>(rig));
                }
            }
            for (ESObject child : object.childObjects()) {
                collect(child, into);
            }
        }
    }

    // ------------------------------------------------------------------ what the corner says

    /** What the panel that owns a readout can tell it. */
    public interface Source {
        /** Milliseconds the preview's own per-frame update took, smoothed; negative for "not measured". */
        float animationMillis();

        /** What is being drawn. */
        Counts counts();

        /** Particles alive in the preview's own scene, or -1 when it has no particle scene. */
        default int particles() {
            return -1;
        }
    }

    /**
     * The readout, line by line, for a frame rate handed in.
     *
     * <p>Two different numbers, deliberately. The frame rate is the whole client's: an editor shares its frame with the
     * rest of Minecraft. The milliseconds are this preview's alone, the pose evaluation the editor drives
     * ({@code PrefabSceneAdapter.updateFrame}), the part the author's asset decides. 8 ms of animation at 30 fps is a
     * heavy rig; 0.2 ms at 30 fps is something else on the machine.
     */
    public static List<String> lines(int fps, Source source) {
        List<String> lines = new ArrayList<>(4);
        float millis = source.animationMillis();
        lines.add(String.format(Locale.ROOT, "%d fps  anim %s", fps, cost(millis)));
        Counts counts = source.counts();
        lines.add(String.format(
                Locale.ROOT, "%s tris  %s verts", compact(counts.triangles()), compact(counts.vertices())));
        lines.add(String.format(Locale.ROOT, "%d mesh  %d bones", counts.meshes(), counts.bones()));
        int particles = source.particles();
        if (particles >= 0) {
            lines.add(particles + " particles");
        }
        return lines;
    }

    /**
     * A millisecond reading, at a precision that says something.
     *
     * <p>"-", not "0.00 ms", for an unmeasured viewport: a zero reads as "costs nothing". Three decimals below a
     * millisecond, because that is where these numbers live (a clip preview of one animation measured 0.004 ms).
     */
    static String cost(float millis) {
        if (millis < 0f) {
            return "-";
        }
        return String.format(Locale.ROOT, millis < 1f ? "%.3f ms" : "%.2f ms", millis);
    }

    /** 12345 → 12.3k, so a count of a real character fits the corner it is drawn in. */
    public static String compact(int value) {
        if (value < 10_000) {
            return Integer.toString(value);
        }
        if (value < 1_000_000) {
            return String.format(Locale.ROOT, "%.1fk", value / 1000f);
        }
        return String.format(Locale.ROOT, "%.2fM", value / 1_000_000f);
    }

    /**
     * A smoothed millisecond reading of something measured once a frame — an exponential average, so
     * the corner does not flicker through four digits and an author can read it while it moves.
     */
    public static final class Smoothed {
        private static final float WEIGHT = 0.1f;
        private float millis = -1f;

        public void sample(long nanos) {
            float sample = nanos / 1_000_000f;
            millis = millis < 0f ? sample : millis + (sample - millis) * WEIGHT;
        }

        /** Milliseconds, or negative when nothing has been measured yet. */
        public float millis() {
            return millis;
        }
    }
}
