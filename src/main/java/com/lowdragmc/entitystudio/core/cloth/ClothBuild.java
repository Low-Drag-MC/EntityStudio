package com.lowdragmc.entitystudio.core.cloth;

import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * What a {@link ClothAsset} becomes on a mesh, worked out each time it is loaded and never stored: the welded particles
 * with their rest positions, normals and skin weights, every constraint's topology and rest state, the tethers, the
 * reference bone, and how the drawn surface follows ({@link ClothRenderMapping}). UE keeps the equivalent in the
 * clothing asset's LOD data and its cached derived data; the solver ({@link ClothSimulation}) only reads this.
 *
 * <p>Rest lengths, areas and tether lengths are in mesh units, from the mesh as authored (its bind pose); the solver
 * scales them by the rig's scale each frame. UE takes them from the skinned pose at the moment the cloth joins the solver,
 * which makes the rest shape depend on which animation frame that was.
 *
 * <p>Immutable once built and safe to share between instances of the same cloth.
 */
public final class ClothBuild {

    /** UE's {@code KinematicDistanceThreshold}, 0.1 cm: a particle allowed less than this is pinned to the animation */
    public static final float KINEMATIC_DISTANCE = 0.001f;
    /** The same threshold UE applies to the tether-ends mask's raw values */
    static final float TETHER_END_THRESHOLD = 0.1f;

    private final ClothAsset asset;
    private final ClothConfig config;
    private final Mesh mesh;
    final int particleCount;
    final float[] positions;
    final float[] normals;
    final int[] triangles;
    /** Per particle, four of the mesh's joints and their weights */
    final byte[] joints;

    final float[] weights;
    final boolean skinned;
    /** Per particle, a third of each triangle round it: what masses are made of. Mesh units². */
    final float[] areas;

    final boolean[] kinematic;
    final EnumMap<ClothTarget, float[]> masks = new EnumMap<>(ClothTarget.class);
    final int[] vertexToParticle;
    final int droppedTriangles;

    // ---- constraints, UE's order of construction ----
    final int[] edges;
    final float[] edgeRest;
    final byte[] edgeStiffness;
    final int[] bendPairs;
    final float[] bendPairRest;
    final byte[] bendPairStiffness;
    /** Shared edge e0 e1, then the two opposite points */
    final int[] elements;

    final float[] elementRestAngle;
    final byte[] elementStiffness;
    final byte[] elementBucklingStiffness;
    /** Reordered so the first point's projection onto the other two is nearest their midpoint */
    final int[] axial;

    final float[] axialBary;
    final float[] axialRest;
    final byte[] axialStiffness;
    final ClothTethers.Tethers tethers;
    final byte[] tetherStiffness;
    final byte[] tetherScale;
    final byte[] animDriveStiffness;
    final byte[] animDriveDamping;

    // ---- self collision, made only for the kind the config asks for ----
    /**
     * Each particle's neighbours within {@link #SELF_COLLISION_RINGS} edges, sorted — UE's {@code
     * DisabledCollisionElements}: {@code ringNeighbours[ringStart[i] .. ringStart[i + 1])}
     */
    @Nullable
    final int[] ringStart, ringNeighbours;
    /** The triangles with a free particle (UE's dynamic submesh), three particles each */
    @Nullable
    final int[] selfTriangles;
    /** The free particles on them (UE's {@code DynamicVertices}) */
    @Nullable
    final int[] selfPoints;
    /** UE's {@code BuildSelfCollisionData}: the free particles given a sphere, thinned to two culling radii apart */
    @Nullable
    final int[] sphereParticles;
    /** {@link #selfTriangles}' edges and adjacency for the intersection analysis; null unless it is on */
    @Nullable
    final ClothSelfIntersection.Topology selfIntersectionTopology;

    /** UE's {@code DefaultSelfCollisionDisableNeighborDistance}: points this few edges apart never collide */
    static final int SELF_COLLISION_RINGS = 5;

    private final String referenceBone;
    private final int referenceJoint;
    private final ClothRenderMapping mapping;
    private final int[] renderToParticle;

