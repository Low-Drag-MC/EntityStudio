package com.lowdragmc.entitystudio.client.render.iris;

import com.lowdragmc.entitystudio.ESClientConfig;
import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.render.mesh.MeshKeyed;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.MeshEdgeSplit;
import com.lowdragmc.entitystudio.runtime.animation.SkinPalette;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * Meshes as drawn under a shader pack with a shadow pass: their long faces cut smaller ({@link MeshEdgeSplit}, doc 37
 * §9).
 *
 * <p>Such a pack bends its shadow map around the player per vertex when drawing into it and per pixel when reading it,
 * so the inside of a large face lands where the map is not read for it: the face shades itself and takes shadows in
 * the wrong place, in patches that move with the player.
 *
 * <p>Cut once per mesh and scale step, shared by every renderer drawing that mesh, kept while the mesh is, and let go of
 * once no pack with shadows is in use or the setting changes. The shadow pass and the level draw the same cut, so the
 * surface casting a shadow is the surface taking it. Render thread only.
 */
public final class PackFaceSplit {

    /** Down to a rig modelled in millimetres, whose skinning scales it by a thousandth. */
    static final int MIN_STEP = -10, MAX_STEP = 8;
    /** How much longer than asked an edge may come out on a mesh drawn between two steps. */
    private static final double STEP_SLACK = 1.25;
    /**
     * Moves the steps' edges off the scales authors type (2.5, 5, 10 = 1.25 x 2^k): at one of those, rounding that
     * differs between the shadow pass's pose and the level's would put the two passes on different cuts.
     */
    private static final double STEP_NUDGE = 1e-3;
    /** Past this many more triangles a mesh is cut at the next coarser step instead, then not at all. */
    static final long MAX_ADDED_TRIANGLES = 2_000_000L;

    private static final double LN2 = Math.log(2.0);
    private static final Object SAME = new Object();
    private static final Object REFUSED = new Object();

    private static final MeshKeyed<Steps> SPLITS = new MeshKeyed<>(Steps::release);
    /** The setting the kept cuts were made at. */
    private static float madeAt = Float.NaN;

    private static int cuts;
    /** Draws handed a cut, the level's then the shadow pass's. */
    private static final int[] cutDraws = new int[2], cutDrawsLastFrame = new int[2];

    private PackFaceSplit() {}

    /**
     * The mesh to draw for {@code mesh} at {@code pose}: itself, unless a pack with shadows is drawing the level and the
     * mesh has a face longer than the setting at that size.
     *
     * @param palette the skinning it is drawn with: a skinned mesh is posed at its tree's root, so its object's and its
     *                bones' scale are in the palette
     */
    public static Mesh forDraw(Mesh mesh, Matrix4f pose, @Nullable SkinPalette palette) {
        float size = ESClientConfig.shaderPackFaceSize();
        if (!(size > 0f)
                || !IrisCompat.isUsingShaderPack()
                || !IrisCompat.hasShadowPass()
                || !IrisCompat.drawsLevel()) {
            return mesh;
        }
        if (size != madeAt) {
            if (SPLITS.size() > 0) {
                return mesh; // cut at the old setting: let go of once this frame's last pass has drawn them
            }
            madeAt = size;
        }
        Mesh drawn = SPLITS.computeIfAbsent(mesh, key -> new Steps()).get(mesh, step(pose, palette), size);
        if (drawn != mesh) {
            cutDraws[IrisCompat.isShadowPass() ? 1 : 0]++;
        }
        return drawn;
    }

