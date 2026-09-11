package com.lowdragmc.entitystudio.runtime.physicsbone;

import com.lowdragmc.entitystudio.core.physicsbone.PhysicsBoneChain;
import com.lowdragmc.entitystudio.core.physicsbone.PhysicsBoneColliders;
import com.lowdragmc.entitystudio.core.physicsbone.PhysicsBoneLimit;
import com.lowdragmc.entitystudio.core.physicsbone.PhysicsBoneSettings;
import com.lowdragmc.entitystudio.core.skeleton.BoneName;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.IPosePostPass;
import com.lowdragmc.entitystudio.runtime.prefab.IPoseSource;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.lowdraglib2.configurator.annotation.ConfigList;
import com.lowdragmc.lowdraglib2.configurator.annotation.Configurable;
import com.lowdragmc.lowdraglib2.configurator.ui.Configurator;
import com.lowdragmc.lowdraglib2.configurator.ui.ConfiguratorGroup;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * <b>A bone chain that swings</b> — a braid, a tail, a cape, a skirt.
 *
 * <p>Unreal's {@code AnimNode_AnimDynamics}, as a component. It names a run of bones on the rig it is
 * attached to, and after the animation has posed them it runs a small rigid-body solver over that run
 * so they lag, swing and settle. The solver is {@code core/physicsbone}; this is the part that knows
 * about entities, frames and threads.
 *
 * <h2>⚠️ Purely visual, client only, off the wire</h2>
 *
 * <p>Nothing here is authoritative. A tail's position is not replicated, is not part of any hit
 * decision, and never enters the movement simulation — two players watching the same character see
 * two tails that agree only because they are running the same maths on the same animation. That is
 * Unreal's arrangement, and it is the reason this can afford to run every frame.
 *
 * <h2>The two halves of a frame</h2>
 *
 * <ul>
 *   <li>{@link #updateFrame} — <b>render thread</b>. Measures everything that comes from outside the
 *       rig: gravity turned into the rig's own space, how fast the body is travelling and turning.
 *       This is Unreal's {@code PreUpdate}.</li>
 *   <li>{@link #applyToPose} — <b>worker thread</b>, inside the pose source's own evaluation, after
 *       the pose has been composed. Steps the solver and writes the bones. This is Unreal's
 *       {@code EvaluateSkeletalControl_AnyThread}.</li>
 * </ul>
 *
 * <p>The split is not tidiness: the worker half runs concurrently with every other component's, so it
 * may read the world but must write nothing outside its own tree — and asking an entity for its
 * position there would be reading a value another thread is free to be writing.
 */
public class PhysicsBoneComponent extends ESComponent implements IPosePostPass {

    public static final String TYPE = "physics_bone";

    /**
     * Minecraft's own gravity, in blocks per second squared.
     *
     * <p>⚠️ Read off the entity when there is one ({@code LivingEntity.getGravity()} is per tick per
     * tick, hence the two twenties — the same conversion {@code MoveEnvSampler} does), and this when
     * there is not, which is the editor preview. Unreal's default is 980 cm/s² and does not transfer.
     */
    private static final float DEFAULT_GRAVITY = 32f;

    /** ⚠️ A ceiling on the injected turn, so a teleport-sized rotation does not fling the chain. */
    private static final float MAX_ANGULAR_VELOCITY = 40f;
    /**
     * And on its derivative.
     *
     * <p>⚠️ A constant rather than {@code maxAcceleration}, which is a <b>linear</b> clamp in blocks
     * per second squared. Radians and blocks are not the same units, and reusing one clamp for both
     * would silently make the turn response depend on the size of the model.
     */
    private static final float MAX_ANGULAR_ACCELERATION = 400f;

    @Configurable(name = "es.physics_bone.root", tips = "es.physics_bone.root.tips")
    protected BoneName rootBone = BoneName.EMPTY;

    /**
     * The last bone of the chain, or empty to follow the rig down to a leaf.
     *
     * <p>Unreal's {@code ChainEnd}. Empty is the friendly default: an author who has named the top of
     * a braid should not also have to find the name of the bone at the bottom of it.
     */
    @Configurable(name = "es.physics_bone.tip", tips = "es.physics_bone.tip.tips")
    protected BoneName tipBone = BoneName.EMPTY;

    @Configurable(name = "es.physics_bone.settings", subConfigurable = true)
    protected final PhysicsBoneSettings settings = new PhysicsBoneSettings();

    /** The balls the chain must miss — see {@link PhysicsBoneLimit}. */
    @Configurable(name = "es.physics_bone.limits", tips = "es.physics_bone.limits.tips")
    @ConfigList(configuratorMethod = "limitRow", addDefaultMethod = "newLimit")
    protected final List<PhysicsBoneLimit> limits = new ArrayList<>();

    /** One row of the limit list: the limit's own fields, which is all it has. */
    private Configurator limitRow(Supplier<PhysicsBoneLimit> getter,
                                  Consumer<PhysicsBoneLimit> setter) {
        ConfiguratorGroup group = new ConfiguratorGroup("es.physics_bone.limit", false);
        PhysicsBoneLimit current = getter.get();
        if (current != null) {
            com.lowdragmc.lowdraglib2.configurator.ConfiguratorParser.createConfigurators(group, current);
        }
        return group;
    }

    /** What the {@code +} button adds. */
    private PhysicsBoneLimit newLimit() {
        return new PhysicsBoneLimit();
    }

    @Override
    public String type() {
        return TYPE;
    }

    // ---- authoring ----

    public BoneName rootBone() {
        return rootBone;
    }

    public void setRootBone(String name) {
        rootBone = BoneName.of(name);
        rebuild();
    }

    public void setTipBone(String name) {
        tipBone = BoneName.of(name);
        rebuild();
    }

    public PhysicsBoneSettings settings() {
        return settings;
    }

    public List<PhysicsBoneLimit> limits() {
        return limits;
    }

    /** Adds a ball the chain has to miss — the code-built counterpart of the {@code +} button. */
    public void addLimit(String bone, float x, float y, float z, float radius) {
        limits.add(new PhysicsBoneLimit(bone, x, y, z, radius, false));
    }

    // ---- the runtime ----

    private final transient PhysicsBoneChain chain = new PhysicsBoneChain();
    private final transient PhysicsBoneColliders colliders = new PhysicsBoneColliders();
    /** {@link #settings} with its lengths turned into the rig's model units — see {@code copyScaledInto}. */
    private final transient PhysicsBoneSettings inModelUnits = new PhysicsBoneSettings();
    private transient float modelUnitsPerBlock = 1f;
    @Nullable
    private transient PoseSourceComponent registeredWith;
    private transient boolean needsRebuild = true;
    private transient float builtThickness = Float.NaN;

    /** What {@link #updateFrame} measured for {@link #applyToPose} to use. */
    private final transient Vector3f gravity = new Vector3f();
    private final transient Vector3f externalAcceleration = new Vector3f();
    private final transient Vector3f angularVelocity = new Vector3f();
    private final transient Vector3f angularAcceleration = new Vector3f();

    // previous-frame state, all render thread
    private final transient Vector3f previousPosition = new Vector3f();
    private final transient Quaternionf previousRotation = new Quaternionf();
    private final transient Vector3f previousVelocity = new Vector3f();
    private final transient Vector3f previousAngularVelocity = new Vector3f();
    private transient boolean hasPrevious;

    private final transient Matrix4f scratchMatrix = new Matrix4f();
    private final transient Vector3f scratchA = new Vector3f();
    private final transient Vector3f scratchB = new Vector3f();
    private final transient Quaternionf scratchQ = new Quaternionf();
    private final transient Quaternionf scratchQB = new Quaternionf();

    /** Asks for the bodies to be rebuilt — the chain changed, or the rig did. */
    public void rebuild() {
        needsRebuild = true;
    }

    /**
     * <b>The render-thread half</b>: find the pose source, and measure what the rig is doing.
     *
     * <p>Everything read here comes from outside this component's own tree — the entity's position,
     * its gravity, the rig's world matrix — which is exactly why it cannot be read from
     * {@link #applyToPose}.
     */
    @Override
    public void updateFrame(float deltaSeconds) {
        framesMeasured++;
        PoseSourceComponent source = poseSource();
        if (source != registeredWith) {
            if (registeredWith != null) {
                registeredWith.removePosePostPass(this);
            }
            registeredWith = source;
            if (source != null) {
                source.addPosePostPass(this);
            }
            needsRebuild = true;
            hasPrevious = false;
        }
        if (source == null || !(deltaSeconds > 0f)) {
            return;
        }
        measureRigMotion(source, deltaSeconds);
        // ⚠️ Compared against the SCALED thickness, so that a rig whose scale changed — a model
        // swapped, an entity resized — rebuilds the boxes too. Comparing the authored number would
        // leave a fox wearing a humanoid's link sizes.
        if (settings.thickness * modelUnitsPerBlock != builtThickness) {
            needsRebuild = true;
        }
    }

    /**
     * Turns the world's gravity and the rig's own travel into the simulation's space.
     *
     * <h2>⚠️ Why the rig's motion has to be injected at all</h2>
     *
     * <p>The simulation runs in the rig's own frame, so a character walking or turning has not moved
     * as far as the solver can see — a chain would hang perfectly still while its owner sprinted past.
     * Unreal solves it the same way and calls the knobs {@code ComponentLinearAccScale} and
     * {@code SimSpaceAngularAlpha}: measure the rig's motion in the world, turn it round, and apply it
     * as the pseudo-force of an accelerating frame.
     *
     * <p>The alternative — simulating in world space — is worse in exactly one important way: a
     * teleport becomes a chain stretched across the map.
     */
    private void measureRigMotion(PoseSourceComponent source, float deltaSeconds) {
        ESObject rig = rigOf(source);
        if (rig == null) {
            return;
        }
        // ⚠️⚠️ The FULL model-to-level matrix, and getting this wrong killed three features at once.
        // `ESTransform.localToWorld()`'s "world" is the tree's own root space — it does not contain
        // the entity at all. Measured from that, the rig never moves, never turns, and is never
        // scaled: gravity came out a hundred times too small on the fox, travel response measured a
        // stationary object, and turn response measured an object that never turned. All three read
        // as "the tail barely moves", which is not a symptom anyone would trace back to a matrix.
        //
        // `PrefabInstance.hostToWorld` is the missing half — the entity's position, its orientation
        // and the scale a prefab is normalised to its host by. It is the same composition
        // `ColliderComponent.placeInWorld` does, for the same reason.
        com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance tree = tree();
        if (tree != null && tree.host() != null) {
            tree.hostToWorld(scratchMatrix,
                    com.lowdragmc.entitystudio.runtime.prefab.FrameTime.partialTicks());
            scratchMatrix.mul(rig.transform().localToWorld());
        } else {
            // the editor preview: no entity, so the rig's own space is the only frame there is
            scratchMatrix.set(rig.transform().localToWorld());
        }
        measured(scratchMatrix, deltaSeconds);
    }

    /**
     * <b>The object whose matrix says how big the rig is</b> — its root bone, not the object the
     * pose source sits on.
     *
     * <p>⚠️ They are not the same object and the difference is the entire model scale. An import
     * bakes "how many blocks is one exported unit" onto the rig's <b>root joint</b>, the way
     * Unreal's {@code ImportUniformScale} does, and that joint is a child of the object carrying the
     * animation. Measured one level too high the answer is 1, every length in the settings is read
     * as a model unit, and a fox's tail gets a gravity eighty times too small.
     */
    @Nullable
    private ESObject rigOf(PoseSourceComponent source) {
        ESObject poseRoot = source.poseRoot();
        if (poseRoot == null) {
            return null;
        }
        ESObject bone = source.rootBone().resolve(poseRoot.root());
        return bone != null ? bone : poseRoot;
    }

    private void measured(Matrix4f scratchMatrix, float deltaSeconds) {
        scratchMatrix.getTranslation(scratchA);
        scratchMatrix.getUnnormalizedRotation(scratchQ);
        float lengthSquared = scratchQ.lengthSquared();
        if (lengthSquared > 1.0E-12f && Float.isFinite(lengthSquared)) {
            scratchQ.normalize();
        } else {
            scratchQ.identity();
        }
        // ⚠️⚠️ The rig's scale is not a detail. glTF carries no unit convention, so a model's own
        // space can be anything — the Khronos fox is about eighty units tall where a Mixamo rig is
        // about one — and the prefab carries a scale that says how many blocks one of those units
        // is. Every length and every acceleration crossing between the world and the simulation has
        // to go through it, or a fox's tail gets a gravity eighty times too small and a reset
        // distance eighty times too short, and the chain decides it has been teleported every frame.
        //
        // ⚠️ Read off the composed matrix rather than from the prefab's recorded height, and that
        // is now the WHOLE answer in a document as well as on an entity. It used to need a second
        // branch for the editor, because the fitting happened at draw time on the host and a
        // document has no host — so the preview's matrix carried no scale at all and the authored
        // lengths had to be guessed at from `unitHeight / 1.8`. The scale lives on the transform
        // now, in both places, so the guess is gone.
        float scale = uniformScale(scratchMatrix);
        modelUnitsPerBlock = scale > 1.0E-4f ? 1f / scale : 1f;

        // gravity, turned out of the world and into the rig
        float g = gravityOf();
        scratchB.set(0f, -g / scale, 0f);
        scratchQ.transformInverse(scratchB, gravity);

        externalAcceleration.zero();
        angularVelocity.zero();
        angularAcceleration.zero();
        if (!hasPrevious) {
            hasPrevious = true;
            previousPosition.set(scratchA);
            previousRotation.set(scratchQ);
            previousVelocity.zero();
            previousAngularVelocity.zero();
            return;
        }

        float inverseDt = 1f / deltaSeconds;
        // ---- travel: the pseudo-force of an accelerating frame is minus its acceleration ----
        scratchA.sub(previousPosition, scratchB).mul(inverseDt);       // world velocity
        previousPosition.set(scratchA);
        scratchB.sub(previousVelocity, scratchA).mul(inverseDt);       // world acceleration
        previousVelocity.set(scratchB);
        if (settings.travelResponse > 0f) {
            scratchA.mul(-settings.travelResponse / scale);
            scratchQ.transformInverse(scratchA, externalAcceleration);
            clamp(externalAcceleration, settings.maxAcceleration);
        }

        // ---- turn: the angular velocity of the rig, and its derivative ----
        if (settings.turnResponse > 0f) {
            angularVelocityBetween(previousRotation, scratchQ, inverseDt, scratchA);
            clamp(scratchA, MAX_ANGULAR_VELOCITY);
            scratchA.sub(previousAngularVelocity, scratchB).mul(inverseDt);
            previousAngularVelocity.set(scratchA);
            scratchA.mul(settings.turnResponse);
            scratchB.mul(settings.turnResponse);
            // into the rig's own axes, which is where the solver's positions are
            scratchQ.transformInverse(scratchA, angularVelocity);
            scratchQ.transformInverse(scratchB, angularAcceleration);
            clamp(angularAcceleration, MAX_ANGULAR_ACCELERATION);
        } else {
            previousAngularVelocity.zero();
        }
        previousRotation.set(scratchQ);
    }

    /**
     * The angular velocity that takes {@code from} to {@code to} in one step.
     *
     * <p>{@code 2·(Δq).xyz / dt} for the shorter arc, which is the small-angle form Chaos uses
     * ({@code FRotation3::CalculateAngularVelocity}) and is exact enough for one frame of a turn.
     */
    private Vector3f angularVelocityBetween(Quaternionf from, Quaternionf to, float inverseDt,
                                            Vector3f dest) {
        scratchQB.set(from).conjugate().premul(to);
        if (scratchQB.w < 0f) {
            scratchQB.set(-scratchQB.x, -scratchQB.y, -scratchQB.z, -scratchQB.w);
        }
        return dest.set(scratchQB.x, scratchQB.y, scratchQB.z).mul(2f * inverseDt);
    }

    private static void clamp(Vector3f vector, float max) {
        float length = vector.length();
        if (length > max && length > 1.0E-6f) {
            vector.mul(max / length);
        }
    }

    private static float uniformScale(Matrix4f matrix) {
        float scale = (float) Math.sqrt(matrix.m00() * matrix.m00() + matrix.m01() * matrix.m01()
                + matrix.m02() * matrix.m02());
        return Float.isFinite(scale) && scale > 1.0E-4f ? scale : 1f;
    }

    /** The gravity of the world this rig is in, per second squared. */
    private float gravityOf() {
        com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance tree = tree();
        Entity host = tree == null ? null : tree.host();
        if (host instanceof LivingEntity living) {
            // getGravity() is per tick per tick; MoveEnvSampler does the same two twenties
            float g = (float) (living.getGravity() * 20.0 * 20.0);
            if (Float.isFinite(g) && g > 0f) {
                return g;
            }
        }
        return DEFAULT_GRAVITY;
    }

    /**
     * <b>The worker-thread half</b>: step the solver and write the bones.
     *
     * <p>Reads nothing but the pose it was handed and what {@link #updateFrame} measured.
     */
    @Override
    public void applyToPose(float deltaSeconds, Skeleton skeleton, ModelPose model, LocalPose local) {
        if (!isActive()) {
            return;
        }
        settings.copyScaledInto(inModelUnits, modelUnitsPerBlock);
        if (needsRebuild || !chain.isBuilt()) {
            needsRebuild = false;
            builtThickness = inModelUnits.thickness;
            if (!chain.build(skeleton, model, rootBone.name(), tipBone.name(), inModelUnits)) {
                return;   // the rig has no such bone; said by the editor, not by a log every frame
            }
        }
        collectLimits(skeleton, model);
        substepsRun += chain.step(deltaSeconds, model, inModelUnits, gravity, externalAcceleration,
                angularVelocity, angularAcceleration, colliders);
        chain.writeInto(skeleton, model, local);
        posesApplied++;
    }

    /**
     * How many times this component has edited a pose, and how many solver substeps that took.
     *
     * <p>⚠️ Not diagnostics for their own sake. "Wired up but never called" is the failure this
     * feature is most exposed to — it depends on being registered with a pose source, on that source
     * evaluating, and on the frame not having been skipped — and every one of those failing looks
     * exactly like a tail that is not moving much. A counter tells the two apart in one reading.
     */
    public int posesApplied() {
        return posesApplied;
    }

    public int substepsRun() {
        return substepsRun;
    }

    /** How many render-thread halves have run — the other half of "is this wired up". */
    public int framesMeasured() {
        return framesMeasured;
    }

    private transient int posesApplied;
    private transient int substepsRun;
    private transient int framesMeasured;

    /**
     * Puts this frame's limit balls where their bones are.
     *
     * <p>⚠️ Done <b>here</b> rather than on the render thread, which is the one place this deviates
     * from Unreal. Unreal's cloth colliders are gathered in {@code PreUpdate} and are therefore a
     * frame behind; ours are read out of the very pose the chain is about to be checked against, so
     * a sphere on the head is exactly where the head is this frame. It costs nothing extra and it is
     * safe: the pose belongs to this component's own rig, and reading it is what a post-pass does.
     */
    private void collectLimits(Skeleton skeleton, ModelPose model) {
        colliders.clear();
        for (int i = 0; i < limits.size(); i++) {
            PhysicsBoneLimit limit = limits.get(i);
            if (!(limit.radius > 0f)) {
                continue;
            }
            // ⚠️ Authored in blocks, like everything else an author types, and used in model space —
            // so both the radius and the offset go through the rig's scale. A quarter-block ball on a
            // fox's head is otherwise about the size of one of its whiskers.
            float radius = limit.radius * modelUnitsPerBlock;
            scratchLimit.set(limit.offset).mul(modelUnitsPerBlock);
            String bone = limit.bone.name();
            if (bone.isEmpty()) {
                colliders.addSphere(scratchLimit, radius, limit.inner);
                continue;
            }
            int joint = skeleton.indexOf(bone);
            if (joint < 0) {
                continue;
            }
            model.matrix(joint).transformPosition(scratchLimit);
            colliders.addSphere(scratchLimit, radius, limit.inner);
        }
    }

    private final transient Vector3f scratchLimit = new Vector3f();

    /**
     * How many model units one block is on this rig — see {@code PhysicsBoneSettings.copyScaledInto}.
     *
     * <p>One until the first frame has measured the rig, which is what the editor's gizmo falls back
     * to before anything has been drawn.
     */
    public float modelUnitsPerBlock() {
        return modelUnitsPerBlock;
    }

    // ---- lifecycle ----

    @Nullable
    private PoseSourceComponent poseSource() {
        ESObject owner = owner();
        if (owner == null) {
            return null;
        }
        IPoseSource source = owner.findPoseSource();
        return source instanceof PoseSourceComponent component ? component : null;
    }

    @Override
    public void onDisable() {
        super.onDisable();
        release();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        release();
    }

    @Override
    public void onDetach() {
        super.onDetach();
        release();
    }

    /**
     * Stops driving the rig.
     *
     * <p>⚠️ The registration is the only thing keeping this component alive from the pose source's
     * point of view, so failing to remove it leaves a disabled component still bending bones — and,
     * worse, a destroyed one held by a list nothing else clears.
     */
    private void release() {
        if (registeredWith != null) {
            registeredWith.removePosePostPass(this);
            registeredWith = null;
        }
        hasPrevious = false;
        needsRebuild = true;
    }

    /** The chain, for the editor's gizmo and for tests. Null-safe: it may not be built yet. */
    public PhysicsBoneChain chain() {
        return chain;
    }
}