    /**
     * @param skeleton the rig the mesh is bound to, for the reference bone; null falls back to the weighted joint carrying
     *                 the most weight
     */
    public static ClothBuild of(ClothAsset asset, Mesh mesh, @Nullable Skeleton skeleton) {
        int count = mesh.submeshCount();
        if (asset.renderSubmesh < 0 || asset.renderSubmesh >= count || asset.simSubmeshIndex() >= count) {
            throw new IllegalArgumentException("cloth on submeshes " + asset.renderSubmesh + "/"
                    + asset.simSubmeshIndex() + " of a mesh with " + count);
        }
        return new ClothBuild(asset, mesh, skeleton);
    }

    private ClothBuild(ClothAsset asset, Mesh mesh, @Nullable Skeleton skeleton) {
        this.asset = asset;
        this.config = asset.config.copy();
        this.mesh = mesh;
        SubMesh sim = mesh.submesh(asset.simSubmeshIndex());
        SubMesh render = mesh.submesh(asset.renderSubmesh);
        ClothGeometry.Weld weld = ClothGeometry.weld(sim.positions(), sim.indices());
        int n = weld.particleCount();
        particleCount = n;
        positions = weld.positions();
        triangles = weld.triangles();
        vertexToParticle = weld.vertexToParticle();
        droppedTriangles = weld.droppedTriangles();
        normals = new float[3 * n];
        ClothGeometry.averagedNormals(positions, triangles, n, normals);

        // the first vertex of a welded point lends it its skin, as UE's import keeps the unique point's first
        joints = new byte[4 * n];
        weights = new float[4 * n];
        skinned = sim.isSkinned();
        boolean[] seen = new boolean[n];
        for (int v = 0; v < vertexToParticle.length; v++) {
            int p = vertexToParticle[v];
            if (p < 0 || seen[p]) {
                continue;
            }
            seen[p] = true;
            if (skinned) {
                System.arraycopy(sim.joints(), 4 * v, joints, 4 * p, 4);
                System.arraycopy(sim.weights(), 4 * v, weights, 4 * p, 4);
            }
        }

        areas = new float[n];
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            float third = triangleArea(positions, triangles[t], triangles[t + 1], triangles[t + 2]) / 3;
            areas[triangles[t]] += third;
            areas[triangles[t + 1]] += third;
            areas[triangles[t + 2]] += third;
        }

        for (ClothTarget target : ClothTarget.values()) {
            ClothMask mask = asset.enabledMask(target);
            if (mask != null && mask.values.length == n) {
                // copied: the asset's are painted in place, and a build is shared by every instance of it
                masks.put(target, mask.values.clone());
            }
        }

        kinematic = new boolean[n];
        float[] maxDistanceMask = masks.get(ClothTarget.MAX_DISTANCE);
        for (int i = 0; i < n; i++) {
            kinematic[i] = config.maxDistance.value(maxDistanceMask, i) < KINEMATIC_DISTANCE;
        }

