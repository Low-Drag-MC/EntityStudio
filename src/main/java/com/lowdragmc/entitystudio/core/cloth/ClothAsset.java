package com.lowdragmc.entitystudio.core.cloth;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/**
 * A cloth ({@code es_cloth}, design doc 72 §4.1): which part of which mesh is cloth and everything painted and tuned for
 * it — UE's {@code UClothingAssetCommon} with its LOD's physical mesh, painted maps and config, but as an asset of its own
 * rather than inside the mesh, because an imported mesh is rewritten whole on reimport and its vertex order may change.
 *
 * <p>So it remembers what the mesh looked like when the masks were painted: vertex counts and position hashes to notice a
 * change ({@link #isStale}), and the welded positions to carry the paint across one ({@link #remapTo}). What is built
 * from it each time it is loaded — particles, constraints, the render mapping — is a {@link ClothBuild}, not stored.
 *
 * <p>Two submeshes take part: the one drawn as cloth ({@link #renderSubmesh}) and the one simulated
 * ({@link #simSubmesh}, the same one unless a coarser stand-in drives a finer surface). Both are of {@link #mesh}.
 */
public final class ClothAsset {

    private static final float[] NONE = new float[0];

    /** The {@code es_mesh} reference, as asset references are written elsewhere (a serialised resource path) */
    public String mesh = "";

    public int renderSubmesh;
    /** -1 for the render submesh itself */
    public int simSubmesh = -1;
    /** The {@code es_physics_asset} the colliders come from; empty for the pose source's own (UE's own field) */
    public String physicsAsset = "";

    public final ClothConfig config = new ClothConfig();
    /** Per welded simulation particle; at most one enabled per target */
    public final List<ClothMask> masks = new ArrayList<>();

    /**
     * The simulated submesh, when it is not the drawn one, is not drawn: it is a stand-in, its shape there to drive the
     * drawn one (UE's {@code bRemoveFromMesh}, which defaults to keeping it; a coarse stand-in drawn over the surface it
     * drives is never wanted here).
     */
    public boolean hideSimMesh = true;

    // ---- how the drawn surface follows the simulated one (UE's FClothLODDataCommon) ----
    /**
     * Five nearby triangles weighted by distance instead of the nearest one. Only for a drawn submesh another one
     * drives: one drawn on its own simulated surface is on it exactly.
     */
    public boolean useMultipleInfluences;
    /** Blocks (UE's 100 cm): how far the five can reach */
    public float skinningKernelRadius = 1;
    /** Blend to skinning across triangles that are part pinned instead of following the cloth fully */
    public boolean smoothTransition;
    /**
     * Per render vertex, 0 cloth to 1 skinned: a painted fade between the two where cloth meets the body (UE's second
     * generation {@code _SkinningBlendWeight}, design doc 72 §4.6). Empty for all cloth.
     */
    public float[] skinBlend = NONE;

    // ---- what the mesh was when this was painted ----
    public int simVertexCount;
    public long simPositionHash;
    public int renderVertexCount;
    public long renderPositionHash;
    /** The welded particles' positions, mesh space: where each mask value belongs if the vertex order changes */
    public float[] particlePositions = NONE;
    /** The render vertices' positions, mesh space: where each {@link #skinBlend} value belongs */
    public float[] renderPositions = NONE;

    /** Not stored: how many times it was changed in place since it was loaded. */
    private int version;

    /**
     * Bumped by whatever changes this cloth in place — painting, a parameter typed in — so what was built from it is
     * built again ({@code ClothBuilds} shares one build per cloth as it is now).
     */
    public void changed() {
        version++;
    }

    public int version() {
        return version;
    }

    /**
     * A new cloth on a mesh's submesh, pinned all over: one enabled Max Distance mask of zeros, as UE's import gives
     * (design doc 72 §4.5) — nothing moves until a mask says where it may.
     *
     * @param simSubmesh -1 to simulate the drawn submesh itself
     */
    public static ClothAsset create(String meshRef, Mesh mesh, int renderSubmesh, int simSubmesh) {
        ClothAsset asset = new ClothAsset();
        asset.mesh = meshRef;
        asset.renderSubmesh = renderSubmesh;
        asset.simSubmesh = simSubmesh == renderSubmesh ? -1 : simSubmesh;
        asset.fingerprint(mesh);
        asset.masks.add(
                new ClothMask("Max Distance", ClothTarget.MAX_DISTANCE, true, new float[asset.particleCount()]));
        return asset;
    }

