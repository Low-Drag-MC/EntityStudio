package com.lowdragmc.entitystudio.gui.editor.view;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * <b>What is in a preview viewport, counted — and the lines that say so</b>: Persona's Mesh Info,
 * the triangles and vertices of everything being drawn, the bones driving them, and the frame cost
 * beside them.
 *
 * <p>Pure arithmetic and formatting, with no UI and no client in it, so both halves can be tested
 * for what they are: which components are counted, what an invisible one contributes, what a mesh
 * shared by two renderers costs, and what the corner actually reads.
 * {@link PreviewStatsOverlay} — a {@code UIElement}, and therefore a class no headless test can even
 * load — does nothing but draw the result.
 *
 * <p>⚠️ <b>Drawn triangles, not unique ones.</b> Two objects sharing a mesh count twice, because the
 * GPU draws it twice — the question an author asks of this readout is "what is this frame costing",
 * not "how big is the asset on disk". Unreal's own stat counts the same way.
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

    private PreviewStats() {
    }

    /** Everything drawn under {@code root}, itself included. Null, or a tree with nothing in it, is zero. */
    public static Counts of(@Nullable ESObject root) {
        return root == null ? Counts.NONE : count(root, Counts.NONE);
    }

    private static Counts count(ESObject object, Counts counts) {
        // ⚠️ ONE gate, and it is the component's: isActive() is "switched on, and so is everything
        // above me", so an object switched off takes its whole subtree out of the count without
        // this walk having to notice. A second `if (!object.isEnabled()) return` was written here
        // first, and a mutation that deleted it changed nothing at all — which is the definition of
        // a check that is not being tested, and of one that can silently start disagreeing with the
        // gate that does the work.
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
            return counts;   // a renderer whose mesh has not resolved draws nothing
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
     * <p>⚠️ <b>Two different numbers, deliberately.</b> The frame rate is the whole client's — an
     * editor shares its frame with the rest of Minecraft, and a number that pretended otherwise
     * would be a lie. The milliseconds beside it are this preview's alone: the pose evaluation the
     * editor drives itself ({@code PrefabSceneAdapter.updateFrame}), which is the part an author's
     * own asset decides. 8 ms of animation at 30 fps is a heavy rig; 0.2 ms at 30 fps is something
     * else on the machine, and telling those two apart from the outside is what this exists for.
     */
    public static List<String> lines(int fps, Source source) {
        List<String> lines = new ArrayList<>(4);
        float millis = source.animationMillis();
        lines.add(String.format(Locale.ROOT, "%d fps  anim %s", fps, cost(millis)));
        Counts counts = source.counts();
        lines.add(String.format(Locale.ROOT, "%s tris  %s verts",
                compact(counts.triangles()), compact(counts.vertices())));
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
     * <p>⚠️ <b>"-" and not "0.00 ms"</b> for an unmeasured viewport: a zero there reads as "this
     * preview costs nothing", which is a different claim from "nothing has been measured yet".
     *
     * <p>And three decimals below a millisecond, because that is where these numbers live — a clip
     * preview evaluating one animation measured 0.004 ms, and printed to two decimals it says
     * "0.00 ms", which is the same thing that unmeasured looks like.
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
