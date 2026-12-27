package com.lowdragmc.entitystudio.client.prefab;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.client.material.ShaderPrograms;
import com.lowdragmc.entitystudio.client.render.iris.IrisCompat;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderCache;
import com.lowdragmc.entitystudio.client.render.mesh.MeshRenderData;
import com.lowdragmc.entitystudio.core.material.Material;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.runtime.prefab.BoundsSettings;
import com.lowdragmc.entitystudio.runtime.prefab.DrawStateListener;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.ESTransform;
import com.lowdragmc.entitystudio.runtime.prefab.FirstPersonRender;
import com.lowdragmc.entitystudio.runtime.prefab.IChildSpace;
import com.lowdragmc.entitystudio.runtime.prefab.LightSampling;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererBase;
import com.lowdragmc.entitystudio.runtime.prefab.MeshRendererComponent;
import com.lowdragmc.entitystudio.runtime.prefab.MeshSortMode;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.Util;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * A tree's static batch (doc 86): its static parts read off it, merged into blocks on a background thread
 * ({@link StaticBatchBuild}), each block drawn at the tree's root by a {@link StaticBatchRenderer}, and the parts a
 * block draws marked on their renderers ({@link MeshRendererBase#staticBatchedSections}) for the walk to pass by.
 *
 * <p>Kept to the tree as it is, once a frame before it is first drawn ({@link #prepare}). A part hidden is taken out of
 * its block's triangles and put back when shown, that frame. One that moved within the tree, is drawn otherwise than
 * when it was read, or is hidden and shown again and again, is drawn by its renderer from then on, which the log says
 * once. A change to the tree's shape, a material saved, or a renderer marked static reads the tree again.
 *
 * <p>What it reads to know: the culling's record of the tree ({@link RenderBounds#stillThisFrame}), which says when
 * nothing it covers changed (every object's switches and place, every component's switch); each renderer's word that
 * something about its drawing changed ({@link DrawStateListener}); and a few parts' renderers compared in full each
 * frame, for whatever is changed without a word.
 */
final class StaticBatchSet implements DrawStateListener {

    /** Frames a tree's shape must hold before it is read: one being built up is not merged at every step. */
    static final int SETTLE_FRAMES = 10;

    /** Frames between looks at renderers marked static that had no mesh or material yet. */
    private static final int UNRESOLVED_RETRY_FRAMES = 60;

    /** Parts whose renderers are compared in full each frame. */
    private static final int ROLL_PARTS = 64;

    /** Shown and hidden more than this many times within {@link #TOGGLE_WINDOW_NANOS}, a part is drawn on its own. */
    private static final int MAX_TOGGLES = 4;

    private static final long TOGGLE_WINDOW_NANOS = 2_000_000_000L;

    private static final long NOT_CHECKED = Long.MIN_VALUE;

    private static final ESObject[] NO_OBJECTS = new ESObject[0];
    private static final MeshRendererComponent[] NO_RENDERERS = new MeshRendererComponent[0];
    private static final Mesh[] NO_MESHES = new Mesh[0];
    private static final StaticBatchKey[] NO_KEYS = new StaticBatchKey[0];
    private static final StaticBatchCombine.Block[] NO_BLOCKS = new StaticBatchCombine.Block[0];
    private static final StaticBatchRenderer[] NO_PROXIES = new StaticBatchRenderer[0];
    private static final int[] NO_INTS = new int[0];
    private static final float[] NO_FLOATS = new float[0];
    private static final long[] NO_LONGS = new long[0];
    private static final byte[] NO_BYTES = new byte[0];
    private static final boolean[] NO_BOOLEANS = new boolean[0];

    enum State {
        /** Waiting for the tree's shape to hold. */
        SETTLING,
        /** Read; nothing in it to merge. */
        EMPTY,
        BUILDING,
        LIVE,
        /** Its merge failed; read again when its shape changes. */
        FAILED
    }

    private enum Reason {
        MOVED("moved within the prefab"),
        CHANGED("changed how they are drawn (mesh, material, custom data or render settings)"),
        TOGGLED("were shown and hidden too often"),
        UNMARKED(null);

        @Nullable
        private final String said;

        Reason(@Nullable String said) {
            this.said = said;
        }
    }

    final PrefabInstance tree;
    final ESObject root;

    State state = State.SETTLING;
    int usedInFrame;

    /** When it was last drawn, as {@link StaticBatches} sweeps, in {@code Util.getMillis()}. */
    long seenAt = Util.getMillis();

    private int structure;
    private long materialRevision;
    private int shaderEpoch = ShaderPrograms.epoch();
    private int settledFrom;
    private int preparedFrame = Integer.MIN_VALUE;
    private boolean rebuildWanted;

    /** Renderers that said something changed, by any thread; handled on the render thread. */
    private final Set<MeshRendererBase> changed = ConcurrentHashMap.newKeySet();

    // ---- what was read of the tree

    /** Every plain mesh renderer it was read with, each told to say when how it draws changes. */
    private MeshRendererComponent[] watched = NO_RENDERERS;
    /** Those of them marked static then; one marked later reads the tree again. */
    private Set<MeshRendererBase> markedWhenRead = Collections.emptySet();
    /** Marked static, with no mesh or a material missing: looked at again now and then. */
    private List<Unresolved> unresolved = List.of();

    private int retryAt;

    // the rest only while it has at least two parts to merge

    private ESObject[] objects = NO_OBJECTS;
    private int[] parents = NO_INTS;
    private float[] trs = NO_FLOATS;

    private int partCount;
    private MeshRendererComponent[] renderers = NO_RENDERERS;
    private Mesh[] meshes = NO_MESHES;
    private int[] objectOf = NO_INTS;
    private int[] sectionOf = NO_INTS;
    private StaticBatchKey[] keys = NO_KEYS;
    private Map<MeshRendererBase, int[]> partsOf = Map.of();

    @Nullable
    private StaticBatchBuild build;

    // ---- drawing

    private StaticBatchCombine.Block[] blocks = NO_BLOCKS;
    private StaticBatchRenderer[] proxies = NO_PROXIES;
    /** Per block, the mesh it is drawn with now: its own, one without the parts hidden, or null for none to draw. */
    private Mesh[] shown = NO_MESHES;

    private boolean[] blockDirty = NO_BOOLEANS;
    private boolean anyBlockDirty;

    private int[] blockOf = NO_INTS;
    private boolean[] dropped = NO_BOOLEANS;
    private boolean[] included = NO_BOOLEANS;
    private long[] toggleWindow = NO_LONGS;
    private byte[] toggles = NO_BYTES;
    private boolean[] objectShown = NO_BOOLEANS;
    private boolean[] objectMoved = NO_BOOLEANS;
    private boolean masked;

    private long checkedTape = NOT_CHECKED;
    /** {@link ESObject#visibleDistanceEpoch} the parts were last all checked at. */
    private int distances;

    private int rollAt;

    /** Where the tree stood when it was culled this frame, which the blocks are culled by. */
    private final Matrix4f toWorld = new Matrix4f();

    private double ox, oy, oz;
    private int placedFrame = Integer.MIN_VALUE;
    private double[] worldBoxes = new double[0];
    private int boxesFrame = Integer.MIN_VALUE;
    private final Matrix4f rootMatrix = new Matrix4f();
    private final Matrix4f boxMatrix = new Matrix4f();
    private final Matrix4f hostMatrix = new Matrix4f();
    private final Vector3f corner = new Vector3f();

    // ---- the parts AUTO lights, lit per vertex or at one place by their size as drawn alone

    /** Those parts. */
    private int[] autoParts = NO_INTS;
    /** Per one of them, its object's axes in the root's space, each times its mesh's size along it: nine floats. */
    private float[] autoColumns = NO_FLOATS;
    /** HᵀH of the host's matrix H they were last decided under: how long an axis is drawn, whichever way it turns. */
    private final float[] gram = new float[6];

    private final float[] gramNow = new float[6];

    // ---- what the log is told after a frame's checks

    private final int[] droppedNow = new int[Reason.values().length];
    private final int[] firstDropped = new int[Reason.values().length];
    /** The reasons the log was told of for this batch: each once. */
    private final boolean[] told = new boolean[Reason.values().length];

    StaticBatchSet(PrefabInstance tree, int now) {
        this.tree = tree;
        this.root = tree.root();
        this.structure = root.structureEpoch();
        this.materialRevision = MeshRendererBase.materialRevision();
        this.settledFrom = now;
        this.usedInFrame = now;
    }

    @Override
    public void drawStateChanged(MeshRendererBase renderer) {
        changed.add(renderer);
    }

    /**
     * Brings the batch up to the tree as it is now: once a frame, before the tree is first drawn in it. Whether its
     * blocks are to be drawn.
     */
    boolean prepare(PrefabRenderContext context, int now) {
        if (preparedFrame == now) {
            return state == State.LIVE;
        }
        preparedFrame = now;
        // a program built again may read what a merge cannot (a graph saved, the resources reloaded)
        if (root.structureEpoch() != structure
                || materialRevision != MeshRendererBase.materialRevision()
                || shaderEpoch != ShaderPrograms.epoch()
                || rebuildWanted) {
            release();
            structure = root.structureEpoch();
            materialRevision = MeshRendererBase.materialRevision();
            shaderEpoch = ShaderPrograms.epoch();
            rebuildWanted = false;
            settledFrom = now;
            state = State.SETTLING;
        }
        switch (state) {
            case SETTLING -> {
                if (now - settledFrom >= SETTLE_FRAMES) {
                    read(context, now);
                }
            }
            case EMPTY, FAILED -> {
                takeChanged();
                lookAgainAtUnresolved(now);
            }
            case BUILDING -> {
                takeChanged();
                if (build != null && build.result.isDone()) {
                    install();
                }
            }
            case LIVE -> {
                keepUp(now);
                keepScale(context);
            }
        }
        return state == State.LIVE;
    }

    /** A tree scaled so that a part lit by {@code AUTO} would be lit otherwise alone is merged again. */
    private void keepScale(PrefabRenderContext context) {
        if (autoParts.length == 0 || !hostGram(context, gramNow) || build == null) {
            return;
        }
        System.arraycopy(gramNow, 0, gram, 0, gram.length);
        boolean[] decided = build.recipe.perVertex;
        for (int i = 0; i < autoParts.length; i++) {
            if (StaticBatchBuild.perVertexUnder(autoColumns, i * 9, gram) != decided[autoParts[i]]) {
                rebuildWanted = true;
                return;
            }
        }
    }

    /** Draws the blocks, at the root's place now, each culled by its own box. */
    void draw(PrefabRenderContext context, int now) {
        rootMatrix.set(root.transform().localToWorld());
        boolean boxed = placedFrame == now;
        if (boxed && boxesFrame != now) {
            measureBlocks();
            boxesFrame = now;
        }
        PerspectivePass pass = context.pass();
        RenderBounds.Cull cull = context.cull();
        boolean shadow = IrisCompat.isShadowPass();
        float within = cull == null ? 0f : cull.seenWithin(root);
        for (int b = 0; b < blocks.length; b++) {
            StaticBatchRenderer proxy = proxies[b];
            if (shown[b] == null || pass != null && !pass.draws(proxy) || shadow && !proxy.castsShadow()) {
                continue;
            }
            if (boxed
                    && cull != null
                    && !RenderBounds.drawnBox(proxy.boundsSettings(), cull, within, worldBoxes, b * 6)) {
                continue;
            }
            MeshDrawing.draw(context, proxy, rootMatrix, null);
            StaticBatches.countDrawn();
        }
    }

    /** Where the culling found the tree this frame: its matrix into the level and its origin there. */
    void placed(Matrix4fc toWorld, double ox, double oy, double oz, int now) {
        this.toWorld.set(toWorld);
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
        placedFrame = now;
    }

    private void measureBlocks() {
        if (worldBoxes.length != blocks.length * 6) {
            worldBoxes = new double[blocks.length * 6];
        }
        boxMatrix.set(toWorld).mul(rootMatrix);
        for (int b = 0; b < blocks.length; b++) {
            float[] box = blocks[b].box();
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
            for (int i = 0; i < 8; i++) {
                boxMatrix.transformPosition(
                        (i & 1) == 0 ? box[0] : box[3],
                        (i & 2) == 0 ? box[1] : box[4],
                        (i & 4) == 0 ? box[2] : box[5],
                        corner);
                minX = Math.min(minX, corner.x);
                minY = Math.min(minY, corner.y);
                minZ = Math.min(minZ, corner.z);
                maxX = Math.max(maxX, corner.x);
                maxY = Math.max(maxY, corner.y);
                maxZ = Math.max(maxZ, corner.z);
            }
            int at = b * 6;
            worldBoxes[at] = ox + minX;
            worldBoxes[at + 1] = oy + minY;
            worldBoxes[at + 2] = oz + minZ;
            worldBoxes[at + 3] = ox + maxX;
            worldBoxes[at + 4] = oy + maxY;
            worldBoxes[at + 5] = oz + maxZ;
        }
    }

    // ---- reading the tree

    /** Reads the tree's static parts and starts their merge, or takes one made for a tree like it. */
    private void read(PrefabRenderContext context, int now) {
        List<ESObject> objectList = new ArrayList<>();
        List<Integer> parentList = new ArrayList<>();
        List<MeshRendererComponent> watchedList = new ArrayList<>();
        List<Unresolved> unresolvedList = new ArrayList<>();
        Set<MeshRendererBase> marked = Collections.newSetFromMap(new IdentityHashMap<>());
        List<ReadPart> parts = new ArrayList<>();
        visit(root, -1, objectList, parentList, watchedList, unresolvedList, marked, parts);
        distances = root.visibleDistanceEpoch();
        watched = watchedList.toArray(new MeshRendererComponent[0]);
        for (MeshRendererComponent renderer : watched) {
            renderer.setDrawStateListener(this);
        }
        markedWhenRead = marked;
        unresolved = unresolvedList;
        retryAt = now + UNRESOLVED_RETRY_FRAMES;
        changed.clear();
        if (parts.size() < 2) {
            forgetParts();
            state = State.EMPTY;
            return;
        }
        objects = objectList.toArray(new ESObject[0]);
        parents = new int[objects.length];
        trs = new float[objects.length * 10];
        for (int i = 0; i < objects.length; i++) {
            parents[i] = parentList.get(i);
            if (i > 0) {
                ESTransform transform = objects[i].transform();
                Vector3f p = transform.localPosition(), s = transform.localScale();
                Quaternionf r = transform.localRotation();
                int at = i * 10;
                trs[at] = p.x;
                trs[at + 1] = p.y;
                trs[at + 2] = p.z;
                trs[at + 3] = r.x;
                trs[at + 4] = r.y;
                trs[at + 5] = r.z;
                trs[at + 6] = r.w;
                trs[at + 7] = s.x;
                trs[at + 8] = s.y;
                trs[at + 9] = s.z;
            }
        }
        partCount = parts.size();
        renderers = new MeshRendererComponent[partCount];
        meshes = new Mesh[partCount];
        objectOf = new int[partCount];
        sectionOf = new int[partCount];
        keys = new StaticBatchKey[partCount];
        Map<MeshRendererBase, int[]> byRenderer = new IdentityHashMap<>();
        for (int p = 0; p < partCount; p++) {
            ReadPart part = parts.get(p);
            renderers[p] = part.renderer();
            meshes[p] = part.mesh();
            objectOf[p] = part.object();
            sectionOf[p] = part.section();
            keys[p] = part.key();
            int[] before = byRenderer.get(renderers[p]);
            int[] after = before == null ? new int[1] : Arrays.copyOf(before, before.length + 1);
            after[after.length - 1] = p;
            byRenderer.put(renderers[p], after);
        }
        partsOf = byRenderer;
        StaticBatchBuild.Recipe recipe =
                new StaticBatchBuild.Recipe(parents, trs, meshes, objectOf, sectionOf, keys, decideAutoLight(context));
        build = StaticBatches.buildFor(recipe);
        build.users++;
        state = State.BUILDING;
        if (build.result.isDone()) {
            install();
        }
    }

    /** Per part, whether {@code AUTO} lights it per vertex where the tree is drawn now, as drawn alone. */
    private boolean[] decideAutoLight(PrefabRenderContext context) {
        boolean[] perVertex = new boolean[partCount];
        int count = 0;
        for (StaticBatchKey key : keys) {
            if (key.sampling() == LightSampling.AUTO) {
                count++;
            }
        }
        autoParts = new int[count];
        autoColumns = new float[count * 9];
        if (count == 0) {
            return perVertex;
        }
        hostGram(context, gram);
        float[] linear = StaticBatchBuild.linearToRoot(parents, trs);
        for (int p = 0, a = 0; p < partCount; p++) {
            if (keys[p].sampling() != LightSampling.AUTO) {
                continue;
            }
            float[] box = meshes[p].bounds();
            int from = objectOf[p] * 9, to = a * 9;
            for (int j = 0; j < 3; j++) {
                float size = box[j + 3] - box[j];
                for (int k = 0; k < 3; k++) {
                    autoColumns[to + j * 3 + k] = linear[from + j * 3 + k] * size;
                }
            }
            perVertex[p] = StaticBatchBuild.perVertexUnder(autoColumns, to, gram);
            autoParts[a++] = p;
        }
        return perVertex;
    }

    /**
     * Each object the walk could reach a part through: in this tree, not a joint, not attached to another mount, and
     * not hung from a component that places its children itself (a spring arm). Parents before children.
     */
    private void visit(
            ESObject object,
            int parent,
            List<ESObject> objectList,
            List<Integer> parentList,
            List<MeshRendererComponent> watchedList,
            List<Unresolved> unresolvedList,
            Set<MeshRendererBase> marked,
            List<ReadPart> parts) {
        if (!object.hasComponentsInSubtree() || object.tree() != tree) {
            return;
        }
        if (parent >= 0
                && (object.transform().isBoundToJoint()
                        || !object.attachedMount().isEmpty()
                        || hangsChildren(objectList.get(parent)))) {
            return;
        }
        int index = objectList.size();
        objectList.add(object);
        parentList.add(parent);
        List<ESComponent> components = object.components();
        for (int i = 0; i < components.size(); i++) {
            // a plain mesh renderer drawn as ours draws it: not one a mod gave a drawer of its own
            if (!MeshDrawer.drawsKept(components.get(i))) {
                continue;
            }
            MeshRendererComponent renderer = (MeshRendererComponent) components.get(i);
            watchedList.add(renderer);
            if (!renderer.isStaticBatching()) {
                continue;
            }
            marked.add(renderer);
            Mesh mesh = renderer.mesh();
            if (mesh == null) {
                unresolvedList.add(new Unresolved(renderer, null, 0));
                continue;
            }
            if (!mergeable(renderer, mesh)) {
                continue;
            }
            for (int s = 0; s < mesh.submeshCount(); s++) {
                int slot = mesh.submesh(s).materialSlot();
                Material material = renderer.materialForSlot(slot);
                if (material == null) {
                    continue;
                }
                List<Material> overlays = renderer.overlaysForSlot(slot);
                if (MeshDrawing.mergeable(renderer, material, overlays)) {
                    parts.add(new ReadPart(renderer, mesh, index, s, keyOf(renderer, material, overlays)));
                }
            }
            int missing = missingMaterials(renderer, mesh);
            if (missing > 0) {
                unresolvedList.add(new Unresolved(renderer, mesh, missing));
            }
        }
        List<ESObject> children = object.childObjects();
        for (int i = 0; i < children.size(); i++) {
            visit(children.get(i), index, objectList, parentList, watchedList, unresolvedList, marked, parts);
        }
    }

    /**
     * Into {@code out}, {@link StaticBatchBuild#gram} of the matrix the root is drawn with here; whether that is not
     * what the parts were decided under, beyond float noise. Turned any way, it stays the same.
     */
    private boolean hostGram(PrefabRenderContext context, float[] out) {
        hostMatrix.set(context.poseStack().last().pose()).mul(root.transform().localToWorld());
        StaticBatchBuild.gram(hostMatrix, out);
        for (int i = 0; i < out.length; i++) {
            if (Math.abs(out[i] - gram[i]) > 1e-4f * Math.max(1f, Math.abs(gram[i]))) {
                return true;
            }
        }
        return false;
    }

    private record ReadPart(MeshRendererComponent renderer, Mesh mesh, int object, int section, StaticBatchKey key) {}

    /** A renderer marked static as it was read: with no mesh, or this many sections with no material. */
    private record Unresolved(MeshRendererComponent renderer, @Nullable Mesh mesh, int missing) {}

    private static int missingMaterials(MeshRendererComponent renderer, Mesh mesh) {
        int missing = 0;
        for (int s = 0; s < mesh.submeshCount(); s++) {
            if (renderer.materialForSlot(mesh.submesh(s).materialSlot()) == null) {
                missing++;
            }
        }
        return missing;
    }

    private static boolean hangsChildren(ESObject object) {
        for (ESComponent component : object.components()) {
            if (component instanceof IChildSpace) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a renderer marked static draws in a way a merge can: no sorting, no values of its own, no morphs, culled
     * by its mesh's own box and by no distance but its whole tree's (a block is culled by its geometry's box, as a
     * whole).
     */
    private static boolean mergeable(MeshRendererComponent renderer, Mesh mesh) {
        BoundsSettings bounds = renderer.boundsSettings();
        if (!bounds.neverDistanceCull
                && renderer.owner() != null
                && renderer.owner().visibleWithin() > 0f) {
            return false;
        }
        if (mesh.submeshCount() > Long.SIZE
                || renderer.sortMode() == MeshSortMode.DISTANCE
                || renderer.hasMaterialParameterValues()
                || renderer.getOverlayMaterialMaxDrawDistance() > 0f
                || renderer.firstPersonRender() == FirstPersonRender.LAYER
                || bounds.useCustomBounds
                || bounds.boundsScale != 1f
                || bounds.cullsByDistance()) {
            return false;
        }
        for (int s = 0; s < mesh.submeshCount(); s++) {
            if (mesh.submesh(s).morphTargetCount() > 0) {
                return false;
            }
        }
        return true;
    }

    private static StaticBatchKey keyOf(MeshRendererComponent renderer, Material material, List<Material> overlays) {
        return StaticBatchKey.of(
                material,
                overlays,
                renderer.castsShadow(),
                renderer.lightSampling(),
                renderer.customPrimitiveDataForDraw(),
                renderer.thirdPersonRender(),
                renderer.firstPersonRender(),
                renderer.boundsSettings());
    }

    // ---- taking the merge on

    private void install() {
        StaticBatchBuild.Result made = build == null ? null : build.made();
        if (made == null) {
            if (build != null && build.result.isCompletedExceptionally()) {
                EntityStudio.LOGGER.warn(
                        "[studio] static batching: merging the static parts of {} failed; they are drawn on their own",
                        tree,
                        build.result.exceptionNow());
            }
            letGoOfBuild();
            forgetParts();
            state = State.FAILED;
            return;
        }
        if (made.blocks().isEmpty()) {
            letGoOfBuild();
            forgetParts();
            state = State.EMPTY;
            return;
        }
        blocks = made.blocks().toArray(new StaticBatchCombine.Block[0]);
        proxies = new StaticBatchRenderer[blocks.length];
        shown = new Mesh[blocks.length];
        blockDirty = new boolean[blocks.length];
        blockOf = new int[partCount];
        Arrays.fill(blockOf, -1);
        dropped = new boolean[partCount];
        included = new boolean[partCount];
        toggleWindow = new long[partCount];
        toggles = new byte[partCount];
        objectShown = new boolean[objects.length];
        objectMoved = new boolean[objects.length];
        for (int b = 0; b < blocks.length; b++) {
            proxies[b] = new StaticBatchRenderer(made.keys()[blocks[b].key()]);
            blockDirty[b] = true;
            for (int part : blocks[b].parts()) {
                blockOf[part] = b;
            }
        }
        anyBlockDirty = true;
        // whatever changed while it was being merged
        for (int p = 0; p < partCount; p++) {
            if (blockOf[p] >= 0 && !drawsAsRead(p)) {
                drop(p, renderers[p].isStaticBatching() ? Reason.CHANGED : Reason.UNMARKED);
            }
        }
        checkPaths();
        mask();
        state = State.LIVE;
        checkedTape = NOT_CHECKED;
        reindex();
        tellLog();
    }

    private void mask() {
        for (Map.Entry<MeshRendererBase, int[]> entry : partsOf.entrySet()) {
            MeshRendererBase renderer = entry.getKey();
            if (!ours(renderer)) {
                continue;
            }
            long sections = 0;
            for (int part : entry.getValue()) {
                if (blockOf[part] >= 0 && !dropped[part]) {
                    sections |= 1L << sectionOf[part];
                }
            }
            Mesh mesh = renderer.mesh();
            int count = mesh == null ? 0 : mesh.submeshCount();
            long all = count >= Long.SIZE ? -1L : (1L << count) - 1;
            renderer.setStaticBatchedSections(sections, sections != 0 && sections == all, tree);
        }
        masked = true;
        StaticBatches.masksChanged();
    }

    /** Whether a renderer is still this batch's to mark: another tree's batch has not read it since it moved there. */
    private boolean ours(MeshRendererBase renderer) {
        return renderer.drawStateListener() == this;
    }

    // ---- every frame

    private void keepUp(int now) {
        takeChanged();
        RenderBounds.StillTree still = RenderBounds.stillThisFrame(tree);
        if (still == null || still.tapeVersion != checkedTape) {
            checkPaths();
            checkedTape = still == null ? NOT_CHECKED : still.tapeVersion;
        }
        lookAgainAtUnresolved(now);
        // all of them at once when an object was given another distance to be seen from, which no renderer is told of
        int rolled = distances == root.visibleDistanceEpoch() ? Math.min(ROLL_PARTS, partCount) : partCount;
        distances = root.visibleDistanceEpoch();
        for (int i = 0; i < rolled; i++) {
            int p = rollAt;
            rollAt = (rollAt + 1) % partCount;
            if (blockOf[p] >= 0 && !dropped[p] && !drawsAsRead(p)) {
                drop(p, renderers[p].isStaticBatching() ? Reason.CHANGED : Reason.UNMARKED);
            }
        }
        reindex();
        tellLog();
    }

    /** What renderers said changed: a renderer newly marked static reads the tree again, the rest are checked. */
    private void takeChanged() {
        if (changed.isEmpty()) {
            return;
        }
        for (Iterator<MeshRendererBase> it = changed.iterator(); it.hasNext(); ) {
            MeshRendererBase renderer = it.next();
            it.remove();
            if (renderer instanceof MeshRendererComponent mesh
                    && mesh.isStaticBatching()
                    && !markedWhenRead.contains(renderer)
                    && mesh.owner() != null
                    && mesh.owner().tree() == tree) {
                rebuildWanted = true;
                continue;
            }
            int[] parts = state == State.LIVE ? partsOf.get(renderer) : null;
            if (parts == null) {
                continue;
            }
            for (int p : parts) {
                if (blockOf[p] < 0 || dropped[p]) {
                    continue;
                }
                MeshRendererComponent own = renderers[p];
                if (!own.isStaticBatching()) {
                    drop(p, Reason.UNMARKED);
                } else if (!drawsAsRead(p)) {
                    drop(p, Reason.CHANGED);
                } else {
                    show(p, objectShown[objectOf[p]] && own.isEnabled() && own.isSectionShown(sectionOf[p]));
                }
            }
        }
    }

    /**
     * Every object a part hangs from, against what was read: switched on and visible, all the way up, and standing
     * where it stood relative to the root, not since put on a joint or attached elsewhere. The root itself may stand
     * anywhere.
     */
    private void checkPaths() {
        for (int i = 0; i < objects.length; i++) {
            ESObject object = objects[i];
            int parent = parents[i];
            objectShown[i] = object.isEnabled() && object.isVisible() && (parent < 0 || objectShown[parent]);
            objectMoved[i] = parent >= 0
                    && (objectMoved[parent]
                            || !standsAsRead(object, i)
                            || object.transform().isBoundToJoint()
                            || !object.attachedMount().isEmpty());
        }
        for (int p = 0; p < partCount; p++) {
            if (blockOf[p] < 0 || dropped[p]) {
                continue;
            }
            if (objectMoved[objectOf[p]]) {
                drop(p, Reason.MOVED);
                continue;
            }
            MeshRendererComponent renderer = renderers[p];
            show(p, objectShown[objectOf[p]] && renderer.isEnabled() && renderer.isSectionShown(sectionOf[p]));
        }
    }

    private boolean standsAsRead(ESObject object, int i) {
        ESTransform transform = object.transform();
        Vector3f p = transform.localPosition(), s = transform.localScale();
        Quaternionf r = transform.localRotation();
        int at = i * 10;
        return p.x == trs[at]
                && p.y == trs[at + 1]
                && p.z == trs[at + 2]
                && r.x == trs[at + 3]
                && r.y == trs[at + 4]
                && r.z == trs[at + 5]
                && r.w == trs[at + 6]
                && s.x == trs[at + 7]
                && s.y == trs[at + 8]
                && s.z == trs[at + 9];
    }

    /** Whether a part's renderer, still marked static, still draws it as it did when it was read. */
    private boolean drawsAsRead(int p) {
        MeshRendererComponent renderer = renderers[p];
        Mesh mesh = meshes[p];
        if (!renderer.isStaticBatching()
                || renderer.mesh() != mesh
                || renderer.owner() != objects[objectOf[p]]
                || !mergeable(renderer, mesh)) {
            return false;
        }
        StaticBatchKey key = keys[p];
        int slot = mesh.submesh(sectionOf[p]).materialSlot();
        if (renderer.materialForSlot(slot) != key.material()
                || !sameOverlays(renderer.overlaysForSlot(slot), key.overlays())
                || renderer.castsShadow() != key.castShadow()
                || renderer.lightSampling() != key.sampling()
                || renderer.thirdPersonRender() != key.thirdPerson()
                || renderer.firstPersonRender() != key.firstPerson()
                || !Arrays.equals(renderer.customPrimitiveDataForDraw(), key.customData())) {
            return false;
        }
        BoundsSettings bounds = renderer.boundsSettings();
        return bounds.neverCulled == key.neverCulled() && bounds.neverDistanceCull == key.neverDistanceCull();
    }

    private static boolean sameOverlays(List<Material> now, List<Material> read) {
        if (now.size() != read.size()) {
            return false;
        }
        for (int i = 0; i < now.size(); i++) {
            if (now.get(i) != read.get(i)) {
                return false;
            }
        }
        return true;
    }

    private void show(int p, boolean on) {
        if (included[p] == on) {
            return;
        }
        included[p] = on;
        blockDirty[blockOf[p]] = true;
        anyBlockDirty = true;
        if (state == State.LIVE && toggledTooOften(p)) {
            drop(p, Reason.TOGGLED);
        }
    }

    private boolean toggledTooOften(int p) {
        long now = System.nanoTime();
        if (now - toggleWindow[p] > TOGGLE_WINDOW_NANOS) {
            toggleWindow[p] = now;
            toggles[p] = 0;
        }
        return ++toggles[p] > MAX_TOGGLES;
    }

    /** The part is drawn by its renderer from now on, for as long as this batch is. */
    private void drop(int p, Reason reason) {
        if (dropped[p]) {
            return;
        }
        dropped[p] = true;
        if (included[p]) {
            included[p] = false;
            blockDirty[blockOf[p]] = true;
            anyBlockDirty = true;
        }
        MeshRendererComponent renderer = renderers[p];
        if (masked && ours(renderer)) {
            renderer.setStaticBatchedSections(renderer.staticBatchedSections() & ~(1L << sectionOf[p]), false, tree);
            StaticBatches.masksChanged();
        }
        if (reason == Reason.UNMARKED) {
            // marked again, it is read again with the tree
            markedWhenRead.remove(renderer);
        }
        int r = reason.ordinal();
        if (droppedNow[r]++ == 0) {
            firstDropped[r] = p;
        }
    }

    /** Each block whose parts drawn changed gets its triangles of only those. */
    private void reindex() {
        if (!anyBlockDirty) {
            return;
        }
        anyBlockDirty = false;
        for (int b = 0; b < blocks.length; b++) {
            if (!blockDirty[b]) {
                continue;
            }
            blockDirty[b] = false;
            StaticBatchCombine.Block block = blocks[b];
            boolean[] drawn = new boolean[block.parts().length];
            for (int k = 0; k < drawn.length; k++) {
                drawn[k] = included[block.parts()[k]];
            }
            Mesh mesh = StaticBatchCombine.only(block, drawn);
            if (mesh != shown[b]) {
                retire(shown[b], block);
                shown[b] = mesh;
                proxies[b].setMesh(mesh);
            }
        }
    }

    private static void retire(@Nullable Mesh mesh, StaticBatchCombine.Block block) {
        if (mesh != null && mesh != block.mesh()) {
            StaticBatches.retire(mesh);
        }
    }

    private void tellLog() {
        for (Reason reason : Reason.values()) {
            int count = droppedNow[reason.ordinal()];
            if (count == 0) {
                continue;
            }
            droppedNow[reason.ordinal()] = 0;
            if (reason.said != null && !told[reason.ordinal()]) {
                told[reason.ordinal()] = true;
                EntityStudio.LOGGER.warn(
                        "[studio] static batching: {} static part(s) of {} {} and are drawn on their own from now on"
                                + " (the first: '{}')",
                        count,
                        tree,
                        reason.said,
                        pathOf(objects[objectOf[firstDropped[reason.ordinal()]]]));
            }
        }
    }

    private String pathOf(ESObject object) {
        StringBuilder path = new StringBuilder(object.name());
        for (ESObject at = object.parent(); at != null && at != root; at = at.parent()) {
            path.insert(0, at.name() + "/");
        }
        return path.toString();
    }

    /** Reads the tree again once a renderer that had no mesh, or a section with no material, has one. */
    private void lookAgainAtUnresolved(int now) {
        if (unresolved.isEmpty() || now - retryAt < 0) {
            return;
        }
        retryAt = now + UNRESOLVED_RETRY_FRAMES;
        for (Unresolved u : unresolved) {
            Mesh mesh = u.renderer().mesh();
            if (mesh != null && (mesh != u.mesh() || missingMaterials(u.renderer(), mesh) < u.missing())) {
                rebuildWanted = true;
                return;
            }
        }
    }

    // ---- letting go

    /** Draws every part by its renderer again and lets go of the merge: the batch is read afresh, or let go of. */
    void release() {
        if (masked) {
            for (MeshRendererBase renderer : partsOf.keySet()) {
                if (ours(renderer)) {
                    renderer.setStaticBatchedSections(0, false, null);
                }
            }
            masked = false;
            StaticBatches.masksChanged();
        }
        for (MeshRendererComponent renderer : watched) {
            if (renderer.drawStateListener() == this) {
                renderer.setDrawStateListener(null);
            }
        }
        for (int b = 0; b < shown.length; b++) {
            retire(shown[b], blocks[b]);
        }
        letGoOfBuild();
        forgetParts();
        watched = NO_RENDERERS;
        markedWhenRead = Collections.emptySet();
        unresolved = List.of();
        changed.clear();
        Arrays.fill(droppedNow, 0);
        Arrays.fill(told, false);
        checkedTape = NOT_CHECKED;
        rollAt = 0;
        state = State.SETTLING;
    }

    /** Lets go of what was read of the tree's parts and their blocks: none to draw. */
    private void forgetParts() {
        objects = NO_OBJECTS;
        parents = NO_INTS;
        trs = NO_FLOATS;
        partCount = 0;
        renderers = NO_RENDERERS;
        meshes = NO_MESHES;
        objectOf = NO_INTS;
        sectionOf = NO_INTS;
        keys = NO_KEYS;
        partsOf = Map.of();
        autoParts = NO_INTS;
        autoColumns = NO_FLOATS;
        blocks = NO_BLOCKS;
        proxies = NO_PROXIES;
        shown = NO_MESHES;
        blockDirty = NO_BOOLEANS;
        anyBlockDirty = false;
        blockOf = NO_INTS;
        dropped = NO_BOOLEANS;
        included = NO_BOOLEANS;
        toggleWindow = NO_LONGS;
        toggles = NO_BYTES;
        objectShown = NO_BOOLEANS;
        objectMoved = NO_BOOLEANS;
    }

    private void letGoOfBuild() {
        if (build != null) {
            if (--build.users == 0) {
                build.unusedSince = Util.getMillis();
            }
            build = null;
        }
    }

    // ---- what a scenario reads

    StaticBatches.Stats stats() {
        int merged = 0, droppedCount = 0, drawn = 0, ownMeshes = 0;
        for (int p = 0; p < partCount && blockOf.length == partCount; p++) {
            if (blockOf[p] >= 0) {
                if (dropped[p]) {
                    droppedCount++;
                } else {
                    merged++;
                }
            }
        }
        for (int b = 0; b < shown.length; b++) {
            if (shown[b] != null) {
                drawn++;
                if (shown[b] != blocks[b].mesh()) {
                    ownMeshes++;
                }
            }
        }
        return new StaticBatches.Stats(
                state.name(),
                partCount,
                merged,
                droppedCount,
                blocks.length,
                drawn,
                ownMeshes,
                build == null ? 0 : build.users);
    }

    /** The blocks' meshes, for a scenario: which of them two trees share. */
    List<Mesh> blockMeshes() {
        List<Mesh> out = new ArrayList<>(blocks.length);
        for (StaticBatchCombine.Block block : blocks) {
            out.add(block.mesh());
        }
        return out;
    }

    /** Video memory of the meshes this tree draws its blocks with that are its own: those without hidden parts. */
    long ownGpuBytes() {
        long bytes = 0;
        for (int b = 0; b < shown.length; b++) {
            if (shown[b] != null && shown[b] != blocks[b].mesh()) {
                MeshRenderData data = MeshRenderCache.peek(shown[b]);
                bytes += data == null ? 0 : data.gpuBytes();
            }
        }
        return bytes;
    }
}