    public int simSubmeshIndex() {
        return simSubmesh < 0 ? renderSubmesh : simSubmesh;
    }

    /** How many particles the masks are painted over. */
    public int particleCount() {
        return particlePositions.length / 3;
    }

    /**
     * The enabled mask for a target, or null. With several enabled the last wins, as in UE's {@code PushWeightsToMesh};
     * {@link #enable} keeps it to one.
     */
    @Nullable
    public ClothMask enabledMask(ClothTarget target) {
        ClothMask found = null;
        for (ClothMask mask : masks) {
            if (mask.enabled && mask.target == target && mask.values.length == particleCount()) {
                found = mask;
            }
        }
        return found;
    }

    /**
     * Turns {@code mask} on and every other mask of its target off.
     *
     * @return the first other mask that was on and is now off, or null: what an editor tells the author it turned off
     */
    @Nullable
    public ClothMask enable(ClothMask mask) {
        ClothMask turnedOff = null;
        for (ClothMask other : masks) {
            if (other.target == mask.target) {
                if (other != mask && other.enabled && turnedOff == null) {
                    turnedOff = other;
                }
                other.enabled = other == mask;
            }
        }
        return turnedOff;
    }

    /**
     * Points {@code mask} at another target. An enabled mask stays enabled, and so takes the place of the one that was on
     * for the new target — the same rule as {@link #enable}.
     *
     * @return the mask that was on for the new target and is now off, or null
     */
    @Nullable
    public ClothMask retarget(ClothMask mask, ClothTarget target) {
        mask.target = target;
        return mask.enabled ? enable(mask) : null;
    }

    /** Makes this the same as {@code other}, every array copied: what an undo step puts back. */
    public void set(ClothAsset other) {
        mesh = other.mesh;
        renderSubmesh = other.renderSubmesh;
        simSubmesh = other.simSubmesh;
        physicsAsset = other.physicsAsset;
        hideSimMesh = other.hideSimMesh;
        config.set(other.config);
        masks.clear();
        for (ClothMask mask : other.masks) {
            masks.add(mask.copy());
        }
        useMultipleInfluences = other.useMultipleInfluences;
        skinningKernelRadius = other.skinningKernelRadius;
        smoothTransition = other.smoothTransition;
        skinBlend = other.skinBlend.clone();
        simVertexCount = other.simVertexCount;
        simPositionHash = other.simPositionHash;
        renderVertexCount = other.renderVertexCount;
        renderPositionHash = other.renderPositionHash;
        particlePositions = other.particlePositions.clone();
        renderPositions = other.renderPositions.clone();
        changed();
    }

    /**
     * Whether the mesh no longer looks as it did when this was painted: a submesh missing, or a different vertex count
     * or position hash on either of the two. Cheap: a pass over two vertex lists.
     */
    public boolean isStale(Mesh mesh) {
        if (renderSubmesh < 0 || renderSubmesh >= mesh.submeshCount() || simSubmeshIndex() >= mesh.submeshCount()) {
            return true;
        }
        SubMesh sim = mesh.submesh(simSubmeshIndex());
        SubMesh render = mesh.submesh(renderSubmesh);
        return sim.vertexCount() != simVertexCount
                || render.vertexCount() != renderVertexCount
                || ClothGeometry.positionHash(sim.positions()) != simPositionHash
                || ClothGeometry.positionHash(render.positions()) != renderPositionHash;
    }