    /**
     * The largest axis scale of the pose, times the largest of the skinning matrices', in powers of two with some
     * slack.
     */
    static int step(Matrix4f pose, @Nullable SkinPalette palette) {
        double scaleSq = largestAxisSq(pose);
        if (palette != null && palette.size() > 0) {
            float joints = 0f;
            for (int i = 0; i < palette.size(); i++) {
                joints = Math.max(joints, largestAxisSq(palette.matrix(i)));
            }
            scaleSq *= joints;
        }
        if (!(scaleSq > 0.0) || !Double.isFinite(scaleSq)) {
            return 0;
        }
        double steps = 0.5 * Math.log(scaleSq) / LN2 - Math.log(STEP_SLACK) / LN2 - STEP_NUDGE;
        return Math.max(MIN_STEP, Math.min(MAX_STEP, (int) Math.ceil(steps)));
    }

    private static float largestAxisSq(Matrix4f m) {
        float x = m.m00() * m.m00() + m.m01() * m.m01() + m.m02() * m.m02();
        float y = m.m10() * m.m10() + m.m11() * m.m11() + m.m12() * m.m12();
        float z = m.m20() * m.m20() + m.m21() * m.m21() + m.m22() * m.m22();
        return Math.max(x, Math.max(y, z));
    }

    /**
     * Lets go of every cut once no pack with shadows is in use or the setting moved. After the passes drawn last
     * ({@code LatePass}), which may still hold cuts queued earlier in the frame.
     */
    public static void endFrame() {
        cutDrawsLastFrame[0] = cutDraws[0];
        cutDrawsLastFrame[1] = cutDraws[1];
        cutDraws[0] = cutDraws[1] = 0;
        if (SPLITS.size() > 0
                && (!IrisCompat.isUsingShaderPack()
                        || !IrisCompat.hasShadowPass()
                        || ESClientConfig.shaderPackFaceSize() != madeAt)) {
            releaseAll();
        }
    }

    public static void sweep() {
        SPLITS.sweep();
    }

    /** Beside {@code MeshRenderCache.release}, for a holder done with a mesh before the collector is. */
    public static void release(Mesh mesh) {
        SPLITS.release(mesh);
    }

    public static void releaseAll() {
        SPLITS.clear();
        madeAt = Float.NaN;
    }

    /** Meshes looked at under the setting in use, cut or not. */
    public static int size() {
        return SPLITS.size();
    }

    /** Cuts worked out since the game started, the ones that found nothing to cut included. */
    public static int cutsMade() {
        return cuts;
    }

    /** Draws handed a cut in the last whole frame, in its shadow pass or in the level. */
    public static int cutDrawsLastFrame(boolean shadowPass) {
        return cutDrawsLastFrame[shadowPass ? 1 : 0];
    }

    /** One mesh's cuts by scale step. Never holds the mesh itself, or neither would ever be let go of. */
    static final class Steps {
        private final Object[] byStep = new Object[MAX_STEP - MIN_STEP + 1];

        Mesh get(Mesh mesh, int step, float size) {
            for (int k = step; k >= MIN_STEP; k--) {
                Object kept = byStep[k - MIN_STEP];
                if (kept == null) {
                    kept = cut(mesh, size / (float) Math.scalb(1.0, k));
                    byStep[k - MIN_STEP] = kept;
                }
                if (kept == SAME) {
                    return mesh;
                }
                if (kept != REFUSED) {
                    return (Mesh) kept;
                }
            }
            return mesh;
        }

        private static Object cut(Mesh mesh, float edge) {
            cuts++;
            Mesh cut = MeshEdgeSplit.split(mesh, edge, MeshEdgeSplit.triangleCount(mesh) + MAX_ADDED_TRIANGLES);
            if (cut == null) {
                EntityStudio.LOGGER.warn(
                        "[studio] {} would need over {} more triangles to have no edge longer than {} under the"
                                + " shader pack's shadows; cut coarser",
                        mesh.name(),
                        MAX_ADDED_TRIANGLES,
                        edge);
                return REFUSED;
            }
            return cut == mesh ? SAME : cut;
        }

        void release() {
            for (Object kept : byStep) {
                if (kept instanceof Mesh cut) {
                    MeshRenderCache.release(cut);
                    IrisMeshCache.release(cut);
                }
            }
        }
    }
}
