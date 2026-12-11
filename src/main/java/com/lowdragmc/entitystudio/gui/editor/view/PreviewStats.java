package com.lowdragmc.entitystudio.gui.editor.view;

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
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * What is in a preview viewport, counted, and the lines that say so — Persona's Mesh Info: the triangles and vertices
 * of everything being drawn, the bones driving them, and the frame cost beside them.
 *
 * <p>Pure arithmetic and formatting, with no UI and no client in it, so it can be tested headless;
 * {@link PreviewStatsOverlay}, a {@code UIElement} no headless test can load, only draws the result.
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

        public Counts withBones(int bones) {
            return new Counts(triangles, vertices, meshes, bones);
        }
    }

    private PreviewStats() {}

    /**
     * Everything drawn under {@code root}, itself included, and in the trees drawn beside its tree (a prefab previewed
     * with its Pre-mounts). Null, or a tree with nothing in it, is zero.
     */
    public static Counts of(@Nullable ESObject root) {
        if (root == null) {
            return Counts.NONE;
        }
        PrefabInstance tree = root.tree();
        PrefabGroup group = tree == null || tree.root() != root ? null : tree.group();
        if (group == null) {
            return count(root, Counts.NONE);
        }
        Counts counts = Counts.NONE;
        for (PrefabInstance each : group.trees()) {
            if (!each.isDestroyed()) {
                counts = count(each.root(), counts);
            }
        }
        return counts;
    }

    private static Counts count(ESObject object, Counts counts) {
        // one gate, the component's: isActive() is "switched on, and so is everything above me", so a switched-off
        // object takes its subtree out of the count. A second check on the object here would be redundant (deleting
        // it changes nothing, so nothing tests it) and could drift from the gate that does the work
        for (var component : object.components()) {
            if (component instanceof MeshRendererBase renderer && renderer.isActive()) {
                counts = add(counts, renderer.mesh());
            }
        }
        for (ESObject child : object.childObjects()) {
            counts = count(child, counts);
        }
        return counts;
    }

    /** Joints of every active rig under {@code root} — a prefab can carry several, each evaluated on its own. */
    public static int bones(@Nullable ESObject root) {
        if (root == null) {
            return 0;
        }
        int bones = 0;
        for (var component : root.components()) {
            if (component instanceof AnimationComponent animation && animation.isActive()) {
                Skeleton skeleton = animation.poseSkeleton();
                bones += skeleton == null ? 0 : skeleton.jointCount();
            }
        }
        for (ESObject child : root.childObjects()) {
            bones += bones(child);
        }
        return bones;
    }

    private static Counts add(Counts counts, @Nullable Mesh mesh) {
        if (mesh == null) {
            return counts; // a renderer whose mesh has not resolved draws nothing
        }
        int triangles = 0;
        int vertices = 0;
        for (int i = 0; i < mesh.submeshCount(); i++) {
            var submesh = mesh.submesh(i);
            triangles += submesh.indices().length / 3;
            vertices += submesh.vertexCount();
        }
        return counts.plus(triangles, vertices);
    }

    /**
     * Counts held between frames. Walking a scene of two thousand objects for its triangles, and again for its bones,
     * every frame was a tenth of the editor's render thread (doc 79 §6.15). Counted again when the tree is another one
     * or its shape changed ({@link ESObject#structureEpoch}), and otherwise every {@link #RECOUNT_NANOS}, which is
     * what catches the changes that leave the shape alone: an object or renderer switched off, a mesh resolved.
     */
    public static final class Kept {
        /** A quarter of a second: as fresh as a reading has to be for an author to watch it move. */
        static final long RECOUNT_NANOS = 250_000_000L;

        /** Weakly: a viewport whose readout is switched off is not asked again, and would hold a closed tree. */
        private WeakReference<ESObject> root = new WeakReference<>(null);

        private boolean rooted;
        private int structure;
        private long countedAt;
        private Counts counts = Counts.NONE;
        private boolean counted;

        /** The counts for {@code root} at {@code nanoTime}, from {@code count} when the ones held may be stale. */
        public Counts get(@Nullable ESObject root, long nanoTime, Supplier<Counts> count) {
            int structure = root == null ? 0 : root.structureEpoch();
            boolean same = rooted ? root != null && this.root.get() == root : root == null;
            if (!counted || !same || structure != this.structure || nanoTime - countedAt >= RECOUNT_NANOS) {
                counts = count.get();
                this.root = new WeakReference<>(root);
                rooted = root != null;
                this.structure = structure;
                countedAt = nanoTime;
                counted = true;
            }
            return counts;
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