    /**
     * Carries the paint onto the parts of {@code mesh} this cloth names now — another part picked, or the parts
     * {@link #remap} found: every new particle takes the mask values of the old particle nearest it, every new render
     * vertex the blend value of the old vertex nearest it, and the fingerprint becomes the new mesh's. Paint lands where
     * it was on the surface whatever happened to the vertex order; a vertex the old mesh had nothing near gets its
     * nearest neighbour's value, which is the best guess there is.
     *
     * @return the furthest any value travelled, blocks — 0 when only the order changed
     * @throws IllegalArgumentException when the mesh has no part of the number named
     */
    public float remapTo(Mesh mesh) {
        if (partProblem(mesh, renderSubmesh) == PartProblem.MISSING
                || partProblem(mesh, simSubmeshIndex()) == PartProblem.MISSING) {
            throw new IllegalArgumentException("the mesh has no part " + renderSubmesh + " / " + simSubmeshIndex()
                    + ": remap() finds the parts the cloth was painted on");
        }
        float[] oldParticles = particlePositions;
        float[] oldRender = renderPositions;
        fingerprint(mesh);
        float moved = 0;
        int[] nearest = nearest(particlePositions, oldParticles);
        for (int i = 0; i < nearest.length && oldParticles.length > 0; i++) {
            moved = Math.max(moved, distance(particlePositions, i, oldParticles, nearest[i]));
        }
        for (ClothMask mask : masks) {
            float[] remapped = new float[particleCount()];
            if (mask.values.length == oldParticles.length / 3 && oldParticles.length > 0) {
                for (int i = 0; i < remapped.length; i++) {
                    remapped[i] = mask.values[nearest[i]];
                }
            }
            mask.values = remapped;
        }
        if (skinBlend.length > 0 && skinBlend.length == oldRender.length / 3) {
            int[] nearestRender = nearest(renderPositions, oldRender);
            float[] remapped = new float[renderVertexCount];
            for (int i = 0; i < remapped.length; i++) {
                remapped[i] = skinBlend[nearestRender[i]];
            }
            skinBlend = remapped;
        } else if (skinBlend.length > 0) {
            skinBlend = new float[renderVertexCount];
        }
        return moved;
    }

    /** What {@link #remap} settled on: the parts the cloth is on now, and the furthest its paint moved. */
    public record Remap(int renderSubmesh, int simSubmesh, float moved) {}

    /**
     * Remap Paint: the parts of a changed mesh this cloth was painted on, found again, and the paint carried onto them
     * ({@link #remapTo}). A reimport can insert parts or put them in another order, so the old part numbers may name
     * another part — the body — or none: each part, drawn and simulated, is found first by its fingerprint (the same
     * vertex count and positions: only the order of the parts changed), else as the part that can be cloth whose surface
     * lies nearest where the old one did, both ways round — near the old part all over, and the old part near all of it,
     * which a body the cape hung against is not.
     *
     * @return null, the cloth untouched, when no part of the mesh can be cloth
     */
    @Nullable
    public Remap remap(Mesh mesh) {
        int render = matchPart(mesh, renderSubmesh, renderVertexCount, renderPositionHash, renderPositions);
        int sim = simSubmesh < 0
                ? render
                : matchPart(mesh, simSubmesh, simVertexCount, simPositionHash, particlePositions);
        if (render < 0 || sim < 0) {
            return null;
        }
        renderSubmesh = render;
        simSubmesh = sim == render ? -1 : sim;
        float moved = remapTo(mesh);
        return new Remap(renderSubmesh, simSubmeshIndex(), moved);
    }

    /** The part of {@code mesh} a part fingerprinted as given was; -1 when no part can be cloth. */
    private static int matchPart(Mesh mesh, int was, int count, long hash, float[] oldPositions) {
        int parts = mesh.submeshCount();
        // the same vertices, wherever the part went; the one at its old number first, for parts that are copies
        for (int k = -1; k < parts; k++) {
            int s = k < 0 ? was : k;
            if (s >= 0 && s < parts && partProblem(mesh, s) == null) {
                SubMesh part = mesh.submesh(s);
                if (part.vertexCount() == count && ClothGeometry.positionHash(part.positions()) == hash) {
                    return s;
                }
            }
        }
        int best = -1;
        double bestFit = Double.MAX_VALUE;
        for (int s = 0; s < parts; s++) {
            if (partProblem(mesh, s) != null) {
                continue;
            }
            double fit = oldPositions.length == 0
                    ? (s == was ? 0 : 1)
                    : meanNearest(oldPositions, mesh.submesh(s).positions())
                            + meanNearest(mesh.submesh(s).positions(), oldPositions);
            if (fit < bestFit) {
                bestFit = fit;
                best = s;
            }
        }
        return best;
    }

    /** How far, on average, a point of {@code from} is from the nearest point of {@code to}; brute force. */
    private static double meanNearest(float[] from, float[] to) {
        int fromCount = from.length / 3, toCount = to.length / 3;
        if (fromCount == 0 || toCount == 0) {
            return Double.MAX_VALUE / 4;
        }
        double sum = 0;
        for (int i = 0; i < fromCount; i++) {
            float best = Float.MAX_VALUE;
            for (int j = 0; j < toCount; j++) {
                best = Math.min(best, distanceSquared(from, i, to, j));
            }
            sum += Math.sqrt(best);
        }
        return sum / fromCount;
    }

