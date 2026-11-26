package com.lowdragmc.entitystudio.runtime.prefab;

import com.lowdragmc.entitystudio.core.cloth.ClothAsset;
import com.lowdragmc.entitystudio.core.cloth.ClothBones;
import com.lowdragmc.entitystudio.core.cloth.ClothBuild;
import com.lowdragmc.entitystudio.core.cloth.ClothRenderMapping;
import com.lowdragmc.entitystudio.core.cloth.ClothSimulation;
import com.lowdragmc.entitystudio.core.mesh.Mesh;
import com.lowdragmc.entitystudio.core.mesh.SubMesh;
import com.lowdragmc.entitystudio.core.physics.PhysicsAsset;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.WarnOnce;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * One renderer's cloth, running (doc 72 §4.2, §4.3): its simulation, stepped as a post-pose stage of the pose source
 * that drives the renderer's bones, and what the last step left for drawing.
 *
 * <p><b>Space.</b> What it leaves is in the tree's root space — the space the renderer's bone matrices and so its
 * skinned vertices are in — particles and their normals both, so a drawn vertex is rebuilt from them exactly as
 * {@link ClothRenderMapping#reconstruct} says, with the mesh's scale in that space ({@link #scale()}), and blended with
 * the skinned one. The GPU and the CPU fallback do the same arithmetic on the same numbers.
 *
 * <p><b>Bones.</b> The matrices the particles are skinned with and the colliders placed by are the ones the renderer
 * skins with: for a bone the source poses, the source's root object times the pose, read on the worker once the pose
 * is final; for any other, its own matrix, read on the render thread before the frame's work leaves it.
 *
 * <p>Built anew when the cloth (or what is painted on it), the mesh or the skeleton changes — off the render thread and
 * shared with every renderer wearing the same ({@link ClothBuilds}); until then its part is drawn as skinned. A cloth
 * made for another mesh, or for this one before it changed, is left off and said once.
 */
public final class ClothInstance implements PoseSourceComponent.PostPoseStage {

    private static final float[] NONE = new float[0];
    private static final Matrix4f IDENTITY = new Matrix4f();

    /**
     * Frames a body has to stay on the other side of its renderer's size threshold before its cloth stops, or starts
     * again: one measured on the bracket's edge would otherwise be put back from rest every other frame.
     */
    static final int SIZE_SETTLE_FRAMES = 20;

    private final SkinnedMeshRendererComponent renderer;

    // ---- what it was built for, by identity; a refused combination too, so it is said once ----
    @Nullable
    private ClothAsset asset;

    private int assetVersion;

    @Nullable
    private Mesh mesh;

    @Nullable
    private Skeleton skeleton;

    /** The build asked for and not yet taken up */
    @Nullable
    private ClothBuilds.Pending pending;

    /** The asset, mesh and rig it is for were refused: said once, left off */
    private boolean refused;

    @Nullable
    private ClothBuild build;

    @Nullable
    private ClothSimulation simulation;
    /** The mesh's joints the cloth's particles hang from */
    private boolean[] usedJoints = new boolean[0];

    private Bones bones = Bones.EMPTY;
    private int appliedChanges = Integer.MIN_VALUE;

    @Nullable
    private PhysicsAsset colliders;

    private boolean collidersChosen;
    private String collidersRef = "";
    private int collidersGeneration;

    // ---- what the last step left, the tree's root space ----
    private float[] positions = NONE;
    private float[] normals = NONE;
    private final float[] bounds = new float[6];
    /** {@link #bounds} hold where this simulation's particles last were: kept while it sleeps */
    private boolean hasBounds;

    private float scale = 1;
    private int version;
    private boolean hasResult;
    private float blendWeight = 1;
    private boolean prepared;
    /** Not simulated last frame (beyond its size bracket, switched off, still being built): starts again from rest */
    private boolean asleep;
    /** Past its renderer's size threshold, as settled; and for how many frames the measurement has said otherwise */
    private boolean beyondSize;

    private boolean sizeSettled;
    private int crossing;

    /** The source that prepared it last: the one whose stopping takes it off */
    @Nullable
    private PoseSourceComponent preparedBy;

    private final Matrix4f rigWorld = new Matrix4f();
    private final Matrix4f rigLocal = new Matrix4f();
    private final Vector3f point = new Vector3f();
    private final float[] rebuilt = new float[6];

    ClothInstance(SkinnedMeshRendererComponent renderer) {
        this.renderer = renderer;
    }

    // =====================================================================================================
    // The render thread's half
    // =====================================================================================================

    @Override
    public boolean prepare(PoseSourceComponent source, PostPoseFrame frame) {
        if (!drivenBy(source)) {
            return false; // another source's, or none's: what that one prepared stands
        }
        prepared = false;
        preparedBy = source;
        ClothInteractor controls = renderer.clothInteractor();
        readBack(controls);
        if (controls.recreations() != appliedRecreations) {
            // made again from rest on a simulation of its own, what the interactor holds applied to it afresh
            appliedRecreations = controls.recreations();
            if (simulation != null) {
                simulation = null;
                hasResult = false;
                hasBounds = false;
                version++;
            }
        }
        // what it is worn as before anything stops it: a cloth held still, too small on screen or not built yet still
        // says which part of the mesh is only its stand-in, for the drawing to leave out
        follow(source);
        // the size before the build: a body too small on screen to simulate its cloth does not ask for one to be built
        if (!renderer.isActive()
                || renderer.disableClothSimulation()
                || beyondSize(frame)
                || !ensureBuilt()
                || undrawn(frame.resumed)) {
            sleep();
            return false;
        }
        ClothSimulation running = simulation;
        if (controls.configRefreshes() != appliedConfigRefreshes) {
            appliedConfigRefreshes = controls.configRefreshes();
            running.refreshConfig(asset.config);
            appliedChanges = Integer.MIN_VALUE; // and what is set on top, again
        }
        if (controls.physicsRefreshes() != appliedPhysicsRefreshes) {
            appliedPhysicsRefreshes = controls.physicsRefreshes();
            collidersChosen = false;
            colliders = null;
            renderer.clothCollisionSources().refresh();
        }
        if (controls.changes() != appliedChanges) {
            controls.applyTo(running);
            appliedChanges = controls.changes();
        }
        if (controls.blendWeight() != blendWeight) {
            blendWeight = controls.blendWeight();
            version++;
        }
        // as the body's own simulations: out of sight, or out of its bracket, it starts again from rest (doc 72 §4.9)
        if (asleep || frame.resumed) {
            running.teleportAndReset();
            asleep = false;
        } else if (frame.teleported) {
            // after the jump check, as Unreal merges a teleported component's move: a long one still resets it
            running.movedByTeleport();
        }
        chooseColliders(source);
        Bones rig = bones;
        if (!rig.laidOutFor(renderer.boneObjects(), source.poseSkeleton())) {
            rig = bones = Bones.layOut(mesh, renderer.boneObjects(), source.poseSkeleton());
        }
        rig.capture(source);
        // the wind where the renderer's own object is, as Unreal's cloth asks at its component's origin: a cape on an
        // object of its own up a tall body is blown where it hangs, not at the feet
        ESObject at = renderer.owner();
        if (at == null) {
            wind.zero();
        } else {
            Matrix4fc place = at.transform().localToWorld();
            frame.windAt(place.m30(), place.m31(), place.m32(), wind);
        }
        running.prepare(
                frame.deltaSeconds, frame.treeToSim, frame.originX, frame.originY, frame.originZ, frame.gravity, wind);
        gatherBlocks(running, frame);
        collideWithSources(running, frame);
        prepared = true;
        if (listing && Thread.currentThread() == listingThread) {
            LISTED.add(this);
        }
        return true;
    }

    // ---- what F3+B draws of the cloths: the ones prepared this frame, listed only while it asks ----

    private static volatile boolean listing;

    @Nullable
    private static volatile Thread listingThread;

    private static final List<ClothInstance> LISTED = new ArrayList<>();

    /**
     * Lists every cloth prepared from now on, on the calling thread, for whoever draws them for debugging (F3+B); off,
     * nothing is listed and the list is let go. A cloth is listed once a frame, as it is prepared, so asking costs a
     * cloth one add and not asking costs it nothing. Render thread.
     */
    public static void listPrepared(boolean on) {
        if (on) {
            listingThread = Thread.currentThread();
            listing = true;
        } else {
            listing = false;
            LISTED.clear();
        }
    }

    /** The cloths prepared since {@link #clearPrepared}, while {@link #listPrepared listing}. Render thread; do not change. */
    public static List<ClothInstance> prepared() {
        return LISTED;
    }

    /** Forgets the cloths listed: once they are drawn, and at each frame's start. */
    public static void clearPrepared() {
        LISTED.clear();
    }

    /** The renderer this is the cloth of. */
    public SkinnedMeshRendererComponent renderer() {
        return renderer;
    }

    /** The level the renderer's tree is in; null in an editor. */
    @Nullable
    public Level level() {
        ESObject owner = renderer.owner();
        PrefabInstance tree = owner == null ? null : owner.tree();
        return tree == null ? null : tree.level();
    }

    /**
     * The blocks round where the cloth hung last frame, into its boxes for this frame's step — here, on the render
     * thread, so the worker never reads the level. None when the renderer does not ask for them, or the tree is in no
     * level (an editor's preview).
     */
    private void gatherBlocks(ClothSimulation running, PostPoseFrame frame) {
        running.blocks().clear();
        ClothBlocks.Gatherer gatherer = ClothBlocks.current();
        ESObject owner = renderer.owner();
        PrefabInstance tree = owner == null ? null : owner.tree();
        Level level = tree == null ? null : tree.level();
        if (!renderer.clothCollidesWithBlocks() || gatherer == null || level == null) {
            return;
        }
        if (running.blockReach(frame.deltaSeconds, region)) {
            gatherer.gather(level, region, frame.originX, frame.originY, frame.originZ, running.blocks());
        }
    }

    private final double[] region = new double[6];

    /**
     * Other renderers' shapes the cloth collides with as well ({@link ClothCollisionSources}): where their bones are now,
     * read here on the render thread; handed to the simulation again whenever the shapes there are change.
     */
    private void collideWithSources(ClothSimulation running, PostPoseFrame frame) {
        ClothCollisionSources sources = renderer.clothCollisionSources();
        if (!sources.isEmpty()) {
            ESObject owner = renderer.owner();
            sources.capture(frame, owner == null ? null : owner.tree(), renderer.assets());
        }
        if (sources.version() != appliedSources) {
            appliedSources = sources.version();
            running.setExtraColliders(sources.isEmpty() ? null : sources);
        }
    }

    /** What the interactor reads back of the last frame: the cloth's counts, and its time averaged as Unreal's is. */
    private void readBack(ClothInteractor controls) {
        ClothSimulation last = simulation;
        if (last == null || !hasResult) {
            controls.readBack(null, 0);
            return;
        }
        if (last.framesSimulated() != framesAveraged) {
            framesAveraged = last.framesSimulated();
            float millis = lastStepNanos / 1.0e6f;
            averageMillis = averageMillis == 0 ? millis : averageMillis + (millis - averageMillis) * TIME_DECAY;
        }
        controls.readBack(last, averageMillis);
    }

    /** Unreal's {@code SimulationTimeDecay}: how far each frame moves the average of the time taken toward its own */
    private static final float TIME_DECAY = 0.03f;

    private int framesAveraged;
    private float averageMillis;
    private int appliedRecreations;
    private int appliedConfigRefreshes;
    private int appliedPhysicsRefreshes;
    private int appliedSources = Integer.MIN_VALUE;
    private final Vector3f wind = new Vector3f();

    private void sleep() {
        asleep = true;
        hasResult = false;
    }

    // ---- drawn or not: a cloth whose renderer nothing drew is not simulated (doc 72 §4.9) ----

    /** Whether this process draws the cloths it steps and says so ({@link #noteDrawn}): a client. */
    private static volatile boolean drawsTracked;

    /**
     * Frames running a cloth may go undrawn before it stops, as well as the time its body's pose is kept while nobody
     * looks: one long frame, or one a screen drew without it, does not send it back to rest.
     */
    static final int UNDRAWN_FRAMES = 3;

    private volatile boolean drawnSincePrepare;
    /** When it was last drawn, on the game's clock; {@link #NEVER} for not since it started or came back */
    private volatile long drawnAt = NEVER;

    private static final long NEVER = Long.MIN_VALUE;
    /** Frames prepared since it was last drawn; a cloth starts as one never drawn */
    private int undrawnFrames = UNDRAWN_FRAMES;

    /**
     * From now on a cloth on a client's tree is simulated only while its renderer is drawn: switched on by the client,
     * whose drawing calls {@link #noteDrawn}. Nowhere else does anything draw a cloth, so nothing there waits for it — a
     * server, a test stepping a cloth by hand.
     */
    public static void trackDraws(boolean on) {
        drawsTracked = on;
    }

    /**
     * The drawing drew this cloth's renderer, in the level or an editor's view: a part of it its material made a pass
     * for, or one it left out only because that part is switched off; its object and its perspective let it be drawn,
     * and the bones the cloth hangs from were not collapsed for a view from inside the body. A doll in a screen does not
     * say so: it is posed with the screen's angles. Any thread that draws.
     */
    public void noteDrawn() {
        drawnAt = Util.getNanos();
        drawnSincePrepare = true;
    }

    /**
     * Whether nothing drew the cloth's renderer lately, on a client's tree: its object hidden, its material drawing
     * nothing (a cape under an elytra, a player with no cape), its perspective leaving it out, out of view. Then it is
     * not simulated, and starts again from rest when it is drawn again. Lately is both the last {@link #UNDRAWN_FRAMES}
     * frames and the time a body's pose goes on being updated with nobody looking
     * ({@link ESEntityRuntime#SEEN_WINDOW_NANOS}), so the cloth stops with the pose it hangs from, and a body crossing
     * the screen's edge or glanced away from keeps its cloth's swing. A body back in view after a while
     * ({@code resumed}) waits until it is drawn, as one never drawn does. Called once a prepared frame, as it counts
     * them.
     *
     * @implNote Unreal ticks a skeletal mesh's pose, and so its cloth, off screen too unless its option says to tick it
     *     only while rendered ({@code VisibilityBasedAnimTickOption}); with that option {@code TickClothing} simulates
     *     only while the component was rendered within the last second ({@code bRecentlyRendered},
     *     {@code SkinnedMeshComponent.cpp:1864}) and otherwise forces the next update to teleport and reset
     *     ({@code SkeletalMeshComponentPhysics.cpp:3818-3846}). Ours is that option, by design rather than as a
     *     default: a pose source here is updated only while its body is drawn ({@code WHEN_DRAWN}), so a cloth goes on
     *     no longer than the pose it hangs from, and its renderers are the components.
     */
    private boolean undrawn(boolean resumed) {
        boolean drawn = drawnSincePrepare;
        drawnSincePrepare = false;
        if (!drawsTracked) {
            return false;
        }
        Level level = level();
        if (level != null && !level.isClientSide()) {
            return false; // a server's tree, which nothing draws
        }
        if (resumed) {
            undrawnFrames = UNDRAWN_FRAMES;
            drawnAt = NEVER;
        } else {
            undrawnFrames = drawn ? 0 : Math.min(undrawnFrames + 1, UNDRAWN_FRAMES);
        }
        long last = drawnAt;
        return undrawnFrames >= UNDRAWN_FRAMES
                && (last == NEVER || Util.getNanos() - last >= ESEntityRuntime.SEEN_WINDOW_NANOS);
    }

    /**
     * Whether the body is past its renderer's size threshold (doc 72 §4.10), as settled: the measurement has to say so,
     * or say it is back, for {@link #SIZE_SETTLE_FRAMES} frames running before it counts.
     */
    private boolean beyondSize(PostPoseFrame frame) {
        int threshold = renderer.clothSizeThreshold();
        boolean beyond = threshold >= 0 && frame.sizeBracket > threshold;
        if (!sizeSettled) {
            // the first measurement stands at once: a body that starts out too small never has its cloth built
            sizeSettled = true;
            beyondSize = beyond;
        } else if (beyond == beyondSize) {
            crossing = 0;
        } else if (++crossing >= SIZE_SETTLE_FRAMES) {
            beyondSize = beyond;
            crossing = 0;
        }
        return beyondSize;
    }

    /**
     * The source stopped — switched off, or taken off its tree — and handed its bones back: the body stands in its
     * reference pose, so nothing of the pose the cloth last hung from is drawn, and it starts again from rest when the
     * source runs again, wherever the body is by then.
     */
    @Override
    public void stopped(PoseSourceComponent source) {
        if (source == preparedBy) {
            prepared = false;
            sleep();
        }
    }

    /** The source whose pose moves the renderer's bones: the one its bones are bound to, else its nearest. */
    private boolean drivenBy(PoseSourceComponent source) {
        for (ESObject bone : renderer.boneObjects()) {
            IPoseSource bound = bone == null ? null : bone.transform().jointSource();
            if (bound != null) {
                return bound == source;
            }
        }
        ESObject at = renderer.owner();
        if (at == null) {
            return false;
        }
        // asked again only when the tree's shape changes: the walk up allocates its iterators every frame otherwise
        ESObject root = at.root();
        if (root != nearestRoot || root.structureEpoch() != nearestEpoch) {
            nearestRoot = root;
            nearestEpoch = root.structureEpoch();
            nearest = at.findPoseSource();
        }
        return nearest == source;
    }

    @Nullable
    private ESObject nearestRoot;

    private int nearestEpoch;

    @Nullable
    private IPoseSource nearest;

    /**
     * Takes up what the renderer wears now — the cloth, the mesh, the rig — dropping what was built for anything else; a
     * cloth made for another mesh is refused here, before it is asked to be built.
     */
    private void follow(PoseSourceComponent source) {
        ClothAsset wanted = renderer.resolvedCloth();
        Mesh on = renderer.mesh();
        Skeleton rig = source.poseSkeleton();
        int wantedVersion = wanted == null ? 0 : wanted.version();
        if (wanted == asset && wantedVersion == assetVersion && on == mesh && rig == skeleton) {
            return;
        }
        asset = wanted;
        assetVersion = wantedVersion;
        mesh = on;
        skeleton = rig;
        build = null;
        simulation = null;
        pending = null;
        refused = false;
        bones = Bones.EMPTY;
        hasResult = false;
        hasBounds = false;
        if (wanted == null || on == null) {
            return;
        }
        Mesh named = renderer.assets().get(ESAssetKinds.MESH, wanted.mesh);
        if (named != on && !wanted.mesh.equals(renderer.meshName())) {
            refuse("it was made for the mesh '" + wanted.mesh + "'");
        }
    }

    /**
     * Whether the cloth is built for what the renderer wears now ({@link #follow}): asks for the build the first time it
     * is wanted, and starts a simulation on it once it is done.
     */
    private boolean ensureBuilt() {
        if (asset == null || mesh == null || refused) {
            return false;
        }
        if (simulation != null) {
            return true;
        }
        if (build == null && pending == null) {
            pending = ClothBuilds.request(asset, mesh, skeleton);
        }
        ClothBuilds.Pending asked = pending;
        if (asked != null) {
            if (!asked.done()) {
                return false;
            }
            pending = null;
            if (asked.dropped()) {
                // let go of as it finished (a world left, a mesh imported over): asked for again, as it is now
                pending = ClothBuilds.request(asset, mesh, skeleton);
                return false;
            }
            if (asked.build() == null) {
                refuse(asked.refusal());
                return false;
            }
            build = asked.build();
        }
        // built, and made only while the renderer allows it: a cloth already running goes on until it is made again
        if (build == null || !renderer.allowClothActors()) {
            return false;
        }
        start(build);
        return true;
    }

    private void refuse(@Nullable String why) {
        refused = true;
        WarnOnce.warn(
                "cloth:" + renderer.clothRef() + "@" + renderer.meshName(),
                "the cloth '{}' is left off the mesh '{}': {}",
                renderer.clothRef(),
                renderer.meshName(),
                why);
    }

    private void start(ClothBuild built) {
        build = built;
        simulation = new ClothSimulation(built);
        hasBounds = false;
        int particles = built.particleCount();
        positions = new float[3 * particles];
        normals = new float[3 * particles];
        usedJoints = usedJoints(
                built.mesh().submesh(built.asset().simSubmeshIndex()),
                built.mesh().skinJointCount());
        appliedChanges = Integer.MIN_VALUE;
        appliedSources = Integer.MIN_VALUE;
        collidersChosen = false;
        framesAveraged = 0;
        averageMillis = 0;
        version++;
    }

    private static boolean[] usedJoints(SubMesh sim, int jointCount) {
        boolean[] used = new boolean[jointCount];
        byte[] joints = sim.joints();
        float[] weights = sim.weights();
        for (int i = 0; joints != null && i < joints.length; i++) {
            int joint = joints[i] & 0xFF;
            if (weights[i] > 0 && joint < jointCount) {
                used[joint] = true;
            }
        }
        return used;
    }

    /**
     * The cloth's own physics asset, else its source's; looked up when the reference or the library changes, and handed
     * over only when the asset does, as that allocates.
     */
    private void chooseColliders(PoseSourceComponent source) {
        String ref = asset.physicsAsset.isEmpty() ? source.physicsAssetRef().ref() : asset.physicsAsset;
        int generation = ESAssets.reloadGeneration();
        if (collidersChosen && ref.equals(collidersRef) && generation == collidersGeneration) {
            return;
        }
        boolean first = !collidersChosen;
        collidersChosen = true;
        collidersRef = ref;
        collidersGeneration = generation;
        PhysicsAsset chosen = ref.isEmpty() ? null : renderer.assets().get(ESAssetKinds.PHYSICS_ASSET, ref);
        if (first || chosen != colliders) {
            simulation.setPhysicsAsset(chosen);
            colliders = chosen;
        }
    }

    // =====================================================================================================
    // The worker's half
    // =====================================================================================================

    @Override
    public void apply(PoseSourceComponent source) {
        if (!prepared) {
            return;
        }
        prepared = false;
        long began = System.nanoTime();
        ClothSimulation running = simulation;
        Bones rig = bones;
        ModelPose pose = source.modelPose();
        if (rig.usesPose && pose != null) {
            // The source's own object as this worker left it (root motion moves it), under the space its parent hung
            // it in when the render thread looked: only the object's own numbers are read here. Asking it for its
            // matrix would climb its ancestors, maybe another source's live pose, and write their scratch.
            ESObject root = source.poseRoot();
            if (root == null) {
                rigWorld.identity();
            } else if (rig.rootWhole) {
                rigWorld.set(rig.rootParent);
            } else {
                ESTransform own = root.transform();
                rigLocal.translationRotateScale(own.localPosition(), own.localRotation(), own.localScale());
                rig.rootParent.mul(rigLocal, rigWorld);
            }
        }
        rig.fill(pose, rigWorld);
        running.simulate(rig);
        if (running.framesSimulated() == 0) {
            hasResult = false;
            lastStepNanos = System.nanoTime() - began;
            return;
        }
        intoTreeSpace(running);
        hasResult = true;
        lastStepNanos = System.nanoTime() - began;
    }

    private volatile long lastStepNanos;

    /** How long the last step took, the simulation and the copy out both: what the cloth editor's status bar shows. */
    public long lastStepNanos() {
        return lastStepNanos;
    }

    private void intoTreeSpace(ClothSimulation running) {
        Matrix4fc back = running.simToModel();
        float[] x = running.positions();
        float[] n = running.normals();
        boolean moved = !hasResult;
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < x.length; i += 3) {
            back.transformPosition(x[i], x[i + 1], x[i + 2], point);
            moved |= point.x != positions[i] || point.y != positions[i + 1] || point.z != positions[i + 2];
            positions[i] = point.x;
            positions[i + 1] = point.y;
            positions[i + 2] = point.z;
            minX = Math.min(minX, point.x);
            minY = Math.min(minY, point.y);
            minZ = Math.min(minZ, point.z);
            maxX = Math.max(maxX, point.x);
            maxY = Math.max(maxY, point.y);
            maxZ = Math.max(maxZ, point.z);
            back.transformDirection(n[i], n[i + 1], n[i + 2], point);
            float length = point.length();
            if (length > 1.0e-8f) {
                point.div(length);
            } else {
                point.set(0, 0, 1);
            }
            normals[i] = point.x;
            normals[i + 1] = point.y;
            normals[i + 2] = point.z;
        }
        bounds[0] = minX;
        bounds[1] = minY;
        bounds[2] = minZ;
        bounds[3] = maxX;
        bounds[4] = maxY;
        bounds[5] = maxZ;
        hasBounds = true;
        // the drawn surface's offsets from the simulated one are baked in mesh units: rebuilt by the scale the solver
        // kept its own lengths by, so the two are one size
        float meshUnit = running.skinScale();
        moved |= meshUnit != scale;
        scale = meshUnit;
        if (moved) {
            version++;
        }
    }

    // =====================================================================================================
    // What the drawing reads, on the render thread after the workers have joined
    // =====================================================================================================

    /** Whether the last step left something to draw. False draws the cloth's part of the mesh as skinned. */
    public boolean hasResult() {
        return hasResult && build != null;
    }

    /**
     * Whether what the last step left can be drawn on {@code drawn}: the mesh it was built on, its cloth's part as many
     * vertices as the build follows. A frame drawn between the renderer's mesh changing and the cloth's next step is
     * drawn without it, rather than writing the old mesh's count of vertices from the new one's section.
     */
    public boolean drawsOn(Mesh drawn) {
        ClothBuild built = build;
        if (!hasResult || built == null || built.mesh() != drawn) {
            return false;
        }
        int section = built.asset().renderSubmesh;
        return section < drawn.submeshCount()
                && drawn.submesh(section).vertexCount() == built.renderMapping().vertexCount();
    }

    /**
     * The submesh that is only simulated, never drawn, on {@code drawn}: a stand-in driving the drawn part, when the
     * cloth says so ({@link ClothAsset#hideSimMesh}); -1 for none. Whether it runs or not — held still, too small on
     * screen, its build on its way; not once refused.
     */
    public int hiddenSubmesh(Mesh drawn) {
        ClothAsset wearing = asset;
        if (wearing == null || refused || mesh != drawn) {
            return -1;
        }
        return standIn(wearing, drawn);
    }

    /** Whether it has taken up what its renderer wears: once a pose source driving it has prepared a frame. */
    boolean follows() {
        return asset != null;
    }

    /** {@code cloth}'s stand-in on {@code drawn}, left out of the drawing; -1 for none. */
    static int standIn(ClothAsset cloth, Mesh drawn) {
        int sim = cloth.simSubmeshIndex();
        return cloth.hideSimMesh && sim != cloth.renderSubmesh && sim < drawn.submeshCount() ? sim : -1;
    }

    /** Bumped when what is drawn changes: the particles moved, or the blend weight did. */
    public int version() {
        return version;
    }

    /** The submesh the cloth is drawn on: its build's. */
    public int renderSubmesh() {
        ClothBuild built = build;
        return built == null ? -1 : built.asset().renderSubmesh;
    }

    @Nullable
    public ClothBuild build() {
        return build;
    }

    @Nullable
    public ClothSimulation simulation() {
        return simulation;
    }

    /** The particles, the tree's root space. Do not write. */
    public float[] positions() {
        return positions;
    }

    /** Their unit normals, the same space. */
    public float[] normals() {
        return normals;
    }

    /** {@code [minX, minY, minZ, maxX, maxY, maxZ]} of the particles, the tree's root space. */
    public float[] bounds() {
        return bounds;
    }

    /**
     * Whether {@link #bounds} say where the particles last were: from the first step until the cloth is built or made
     * again, through the frames it sleeps. A cloth out of view sleeps, and is woken by being drawn: the box it is culled
     * by keeps the place it last hung, or a banner that streamed out past its body, looked at only where it streamed,
     * would never be drawn to wake.
     */
    public boolean hasBounds() {
        return hasBounds && build != null;
    }

    /** A mesh unit in the tree's space: what the drawn surface's baked offsets are scaled by. */
    public float scale() {
        return scale;
    }

    /** How far the drawn mesh goes from skinned toward the cloth. */
    public float blendWeight() {
        return blendWeight;
    }

    /**
     * The CPU's half of the drawing, as {@code es_cloth.comp} does it: each drawn vertex of the cloth's submesh rebuilt
     * from the particles and blended into its skinned position and normal, in place.
     *
     * @param skinnedPositions the submesh skinned into the tree's space, xyz a vertex
     */
    public void blend(float[] skinnedPositions, float[] skinnedNormals) {
        ClothRenderMapping mapping = build.renderMapping();
        if (skinnedPositions.length < 3 * mapping.vertexCount() || skinnedNormals.length < 3 * mapping.vertexCount()) {
            return; // skinned from another mesh than the one it was built on: see drawsOn
        }
        float weight = blendWeight;
        for (int v = 0; v < mapping.vertexCount(); v++) {
            float alpha = weight * mapping.reconstruct(positions, normals, scale, v, rebuilt);
            if (!(alpha > 0f)) {
                continue;
            }
            int p = 3 * v;
            float keep = 1 - alpha;
            skinnedPositions[p] = skinnedPositions[p] * keep + rebuilt[0] * alpha;
            skinnedPositions[p + 1] = skinnedPositions[p + 1] * keep + rebuilt[1] * alpha;
            skinnedPositions[p + 2] = skinnedPositions[p + 2] * keep + rebuilt[2] * alpha;
            float nx = skinnedNormals[p] * keep + rebuilt[3] * alpha;
            float ny = skinnedNormals[p + 1] * keep + rebuilt[4] * alpha;
            float nz = skinnedNormals[p + 2] * keep + rebuilt[5] * alpha;
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (length > 1.0e-8f) {
                skinnedNormals[p] = nx / length;
                skinnedNormals[p + 1] = ny / length;
                skinnedNormals[p + 2] = nz / length;
            }
        }
    }

    /**
     * Whether drawing from inside the body collapses a bone this cloth hangs from ({@code hiddenInFirstPerson}): its part
     * is drawn skinned there, collapsed with the rest, rather than as a cloth hanging in front of the camera.
     */
    public boolean collapsedInFirstPerson() {
        List<ESObjectRef> hidden = renderer.hiddenInFirstPerson();
        ESObject owner = renderer.owner();
        if (hidden.isEmpty() || owner == null) {
            return false;
        }
        ESObject root = owner.root();
        ESObject[] objects = renderer.boneObjects();
        for (int j = 0; j < usedJoints.length && j < objects.length; j++) {
            if (!usedJoints[j]) {
                continue;
            }
            for (ESObject at = objects[j]; at != null; at = at.parent()) {
                for (int k = 0; k < hidden.size(); k++) {
                    ESObjectRef ref = hidden.get(k);
                    if (ref != null && ref.resolve(root) == at) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // =====================================================================================================

    /**
     * The rig as the cloth reads it: the mesh's joints first, as the renderer skins them, then the pose's other joints
     * (a physics asset's bodies may sit on bones the mesh is not weighted to). Laid out once for a mesh, a rig and the
     * renderer's bone objects; a new layout is a new object, which the simulation binds to again.
     */
    private static final class Bones implements ClothBones {

        static final Bones EMPTY = new Bones(new String[0], new ESObject[0], null, 0);

        final String[] names;
        final Matrix4f[] matrices;
        final ESObject[] objects;

        @Nullable
        final Skeleton skeleton;

        final int meshJoints;
        /** Each entry's joint in the pose, or -1 for one read off its object on the render thread */
        final int[] poseJoint;
        /** What each entry is while the pose has none, or for one no pose drives: read on the render thread */
        final Matrix4f[] fallback;
        /** The rig's joints at rest, for the entries the mesh has no object for */
        @Nullable
        final ModelPose rest;

        boolean usesPose;
        /**
         * Where the source's object hangs, read on the render thread: its parent's space, or — for an object some
         * other pose drives — its whole matrix ({@link #rootWhole})
         */
        final Matrix4f rootParent = new Matrix4f();

        boolean rootWhole;

        private Bones(String[] names, ESObject[] objects, @Nullable Skeleton skeleton, int meshJoints) {
            this.names = names;
            this.objects = objects;
            this.skeleton = skeleton;
            this.meshJoints = meshJoints;
            matrices = new Matrix4f[names.length];
            fallback = new Matrix4f[names.length];
            poseJoint = new int[names.length];
            for (int i = 0; i < names.length; i++) {
                matrices[i] = new Matrix4f();
                fallback[i] = new Matrix4f();
                poseJoint[i] = i < meshJoints || skeleton == null ? -1 : skeleton.indexOf(names[i]);
            }
            if (skeleton != null && names.length > meshJoints) {
                LocalPose bind = new LocalPose(skeleton.jointCount());
                skeleton.copyBindPoseTo(bind);
                rest = new ModelPose(skeleton.jointCount());
                rest.computeFrom(skeleton, bind);
            } else {
                rest = null;
            }
        }

        static Bones layOut(Mesh mesh, ESObject[] objects, @Nullable Skeleton skeleton) {
            List<String> names = new ArrayList<>();
            int meshJoints = Math.min(mesh.skinJointCount(), objects.length);
            for (int i = 0; i < meshJoints; i++) {
                names.add(mesh.skinJointName(i));
            }
            for (int j = 0; skeleton != null && j < skeleton.jointCount(); j++) {
                if (!names.contains(skeleton.joint(j).name())) {
                    names.add(skeleton.joint(j).name());
                }
            }
            return new Bones(names.toArray(new String[0]), objects, skeleton, meshJoints);
        }

        boolean laidOutFor(ESObject[] objects, @Nullable Skeleton skeleton) {
            return this != EMPTY && this.objects == objects && this.skeleton == skeleton;
        }

        /** Render thread: which entries the source poses, what the others are now, and where the source's object hangs. */
        void capture(PoseSourceComponent source) {
            ESObject poseRoot = source.poseRoot();
            rootWhole = poseRoot != null && poseRoot.transform().isBoundToJoint();
            if (poseRoot == null) {
                rootParent.identity();
            } else if (rootWhole) {
                rootParent.set(poseRoot.transform().localToWorld());
            } else {
                poseRoot.transform().parentSpace(rootParent);
            }
            boolean any = false;
            for (int i = 0; i < meshJoints; i++) {
                ESObject bone = objects[i];
                if (bone == null) {
                    poseJoint[i] = -1;
                    fallback[i].identity(); // as the renderer: an unbound joint does not deform
                } else if (bone.transform().jointSource() == source
                        && bone.transform().jointIndex() >= 0) {
                    poseJoint[i] = bone.transform().jointIndex();
                    // what the bone is while its pose has none: its own place under its parent
                    bone.transform()
                            .parentSpace(fallback[i])
                            .mul(bone.transform().localMatrix());
                    any = true;
                } else {
                    poseJoint[i] = -1;
                    fallback[i].set(bone.transform().localToWorld());
                }
            }
            if (names.length > meshJoints) {
                ESObject root = source.poseRoot();
                Matrix4fc rig = root == null ? IDENTITY : root.transform().localToWorld();
                for (int i = meshJoints; i < names.length; i++) {
                    int joint = poseJoint[i];
                    if (joint >= 0 && rest != null) {
                        rig.mul(rest.matrix(joint), fallback[i]);
                        any = true;
                    } else {
                        fallback[i].identity();
                    }
                }
            }
            usesPose = any;
        }

        /** The worker: every entry as it is drawn this frame. */
        void fill(@Nullable ModelPose pose, Matrix4fc rigWorld) {
            for (int i = 0; i < names.length; i++) {
                int joint = poseJoint[i];
                if (joint >= 0 && pose != null && joint < pose.size()) {
                    rigWorld.mul(pose.matrix(joint), matrices[i]);
                } else {
                    matrices[i].set(fallback[i]);
                }
            }
        }

        @Override
        public int indexOf(String bone) {
            for (int i = 0; i < names.length; i++) {
                if (names[i].equals(bone)) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public Matrix4fc matrix(int index) {
            return matrices[index];
        }
    }
}