        // ---- stretch: every triangle edge once, both ends pinned trimmed (UE's bTrimKinematicConstraints) ----
        LongLinkedOpenHashSet edgeSet = new LongLinkedOpenHashSet();
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            // UE's TrimConstraints over a valence-3 element visits (0,1), (0,2), (1,2)
            addPair(edgeSet, triangles[t], triangles[t + 1]);
            addPair(edgeSet, triangles[t], triangles[t + 2]);
            addPair(edgeSet, triangles[t + 1], triangles[t + 2]);
        }
        edges = pairs(edgeSet);
        edgeRest = restLengths(edges);
        edgeStiffness = pairIndices(edges, masks.get(ClothTarget.EDGE_STIFFNESS));

        // ---- bending: across each shared edge ----
        int[] adjacent = adjacentElements(triangles);
        if (config.useBendingElements) {
            IntArrayList kept = new IntArrayList();
            for (int e = 0; e + 3 < adjacent.length; e += 4) {
                if (!(kinematic[adjacent[e]]
                        && kinematic[adjacent[e + 1]]
                        && kinematic[adjacent[e + 2]]
                        && kinematic[adjacent[e + 3]])) {
                    kept.addElements(kept.size(), adjacent, e, 4);
                }
            }
            elements = kept.toIntArray();
            elementRestAngle = restAngles(elements, masks.get(ClothTarget.FLATNESS_RATIO));
            elementStiffness = sharedEdgeIndices(elements, masks.get(ClothTarget.BENDING_STIFFNESS));
            elementBucklingStiffness = sharedEdgeIndices(elements, masks.get(ClothTarget.BUCKLING_STIFFNESS));
            bendPairs = new int[0];
            bendPairRest = new float[0];
            bendPairStiffness = null;
        } else {
            LongLinkedOpenHashSet crossSet = new LongLinkedOpenHashSet();
            for (int e = 0; e + 3 < adjacent.length; e += 4) {
                addPair(crossSet, adjacent[e + 2], adjacent[e + 3]);
            }
            bendPairs = pairs(crossSet);
            bendPairRest = restLengths(bendPairs);
            bendPairStiffness = pairIndices(bendPairs, masks.get(ClothTarget.BENDING_STIFFNESS));
            elements = new int[0];
            elementRestAngle = new float[0];
            elementStiffness = null;
            elementBucklingStiffness = null;
        }

        // ---- area: UE's axial springs, one per triangle ----
        IntArrayList axialList = new IntArrayList();
        FloatArrayList baryList = new FloatArrayList();
        FloatArrayList axialRestList = new FloatArrayList();
        LongLinkedOpenHashSet seenTriangles = new LongLinkedOpenHashSet();
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            int[] sorted = sort3(triangles[t], triangles[t + 1], triangles[t + 2]);
            if (kinematic[sorted[0]] && kinematic[sorted[1]] && kinematic[sorted[2]]) {
                continue;
            }
            if (!seenTriangles.add(((long) sorted[0] << 42) | ((long) sorted[1] << 21) | sorted[2])) {
                continue;
            }
            axialSpring(sorted[0], sorted[1], sorted[2], axialList, baryList, axialRestList);
        }
        axial = axialList.toIntArray();
        axialBary = baryList.toFloatArray();
        axialRest = axialRestList.toFloatArray();
        axialStiffness = tripleIndices(axial, masks.get(ClothTarget.AREA_STIFFNESS));

        // ---- long range attachments ----
        boolean[] anchor = new boolean[n];
        float[] tetherEnds = masks.get(ClothTarget.TETHER_ENDS);
        for (int i = 0; i < n; i++) {
            anchor[i] = tetherEnds != null
                    ? tetherEnds[i] < TETHER_END_THRESHOLD
                    : config.maxDistance.value(maxDistanceMask, i) < KINEMATIC_DISTANCE;
        }
        tethers = ClothTethers.build(positions, triangles, n, anchor, config.useGeodesicTethers);
        tetherStiffness = particleIndices(masks.get(ClothTarget.TETHER_STIFFNESS));
        tetherScale = particleIndices(masks.get(ClothTarget.TETHER_SCALE));
        animDriveStiffness = particleIndices(masks.get(ClothTarget.ANIM_DRIVE_STIFFNESS));
        animDriveDamping = particleIndices(masks.get(ClothTarget.ANIM_DRIVE_DAMPING));

        if (config.useSelfCollisions) {
            int[][] rings = rings(triangles, n, SELF_COLLISION_RINGS);
            ringStart = rings[0];
            ringNeighbours = rings[1];
            IntArrayList dynamic = new IntArrayList();
            boolean[] onDynamic = new boolean[n];
            for (int t = 0; t + 2 < triangles.length; t += 3) {
                int a = triangles[t], b = triangles[t + 1], c = triangles[t + 2];
                // UE's FTriangleSubMesh::Init: a triangle is kinematic only when all three of its points are
                if (!(kinematic[a] && kinematic[b] && kinematic[c])) {
                    dynamic.add(a);
                    dynamic.add(b);
                    dynamic.add(c);
                    onDynamic[a] = onDynamic[b] = onDynamic[c] = true;
                }
            }
            selfTriangles = dynamic.toIntArray();
            IntArrayList points = new IntArrayList();
            for (int i = 0; i < n; i++) {
                if (onDynamic[i] && !kinematic[i]) {
                    points.add(i);
                }
            }
            selfPoints = points.toIntArray();
            sphereParticles = null;
            // UE's EditCondition: only with self collision, whose dynamic submesh it walks
            selfIntersectionTopology =
                    config.useSelfIntersections ? ClothSelfIntersection.Topology.of(selfTriangles, n) : null;
        } else {
            ringStart = ringNeighbours = selfTriangles = selfPoints = null;
            selfIntersectionTopology = null;
            if (config.useSelfCollisionSpheres) {
                // UE's IsBelowThreshold: a max distance at or under 0.1 cm gets no sphere
                boolean[] free = new boolean[n];
                for (int i = 0; i < n; i++) {
                    free[i] = config.maxDistance.value(maxDistanceMask, i) > KINEMATIC_DISTANCE;
                }
                float cullRadius =
                        config.selfCollisionSphereRadius * Math.max(1, config.selfCollisionSphereRadiusCullMultiplier);
                sphereParticles = cullRadius > 0 ? sphereParticles(positions, free, cullRadius) : new int[0];
            } else {
                sphereParticles = null;
            }
        }

        referenceBone = referenceBone(mesh, skeleton);
        int joint = -1;
        for (int j = 0; j < mesh.skinJointCount(); j++) {
            if (mesh.skinJointName(j).equals(referenceBone)) {
                joint = j;
                break;
            }
        }
        referenceJoint = joint;

        renderToParticle = asset.simSubmeshIndex() == asset.renderSubmesh ? vertexToParticle : null;
        mapping = ClothRenderMapping.bake(
                positions,
                normals,
                triangles,
                kinematic,
                render.positions(),
                render.normals(),
                renderToParticle,
                asset.useMultipleInfluences,
                asset.skinningKernelRadius,
                asset.smoothTransition,
                asset.skinBlend);
    }

    // ---- readbacks ----

    public ClothAsset asset() {
        return asset;
    }

    /** The asset's config as it was built; a simulation starts from a copy of it. */
    public ClothConfig config() {
        return config;
    }

    public Mesh mesh() {
        return mesh;
    }

    public int particleCount() {
        return particleCount;
    }

    /** Rest positions, mesh space. Do not write. */
    public float[] positions() {
        return positions;
    }

    public float[] normals() {
        return normals;
    }

    /** Three particles a triangle. Do not write. */
    public int[] triangles() {
        return triangles;
    }

    public boolean kinematic(int particle) {
        return kinematic[particle];
    }

    public int kinematicCount() {
        int count = 0;
        for (boolean k : kinematic) {
            count += k ? 1 : 0;
        }
        return count;
    }

    /** The enabled mask of a target as built, or null. */
    @Nullable
    public float[] mask(ClothTarget target) {
        return masks.get(target);
    }

    /** Triangles the weld folded flat, or found twice (a surface drawn on both sides), and dropped: for the editor. */
    public int droppedTriangles() {
        return droppedTriangles;
    }

    /** Each simulation-submesh vertex's particle, -1 for one no triangle uses. */
    public int[] vertexToParticle() {
        return vertexToParticle;
    }

    /** Each drawn vertex's particle when the drawn submesh is the simulated one, else null. */
    @Nullable
    public int[] renderToParticle() {
        return renderToParticle;
    }

    public ClothRenderMapping renderMapping() {
        return mapping;
    }

    /**
     * The bone the cloth hangs from — UE's {@code ReferenceBoneIndex}: the deepest bone every weighted bone descends
     * from. Its motion is what the velocity scales split into inertia and rigid carry. Empty for an unskinned mesh, whose
     * reference is the model itself.
     */
    public String referenceBone() {
        return referenceBone;
    }

    /** The reference bone's index among the mesh's joints, -1 when it is not one of them. */
    public int referenceJoint() {
        return referenceJoint;
    }

    public int tetherCount() {
        return tethers.count();
    }

    /** Tether {@code i}'s anchor: the pinned particle it hangs from. */
    public int tetherStart(int i) {
        return tethers.start()[i];
    }

    /** Tether {@code i}'s free particle. */
    public int tetherEnd(int i) {
        return tethers.end()[i];
    }

    public int edgeCount() {
        return edges.length / 2;
    }

    /**
     * Every edge of the triangles once, {@code low << 32 | high} — the pinned ones too, which have no spring: what a
     * drawing of the surface walks. Listed the first time asked and kept, as nothing in a build changes; two threads
     * asking at once list the same edges twice. Do not write.
     */
    public long[] surfaceEdges() {
        long[] listed = surfaceEdges;
        if (listed == null) {
            surfaceEdges = listed = ClothPaintOps.edges(triangles);
        }
        return listed;
    }

    @Nullable
    private volatile long[] surfaceEdges;

    /** The particles self collision keeps off the cloth's triangles; null when it is off. Do not write. */
    @Nullable
    public int[] selfCollisionPoints() {
        return selfPoints;
    }

    /** The particles given a self collision sphere; null when they are off. Do not write. */
    @Nullable
    public int[] selfCollisionSpheres() {
        return sphereParticles;
    }

    /** Whether the cloth was built to repair its own intersections (self collision and self intersections both on). */
    public boolean selfIntersections() {
        return selfIntersectionTopology != null;
    }

    /** The triangles self collision keeps points off: those with a free particle. */
    int selfCollisionTriangleCount() {
        return selfTriangles == null ? 0 : selfTriangles.length / 3;
    }

    // ---- construction helpers ----

    /**
     * UE's {@code FTriangleMesh::GetNRing} for every particle ({@code TriangleMesh.h:119-153}): those within {@code depth}
     * edges of it, itself not among them — as {@code {start, neighbours}}, each particle's run sorted.
     */
    static int[][] rings(int[] triangles, int n, int depth) {
        IntArrayList[] adjacent = new IntArrayList[n];
        for (int i = 0; i < n; i++) {
            adjacent[i] = new IntArrayList(6);
        }
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            for (int k = 0; k < 3; k++) {
                int a = triangles[t + k], b = triangles[t + (k + 1) % 3];
                if (!adjacent[a].contains(b)) {
                    adjacent[a].add(b);
                    adjacent[b].add(a);
                }
            }
        }
        int[] start = new int[n + 1];
        IntArrayList all = new IntArrayList();
        int[] seen = new int[n];
        java.util.Arrays.fill(seen, -1);
        IntArrayList frontier = new IntArrayList(), next = new IntArrayList(), ring = new IntArrayList();
        for (int i = 0; i < n; i++) {
            start[i] = all.size();
            seen[i] = i;
            frontier.clear();
            frontier.add(i);
            ring.clear();
            for (int level = 0; level < depth && !frontier.isEmpty(); level++) {
                next.clear();
                for (int f = 0; f < frontier.size(); f++) {
                    IntArrayList around = adjacent[frontier.getInt(f)];
                    for (int k = 0; k < around.size(); k++) {
                        int j = around.getInt(k);
                        if (seen[j] != i) {
                            seen[j] = i;
                            next.add(j);
                            ring.add(j);
                        }
                    }
                }
                IntArrayList swap = frontier;
                frontier = next;
                next = swap;
            }
            int[] sorted = ring.toIntArray();
            Arrays.sort(sorted);
            all.addElements(all.size(), sorted);
        }
        start[n] = all.size();
        return new int[][] {start, all.toIntArray()};
    }

    /**
     * UE's {@code FClothPhysicalMeshData::BuildSelfCollisionData} ({@code ClothPhysicalMeshData.cpp:96-145}): the free
     * particles in order, each kept unless one kept before it is within twice {@code radius} at rest — UE's own comment
     * says this favours the earlier ones, and so does this.
     */
    static int[] sphereParticles(float[] positions, boolean[] free, float radius) {
        int n = free.length;
        boolean[] valid = free.clone();
        float diameterSquared = 4 * radius * radius;
        IntArrayList kept = new IntArrayList();
        for (int a = 0; a < n; a++) {
            if (!valid[a]) {
                continue;
            }
            kept.add(a);
            for (int b = a + 1; b < n; b++) {
                if (!valid[b]) {
                    continue;
                }
                float x = positions[3 * b] - positions[3 * a],
                        y = positions[3 * b + 1] - positions[3 * a + 1],
                        z = positions[3 * b + 2] - positions[3 * a + 2];
                if (x * x + y * y + z * z < diameterSquared) {
                    valid[b] = false;
                }
            }
        }
        return kept.toIntArray();
    }

    private static void addPair(LongLinkedOpenHashSet set, int a, int b) {
        set.add(a < b ? ((long) a << 32) | b : ((long) b << 32) | a);
    }

    /** The pairs not pinned at both ends, in first-seen order. */
    private int[] pairs(LongLinkedOpenHashSet set) {
        IntArrayList list = new IntArrayList();
        for (long key : set) {
            int a = (int) (key >>> 32), b = (int) key;
            if (!(kinematic[a] && kinematic[b])) {
                list.add(a);
                list.add(b);
            }
        }
        return list.toIntArray();
    }

    private float[] restLengths(int[] pairs) {
        float[] rest = new float[pairs.length / 2];
        for (int i = 0; i < rest.length; i++) {
            rest[i] = distance(pairs[2 * i], pairs[2 * i + 1]);
        }
        return rest;
    }

    private float distance(int a, int b) {
        float x = positions[3 * a] - positions[3 * b],
                y = positions[3 * a + 1] - positions[3 * b + 1],
                z = positions[3 * a + 2] - positions[3 * b + 2];
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

    @Nullable
    private byte[] particleIndices(@Nullable float[] mask) {
        if (mask == null) {
            return null;
        }
        byte[] indices = new byte[particleCount];
        for (int i = 0; i < particleCount; i++) {
            indices[i] = ClothStiffness.quantise(ClothStiffness.clamp01(mask[i]));
        }
        return indices;
    }

    @Nullable
    private static byte[] pairIndices(int[] pairs, @Nullable float[] mask) {
        if (mask == null) {
            return null;
        }
        byte[] indices = new byte[pairs.length / 2];
        for (int i = 0; i < indices.length; i++) {
            float mean =
                    (ClothStiffness.clamp01(mask[pairs[2 * i]]) + ClothStiffness.clamp01(mask[pairs[2 * i + 1]])) / 2;
            indices[i] = ClothStiffness.quantise(mean);
        }
        return indices;
    }

    /** By the shared edge, the first two of each element: UE's {@code ExtractConstraintSharedEdges}. */
    @Nullable
    private static byte[] sharedEdgeIndices(int[] elements, @Nullable float[] mask) {
        if (mask == null) {
            return null;
        }
        byte[] indices = new byte[elements.length / 4];
        for (int i = 0; i < indices.length; i++) {
            float mean =
                    (ClothStiffness.clamp01(mask[elements[4 * i]]) + ClothStiffness.clamp01(mask[elements[4 * i + 1]]))
                            / 2;
            indices[i] = ClothStiffness.quantise(mean);
        }
        return indices;
    }

    @Nullable
    private static byte[] tripleIndices(int[] triples, @Nullable float[] mask) {
        if (mask == null) {
            return null;
        }
        byte[] indices = new byte[triples.length / 3];
        for (int i = 0; i < indices.length; i++) {
            float mean = (ClothStiffness.clamp01(mask[triples[3 * i]])
                            + ClothStiffness.clamp01(mask[triples[3 * i + 1]])
                            + ClothStiffness.clamp01(mask[triples[3 * i + 2]]))
                    / 3;
            indices[i] = ClothStiffness.quantise(mean);
        }
        return indices;
    }

    private static float triangleArea(float[] p, int a, int b, int c) {
        float ux = p[3 * b] - p[3 * a], uy = p[3 * b + 1] - p[3 * a + 1], uz = p[3 * b + 2] - p[3 * a + 2];
        float vx = p[3 * c] - p[3 * a], vy = p[3 * c + 1] - p[3 * a + 1], vz = p[3 * c + 2] - p[3 * a + 2];
        float x = uy * vz - uz * vy, y = uz * vx - ux * vz, z = ux * vy - uy * vx;
        return 0.5f * (float) Math.sqrt(x * x + y * y + z * z);
    }

    /**
     * UE's {@code FTriangleMesh::GetUniqueAdjacentElements}: for each edge shared by two triangles (every pair, when more
     * than two meet), the edge's ends and the two opposite points — the unflipped side's first.
     */
    static int[] adjacentElements(int[] triangles) {
        Map<Long, List<int[]>> edgeMap = new LinkedHashMap<>();
        for (int t = 0; t + 2 < triangles.length; t += 3) {
            int e0 = triangles[t], e1 = triangles[t + 1], e2 = triangles[t + 2];
            opposite(edgeMap, e0, e1, e2);
            opposite(edgeMap, e1, e2, e0);
            opposite(edgeMap, e2, e0, e1);
        }
        IntArrayList result = new IntArrayList();
        for (Map.Entry<Long, List<int[]>> entry : edgeMap.entrySet()) {
            int edge0 = (int) (entry.getKey() >>> 32), edge1 = (int) (long) entry.getKey();
            List<int[]> opposites = entry.getValue();
            for (int i = 0; i < opposites.size(); i++) {
                for (int j = i + 1; j < opposites.size(); j++) {
                    int[] o0 = opposites.get(i), o1 = opposites.get(j);
                    int first, second;
                    if (o0[1] == 0 && o1[1] == 1) {
                        first = o0[0];
                        second = o1[0];
                    } else if (o0[1] == 1 && o1[1] == 0) {
                        first = o1[0];
                        second = o0[0];
                    } else if (o0[0] < o1[0]) {
                        first = o0[0];
                        second = o1[0];
                    } else {
                        first = o1[0];
                        second = o0[0];
                    }
                    result.add(edge0);
                    result.add(edge1);
                    result.add(first);
                    result.add(second);
                }
            }
        }
        return result.toIntArray();
    }

    private static void opposite(Map<Long, List<int[]>> edgeMap, int a, int b, int opposite) {
        long key = a <= b ? ((long) a << 32) | b : ((long) b << 32) | a;
        List<int[]> list = edgeMap.computeIfAbsent(key, k -> new ArrayList<>(2));
        int flipped = a > b ? 1 : 0;
        for (int[] existing : list) {
            if (existing[0] == opposite && existing[1] == flipped) {
                return;
            }
        }
        list.add(new int[] {opposite, flipped});
    }

    /**
     * UE's {@code CalculateFlatnessRestAngles}, the legacy config's only mode: the authored fold scaled by
     * {@code 1 - flatness}, flatness from the shared edge's two particles (raw, not quantised).
     */
    private float[] restAngles(int[] elements, @Nullable float[] flatnessMask) {
        float[] rest = new float[elements.length / 4];
        ClothWeightedValue flatness = config.flatnessRatio;
        if (flatnessMask == null && flatness.low == 1f) {
            return rest; // all flat
        }
        for (int i = 0; i < rest.length; i++) {
            int e0 = elements[4 * i], e1 = elements[4 * i + 1];
            float f = flatnessMask != null
                    ? flatness.low + (flatness.high - flatness.low) * (flatnessMask[e0] + flatnessMask[e1]) * 0.5f
                    : flatness.low;
            f = Math.clamp(f, 0f, 1f);
            float angle = ClothSimulation.dihedral(
                    positions, elements[4 * i], elements[4 * i + 1], elements[4 * i + 2], elements[4 * i + 3]);
            rest[i] = (float) Math.clamp((1 - f) * angle, -Math.PI, Math.PI);
        }
        return rest;
    }

    private static int[] sort3(int a, int b, int c) {
        int[] s = {a, b, c};
        Arrays.sort(s);
        return s;
    }

    /**
     * UE's {@code FPBDAxialSpringConstraintsBase::Init}: of the three ways to project one point onto the opposite edge,
     * the one landing nearest that edge's middle; dropped when nothing in it can move.
     */
    private void axialSpring(int i1, int i2, int i3, IntArrayList out, FloatArrayList bary, FloatArrayList rest) {
        float b1 = findBary(i1, i2, i3), b2 = findBary(i2, i3, i1), b3 = findBary(i3, i1, i2);
        float d1 = Math.abs(b1 - 0.5f), d2 = Math.abs(b2 - 0.5f), d3 = Math.abs(b3 - 0.5f);
        int a = i1, b = i2, c = i3;
        float chosen = b1;
        if (d3 < d2 && d3 < d1) {
            a = i3;
            b = i1;
            c = i2;
            chosen = b3;
        } else if (d2 < d1 && d2 < d3) {
            a = i2;
            b = i3;
            c = i1;
            chosen = b2;
        }
        float pointInverseMass = (kinematic[c] ? 0 : 1 - chosen) + (kinematic[b] ? 0 : chosen);
        if ((kinematic[a] ? 0 : 1) + pointInverseMass < 1.0e-8f) {
            return;
        }
        out.add(a);
        out.add(b);
        out.add(c);
        bary.add(chosen);
        float px = (positions[3 * b] - positions[3 * c]) * chosen + positions[3 * c];
        float py = (positions[3 * b + 1] - positions[3 * c + 1]) * chosen + positions[3 * c + 1];
        float pz = (positions[3 * b + 2] - positions[3 * c + 2]) * chosen + positions[3 * c + 2];
        float x = positions[3 * a] - px, y = positions[3 * a + 1] - py, z = positions[3 * a + 2] - pz;
        rest.add((float) Math.sqrt(x * x + y * y + z * z));
    }

    /** UE's {@code FindBary}: where {@code i1} projects onto the line from i3 to i2, clamped to the segment. */
    private float findBary(int i1, int i2, int i3) {
        float p32x = positions[3 * i3] - positions[3 * i2],
                p32y = positions[3 * i3 + 1] - positions[3 * i2 + 1],
                p32z = positions[3 * i3 + 2] - positions[3 * i2 + 2];
        float p31x = positions[3 * i3] - positions[3 * i1],
                p31y = positions[3 * i3 + 1] - positions[3 * i1 + 1],
                p31z = positions[3 * i3 + 2] - positions[3 * i1 + 2];
        float lengthSquared = p32x * p32x + p32y * p32y + p32z * p32z;
        float bary = (p32x * p31x + p32y * p31y + p32z * p31z) / lengthSquared;
        return Math.clamp(bary, 0f, 1f);
    }

    /**
     * UE's {@code CalculateReferenceBoneIndex}: the deepest bone on every weighted bone's path to the root. Without a
     * skeleton to walk, the weighted joint carrying the most weight.
     */
    private String referenceBone(Mesh mesh, @Nullable Skeleton skeleton) {
        if (!skinned) {
            return "";
        }
        double[] carried = new double[mesh.skinJointCount()];
        for (int i = 0; i < 4 * particleCount; i++) {
            int joint = joints[i] & 0xFF;
            if (weights[i] > 1.0e-8f && joint < carried.length) {
                carried[joint] += weights[i];
            }
        }
        List<String> weighted = new ArrayList<>();
        for (int j = 0; j < carried.length; j++) {
            if (carried[j] > 0) {
                weighted.add(mesh.skinJointName(j));
            }
        }
        if (weighted.isEmpty()) {
            return "";
        }
        if (skeleton != null) {
            List<IntArrayList> paths = new ArrayList<>();
            for (String name : weighted) {
                int bone = skeleton.indexOf(name);
                if (bone < 0) {
                    continue;
                }
                IntArrayList path = new IntArrayList();
                for (int b = bone; b >= 0; b = skeleton.joint(b).parent()) {
                    path.add(0, b);
                }
                paths.add(path);
            }
            if (!paths.isEmpty()) {
                int common = paths.get(0).getInt(0);
                IntArrayList first = paths.get(0);
                outer:
                for (int k = 0; k < first.size(); k++) {
                    int candidate = first.getInt(k);
                    for (int p = 1; p < paths.size(); p++) {
                        if (!paths.get(p).contains(candidate)) {
                            break outer;
                        }
                    }
                    common = candidate;
                }
                return skeleton.joint(common).name();
            }
        }
        int heaviest = 0;
        for (int j = 1; j < carried.length; j++) {
            if (carried[j] > carried[heaviest]) {
                heaviest = j;
            }
        }
        return mesh.skinJointName(heaviest);
    }
}