    /** Why a part of a mesh cannot be cloth: what the cloth editor refuses and the runtime would not build. */
    public enum PartProblem {
        /** No such part: the mesh has fewer */
        MISSING,
        /** Weighted to no bone: nothing to hang it from */
        NOT_SKINNED,
        NO_TRIANGLES
    }

    /** Why {@code part} of {@code mesh} cannot be cloth, or null when it can. */
    @Nullable
    public static PartProblem partProblem(Mesh mesh, int part) {
        if (part < 0 || part >= mesh.submeshCount()) {
            return PartProblem.MISSING;
        }
        SubMesh submesh = mesh.submesh(part);
        if (!submesh.isSkinned()) {
            return PartProblem.NOT_SKINNED;
        }
        return submesh.indices().length < 3 ? PartProblem.NO_TRIANGLES : null;
    }

    private void fingerprint(Mesh mesh) {
        SubMesh sim = mesh.submesh(simSubmeshIndex());
        SubMesh render = mesh.submesh(renderSubmesh);
        simVertexCount = sim.vertexCount();
        simPositionHash = ClothGeometry.positionHash(sim.positions());
        renderVertexCount = render.vertexCount();
        renderPositionHash = ClothGeometry.positionHash(render.positions());
        particlePositions = ClothGeometry.weld(sim.positions(), sim.indices()).positions();
        renderPositions = render.positions().clone();
    }

    /** For each point of {@code to}, the index of the nearest point of {@code from}; brute force, an editor action. */
    private static int[] nearest(float[] to, float[] from) {
        int[] result = new int[to.length / 3];
        int fromCount = from.length / 3;
        for (int i = 0; i < result.length; i++) {
            float best = Float.MAX_VALUE;
            for (int j = 0; j < fromCount; j++) {
                float d = distanceSquared(to, i, from, j);
                if (d < best) {
                    best = d;
                    result[i] = j;
                }
            }
        }
        return result;
    }

    private static float distanceSquared(float[] a, int i, float[] b, int j) {
        float x = a[3 * i] - b[3 * j], y = a[3 * i + 1] - b[3 * j + 1], z = a[3 * i + 2] - b[3 * j + 2];
        return x * x + y * y + z * z;
    }

    private static float distance(float[] a, int i, float[] b, int j) {
        return (float) Math.sqrt(distanceSquared(a, i, b, j));
    }

    public ClothAsset copy() {
        ClothAsset copy = new ClothAsset();
        copy.mesh = mesh;
        copy.renderSubmesh = renderSubmesh;
        copy.simSubmesh = simSubmesh;
        copy.physicsAsset = physicsAsset;
        copy.hideSimMesh = hideSimMesh;
        copy.config.set(config);
        for (ClothMask mask : masks) {
            copy.masks.add(mask.copy());
        }
        copy.useMultipleInfluences = useMultipleInfluences;
        copy.skinningKernelRadius = skinningKernelRadius;
        copy.smoothTransition = smoothTransition;
        copy.skinBlend = skinBlend.clone();
        copy.simVertexCount = simVertexCount;
        copy.simPositionHash = simPositionHash;
        copy.renderVertexCount = renderVertexCount;
        copy.renderPositionHash = renderPositionHash;
        copy.particlePositions = particlePositions.clone();
        copy.renderPositions = renderPositions.clone();
        return copy;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ClothAsset a
                && mesh.equals(a.mesh)
                && renderSubmesh == a.renderSubmesh
                && simSubmesh == a.simSubmesh
                && physicsAsset.equals(a.physicsAsset)
                && hideSimMesh == a.hideSimMesh
                && config.equals(a.config)
                && masks.equals(a.masks)
                && useMultipleInfluences == a.useMultipleInfluences
                && skinningKernelRadius == a.skinningKernelRadius
                && smoothTransition == a.smoothTransition
                && Arrays.equals(skinBlend, a.skinBlend)
                && simVertexCount == a.simVertexCount
                && simPositionHash == a.simPositionHash
                && renderVertexCount == a.renderVertexCount
                && renderPositionHash == a.renderPositionHash
                && Arrays.equals(particlePositions, a.particlePositions)
                && Arrays.equals(renderPositions, a.renderPositions);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mesh, renderSubmesh, simSubmesh, physicsAsset, masks.size(), simPositionHash);
    }
}
