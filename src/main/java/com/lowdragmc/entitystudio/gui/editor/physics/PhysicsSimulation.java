package com.lowdragmc.entitystudio.gui.editor.physics;

import com.lowdragmc.entitystudio.EntityStudio;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodySettings;
import com.lowdragmc.entitystudio.core.animgraph.control.RigidBodyTeleportType;
import com.lowdragmc.entitystudio.core.physics.PhysicalAnimationSettings;
import com.lowdragmc.entitystudio.core.physics.PhysicsAssetSolverType;
import com.lowdragmc.entitystudio.core.physics.PhysicsConstraint;
import com.lowdragmc.entitystudio.core.physics.PhysicsType;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.ModelPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import com.lowdragmc.entitystudio.core.util.Rotations;
import com.lowdragmc.entitystudio.gui.editor.EditorPrefs;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsAssetInstance;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsHandle;
import com.lowdragmc.entitystudio.runtime.physics.PhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.PreviewPhysicsScene;
import com.lowdragmc.entitystudio.runtime.physics.RigidBodySimulation;
import com.lowdragmc.entitystudio.runtime.prefab.AnimationBlueprintComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourceComponent;
import com.lowdragmc.entitystudio.runtime.prefab.PoseSourcePhysics;
import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.Box3DException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.Util;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Simulate — UE PhAT's (doc 56 §17.13; {@code PhysicsAssetEditorSharedData::EnableSimulation}), by the asset's solver
 * type as UE's: a World asset runs the preview model's own physics — its pose source's, as UE uses its skeletal mesh
 * component's — in a scene of the editor's, stepped once a drawn frame after the animation and blended into the pose
 * before it is drawn; an RBAN asset runs in a Rigid Body node put into the preview's blueprint between the animation and
 * the output, the one the game runs it in (UE's editor preview instance, doc 56 §33), on the settings the game gives it.
 * Every body as its type says, or only the selected ones and those below them (UE's Simulate Selected, without changing
 * the asset's types as UE does for the run); gravity and the floor can be switched off. Stopping takes the bodies away:
 * the animation's pose is drawn again. An edit made meanwhile is taken by the running bodies where they are (UE stops
 * editing while it simulates); one that adds or takes away a body or a joint makes them again.
 *
 * <p>Each frame, as UE's edit mode ticks: the options onto the bodies, the profile being edited pulling them toward the
 * animation (UE's physical animation component; a World asset's only, as UE's). The hand's tools: a poke, a grab on a
 * spring (UE's), and ours — a body pinned where it is, every body pulled back to the animation while asked.
 */
public final class PhysicsSimulation {

    public enum Scope {
        ALL,
        SELECTED
    }

    /** Ours: the model moved about as a body in the game is, so what hangs off it swings — no game needed to tune hair */
    public enum Motion {
        NONE,
        /** Side to side where it stands */
        SWAY,
        /** Walking round a circle at a player's walking speed */
        CIRCLE,
        /** Sprinting back and forth, turning at each end */
        RUN,
        /** A player's jump, again and again */
        JUMP,
        /** Half a turn in a moment, now and then */
        TURN,
        /** Three blocks aside and back, at once (UE's teleport: the bodies go along, keeping their speed) */
        TELEPORT
    }

    /** The preview blueprint's Rigid Body node, which an RBAN asset simulates in */
    interface PreviewNode {

        /** Between the preview animation and the output on {@code settings}, or out for null. */
        void run(@Nullable RigidBodySettings settings);

        /** Its simulation now; null while none runs, or before it is first evaluated. */
        @Nullable
        RigidBodySimulation simulation();

        /** What the game runs the asset being edited with. */
        RigidBodySettings settings();
    }

    /** The options, the same for every tab and kept for the next session */
    public static final SimulationOptions OPTIONS = SimulationOptions.load();

    private static final String GRAVITY = "physics.simulation.gravity";
    private static final String FLOOR = "physics.simulation.floor";
    private static final String SELECTED = "physics.simulation.selected";
    private static final String MOTION = "physics.simulation.motion";
    /** How far back the poses drawn are kept, seconds, and how often at most */
    public static final float HISTORY = 10;

    private static final float HISTORY_GAP = 1 / 120f;
    /** A player's speeds and jump, blocks and seconds (Minecraft's walk, sprint, jump impulse and gravity) */
    private static final float WALK = 4.317f;

    private static final float SPRINT = 5.612f;
    private static final float JUMP_SPEED = 8.4f;
    private static final float CIRCLE_RADIUS = 3;
    private static final float RUN_HALF = 4;
    private static final float SWAY_REACH = 0.35f;
    private static final float SWAY_HERTZ = 1.2f;
    private static final float EVERY = 1.5f;
    private static final float TURN_TIME = 0.12f;
    private static final float TELEPORT_REACH = 3;
    /** UE's closest a grab comes to the eye, and how far one notch of the wheel pushes it (10 cm, 20 cm) */
    private static final float MIN_HOLD_DISTANCE = 0.1f;

    private static final float HOLD_DISTANCE_STEP = 0.2f;
    /** Every body pulled back to the animation: a firm spring on where and how it is turned */
    private static final PhysicalAnimationSettings PULL_BACK = pullBack();

    private final PhysicsAssetEditorState state;
    private final Supplier<@Nullable PoseSourceComponent> source;
    /** The preview's animation speed, so a slowed simulation is not half of a body moving at full speed */
    private final Consumer<Float> animationRate;

    private final PreviewNode node;

    @Nullable
    private PreviewPhysicsScene scene;
    /** An RBAN asset: the preview's Rigid Body node runs it, not the pose source's physics in {@link #scene} */
    private boolean inNode;
    /** The pose source the bodies are on — the preview's, which is made again when its model changes */
    @Nullable
    private PoseSourceComponent simulated;

    private Scope scope = Scope.ALL;
    /** For Selected: the bones picked when it started (selected bodies, and selected joints' children) */
    private final List<String> scopeRoots = new ArrayList<>();
    /** For Selected in the node: which bones simulate — one, so the node is not told again every frame */
    @Nullable
    private Predicate<String> nodeScope;
    /** The constraint profile the joints run on now */
    @Nullable
    private String appliedProfile;

    private int builtVersion;
    private long lastFrame;
    /** Milliseconds the physics takes a frame, smoothed */
    private float stepMillis;

    @Nullable
    private String failure;

    @Nullable
    private PhysicsHandle grab;

    @Nullable
    private String grabbedBone;
    /** The grab as UE keeps it: where the body was taken, the view's forward then, how far pushed along it, how near at most */
    private final Vector3d grabAt = new Vector3d();

    private final Vector3f grabForward = new Vector3f();
    private float grabPush;
    private float grabMinPush;
    /** By bone, where each pinned body is held */
    private final Map<String, PhysicsHandle> pins = new LinkedHashMap<>();

    private boolean pullingBack;
    /** In the node, by bone: each simulated body held on a spring to where the animation has it while pulling back */
    private final Map<String, PhysicsHandle> pulls = new LinkedHashMap<>();
    /** In the node a teleport carries the bodies at its next evaluation: the pins hold them where they are after it */
    private boolean repinAfterFrame;

    // ---- the transport: paused, slowed, looked back on ----
    private boolean paused;
    private boolean animationWasPlaying;
    private float rate = 1;
    /** Seconds simulated since Simulate, at its own rate: what the history is stamped with */
    private float time;
    /** The time shown while looking back, or null for now */
    @Nullable
    private Float reviewing;
    /** While looking back, the root moved to where each kept pose was, and where it is live, to put it back */
    @Nullable
    private ESObject reviewedRoot;

    private final Vector3f liveAt = new Vector3f();
    private final Quaternionf liveTurn = new Quaternionf();
    private final ArrayDeque<Kept> history = new ArrayDeque<>();

    /** A pose drawn, and where its root was then (a test motion moves it) */
    private record Kept(float time, ModelPose pose, Vector3f rootAt, Quaternionf rootTurn) {}

    // ---- the test motion ----
    private Motion motion = lastMotion();
    private float motionTime;
    /** The object moved, and where it was put down */
    @Nullable
    private ESObject moved;

    private final Vector3f home = new Vector3f();
    private final Quaternionf homeTurn = new Quaternionf();
    private int teleports;

    PhysicsSimulation(
            PhysicsAssetEditorState state,
            Supplier<@Nullable PoseSourceComponent> source,
            Consumer<Float> animationRate,
            PreviewNode node) {
        this.state = state;
        this.source = source;
        this.animationRate = animationRate;
        this.node = node;
    }

    public float stepMillis() {
        return stepMillis;
    }

    public boolean isRunning() {
        return scene != null || inNode;
    }

    public boolean inNode() {
        return inNode;
    }

    private boolean runsInNode() {
        return state.asset().solverType == PhysicsAssetSolverType.RBAN;
    }

    /** UE's last simulation repeated: Alt+I runs all, Alt+Shift+I the selected; again stops. */
    public void toggle(Scope scope) {
        if (isRunning()) {
            stop();
        } else {
            start(scope);
        }
    }

    public void start(Scope scope) {
        stop();
        failure = null;
        PoseSourceComponent driver = source.get();
        if (driver == null) {
            return;
        }
        this.scope = scope;
        // the selection as it is now: what is selected later, to edit it, is not what simulates
        scopeRoots.clear();
        if (scope == Scope.SELECTED) {
            scopeRoots.addAll(state.selectedBodies());
            // UE frees a selected constraint's child, and what hangs below it
            for (String name : state.selectedConstraints()) {
                PhysicsConstraint constraint = state.asset().constraint(name);
                if (constraint != null) {
                    scopeRoots.add(constraint.childBone);
                }
            }
        }
        nodeScope = scope == Scope.SELECTED ? this::inScope : null;
        if (runsInNode()) {
            inNode = true;
            node.run(node.settings());
        } else {
            scene = new PreviewPhysicsScene();
            scene.setGravity(OPTIONS.gravity(gravity()));
            scene.setFloor(floor(), 0);
        }
        simulated = driver;
        lastFrame = Util.getNanos();
        time = 0;
        state.setSimulating(true);
        // Simulate runs everything: an animation paused on its bar before plays — while simulating, the bar's play and
        // pause are the simulation's, which take the animation along
        if (driver instanceof AnimationBlueprintComponent blueprint && !blueprint.isPlaying()) {
            blueprint.play();
        }
        begin(driver);
    }

    public void stop() {
        // the bodies first: after a refused step, letting go is all their world may still be asked (MineBox3D's
        // faults), not carried home or woken on the way out
        if (simulated != null && !inNode) {
            simulated.physics().term();
        }
        releaseGrab();
        releasePins();
        releasePulls();
        pullingBack = false;
        if (paused) {
            resume();
        }
        leaveReview();
        putDown();
        history.clear();
        // the rate stays: it is the viewport's, the preview animation's too (its bar shows it while nothing simulates)
        if (simulated != null) {
            PoseSourcePhysics physics = simulated.physics();
            physics.setScene(null);
            physics.setPhysicsAsset(null);
            if (simulated instanceof AnimationBlueprintComponent blueprint) {
                blueprint.setPreviewGravity(null);
            }
            simulated = null;
        }
        if (inNode) {
            inNode = false;
            node.run(null);
        }
        repinAfterFrame = false;
        if (scene != null) {
            scene.close();
            scene = null;
        }
        state.setSimulating(false);
    }

    /**
     * The bodies made at the pose drawn and switched on as UE's EnableSimulation switches them, by the asset's solver type:
     * World — Default bodies with the component, then each by its type, the blend weight the editor's; RBAN — the
     * component's own physics off and the asset handed to it for the preview's Rigid Body node, which simulates its
     * Simulated bodies (and its Default ones when its settings say) as the game's node does. For Selected, either way,
     * every body held but those at and below what was selected when it started — at full weight, as UE's turn Simulated
     * for the run and its weight passes Simulated bodies by. Every joint on the profile being edited (UE's editor preview
     * asks for the default where a joint has none), all awake.
     */
    private void begin(PoseSourceComponent driver) {
        PoseSourcePhysics physics = driver.physics();
        physics.setMaterials(PhysicsMasses::material);
        builtVersion = state.document.version();
        appliedProfile = state.constraintProfile();
        if (inNode) {
            physics.setScene(null);
            physics.setPhysicsAsset(state.asset());
            if (driver instanceof AnimationBlueprintComponent blueprint) {
                blueprint.setPreviewGravity(() -> -OPTIONS.gravity(gravity()));
            }
            return;
        }
        physics.setScene(scene);
        physics.setPhysicsAsset(state.asset());
        boolean ragdoll = state.asset().solverType == PhysicsAssetSolverType.WORLD;
        physics.setSimulatePhysics(ragdoll);
        physics.resetAllBodiesSimulatePhysics();
        if (ragdoll) {
            physics.setPhysicsBlendWeight(OPTIONS.physicsBlend);
        }
        if (scope == Scope.SELECTED) {
            physics.setAllBodiesSimulatePhysics(false);
            for (String bone : scopeRoots) {
                physics.setAllBodiesBelowSimulatePhysics(bone, true, true);
            }
        }
        physics.setConstraintProfileForAll(appliedProfile, true);
        physics.wakeAllRigidBodies();
    }

    /**
     * The asset was edited in place: each body simulates or not as its type and the scope now say — only those that change
     * are switched, so the rest keep moving as they were (switching a body to follow the animation stops it).
     */
    private void retype(PoseSourcePhysics physics) {
        PhysicsAssetInstance running = physics.instance();
        if (running == null) {
            return;
        }
        boolean ragdoll = state.asset().solverType == PhysicsAssetSolverType.WORLD;
        for (int i = 0; i < running.bodyCount(); i++) {
            PhysicsType type = running.bodySource(i).physicsType;
            boolean wanted = scope == Scope.SELECTED
                    ? inScope(running.skeleton(), running.boneOf(i))
                    : type == PhysicsType.SIMULATED
                            || type == PhysicsType.DEFAULT && ragdoll && OPTIONS.physicsBlend > 0;
            if (running.isSimulating(i) != wanted) {
                physics.setBodySimulatePhysics(running.bodySource(i).bone, wanted);
            }
        }
        if (scope == Scope.ALL && ragdoll) {
            physics.setPhysicsBlendWeight(OPTIONS.physicsBlend);
        }
    }

    /** At or below one of the bones Simulate Selected started from. */
    private boolean inScope(Skeleton skeleton, int joint) {
        for (String root : scopeRoots) {
            int top = skeleton.indexOf(root);
            for (int j = joint; j >= 0 && top >= 0; j = skeleton.joint(j).parent()) {
                if (j == top) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean inScope(String bone) {
        Skeleton skeleton = simulated == null ? null : simulated.poseSkeleton();
        int joint = skeleton == null ? -1 : skeleton.indexOf(bone);
        return joint >= 0 && inScope(skeleton, joint);
    }

    /**
     * Once a drawn frame, after the animation: the scene steps for the time the frame took and the bodies are blended into
     * the pose again before it is drawn — UE blends at the end of its physics tick; in the node they stepped with the
     * animation. The preview made a new model: the bodies go onto it. The asset was edited: made again from where they
     * are now. Paused, nothing steps; looking back, the pose kept for that moment is drawn instead.
     */
    void afterFrame() {
        if (!isRunning()) {
            return;
        }
        long now = Util.getNanos(); // the game's clock, which a video recording steps per frame
        // a tab out of sight draws no frames: coming back is not half a minute of walking in one step
        float seconds = Math.min((now - lastFrame) / 1e9f * rate, PreviewPhysicsScene.MAX_CATCH_UP);
        lastFrame = now;
        PoseSourceComponent driver = source.get();
        if (driver == null) {
            return;
        }
        if (inNode != runsInNode()) {
            // the solver type was changed under it: the other kind of simulation, from the animation
            start(scope);
            return;
        }
        if (driver != simulated) {
            if (simulated != null) {
                if (!inNode) {
                    simulated.physics().term();
                }
                simulated.physics().setScene(null);
                simulated.physics().setPhysicsAsset(null);
            }
            simulated = driver;
            // another model: what was kept was of the old one, its root with it
            history.clear();
            reviewing = null;
            reviewedRoot = null;
            moved = null;
            begin(driver);
        } else if (inNode) {
            // edited while running — a drag too, which writes the asset frame by frame and bumps no version until it
            // ends: the bodies take it where they are
            RigidBodySimulation running = node.simulation();
            if (running != null) {
                running.refresh();
            }
        } else {
            // the same for the pose source's bodies
            driver.physics().refresh();
            if (driver.physics().instance() == null) {
                // a body or a joint came or went: made again from where they had got to
                begin(driver);
            } else if (builtVersion != state.document.version()) {
                builtVersion = state.document.version();
                retype(driver.physics());
            }
        }
        if (repinAfterFrame) {
            repinAfterFrame = false;
            repin();
        }
        Kept shown = reviewing == null ? null : keptAt(reviewing);
        if (shown != null) {
            ESObject root = driver.poseRoot();
            if (root != null) {
                root.transform().localPosition(new Vector3f(shown.rootAt));
                root.transform().localRotation(new Quaternionf(shown.rootTurn));
            }
            driver.showPose(shown.pose);
            return;
        }
        prepareTick(driver);
        if (inNode) {
            // the node stepped as the preview drew this frame: the motion moves the model for the next one
            if (!paused) {
                move(driver, seconds);
                RigidBodySimulation running = node.simulation();
                if (running != null) {
                    stepMillis += (running.stats().stepMillis() - stepMillis) * 0.1f;
                }
                time += seconds;
                keep(driver);
            }
            return;
        }
        PreviewPhysicsScene running = scene;
        if (!paused) {
            move(driver, seconds);
            long stepping = System.nanoTime();
            if (!safely(() -> running.advance(seconds))) {
                return;
            }
            // what the asset costs, as measured: the viewport's counts show it while simulating
            stepMillis += ((System.nanoTime() - stepping) / 1e6f - stepMillis) * 0.1f;
            time += seconds;
        }
        driver.refreshPhysicsPose();
        if (!paused) {
            keep(driver);
        }
    }

    /**
     * A step that Box3D refused (its own state gone bad — a body flung to no number at all): the simulation stopped and the
     * reason kept for the status bar, the game left running. False when it was refused.
     */
    private boolean safely(Runnable step) {
        try {
            step.run();
            return true;
        } catch (Box3DException refused) {
            EntityStudio.LOGGER.error(
                    "[es] the physics asset editor's simulation stopped: {}", refused.getMessage(), refused);
            stop();
            failure = refused.getMessage();
            return false;
        }
    }

    /** Why the last simulation stopped by itself, or null — cleared by the next start. */
    @Nullable
    public String failure() {
        return failure;
    }

    /**
     * What is asked of the bodies before they step: the constraint profile picked now (UE switches at once), the options,
     * the animation profile's pulls or the pull back, the hand's holds.
     */
    private void prepareTick(PoseSourceComponent driver) {
        if (inNode) {
            RigidBodySimulation running = node.simulation();
            if (running != null) {
                running.setSimulatingOnly(nodeScope);
                running.setConstraintProfile(state.constraintProfile());
                running.setFloor(floor() ? 0 : Float.NaN);
                running.keepInput(true);
            }
            withBodies(this::keepHolds);
            withBodies(this::pullBack);
            return;
        }
        PoseSourcePhysics physics = driver.physics();
        if (!Objects.equals(appliedProfile, state.constraintProfile())) {
            appliedProfile = state.constraintProfile();
            physics.setConstraintProfileForAll(appliedProfile, true);
            physics.wakeAllRigidBodies();
        }
        physics.setUpdateJointsFromAnimation(OPTIONS.updateJointsFromAnimation);
        // the pulls are the editor's own, as UE's PhAT has a physical animation component of its own
        String profile = state.animationProfile();
        physics.forEachBoneBelow(
                null,
                true,
                bone -> physics.setPhysicalAnimation(
                        this,
                        bone,
                        pullingBack
                                ? PULL_BACK
                                : profile == null ? null : physics.physicalAnimationProfile(bone, profile),
                        1));
        PhysicsAssetInstance running = physics.instance();
        if (running != null) {
            keepHolds(running);
        }
    }

    /**
     * {@code action} on the running bodies with their world held — the editor's scene's, or the node's between its
     * evaluations. False, with nothing done, while there are none.
     */
    public boolean withBodies(Consumer<PhysicsAssetInstance> action) {
        if (inNode) {
            RigidBodySimulation running = node.simulation();
            return running != null && running.inWorld(action);
        }
        PhysicsAssetInstance running =
                simulated == null ? null : simulated.physics().instance();
        if (running == null) {
            return false;
        }
        action.accept(running);
        return true;
    }

    /** How far the bodies are drawn between their last two steps: the node draws where its last step left them. */
    public float partialTick() {
        return scene != null ? scene.partialTick() : 1;
    }

    /**
     * Where the animation has the bones, model space — what the node was handed, or the pose source's animation; null
     * when there is none to read.
     */
    @Nullable
    public ModelPose animationTarget() {
        PoseSourceComponent driver = simulated;
        Skeleton skeleton = driver == null ? null : driver.poseSkeleton();
        if (skeleton == null) {
            return null;
        }
        ModelPose target = new ModelPose(skeleton.jointCount());
        if (inNode) {
            RigidBodySimulation running = node.simulation();
            return running != null && running.input(target) ? target : null;
        }
        LocalPose local = driver.animationPose();
        if (local == null || local.size() != skeleton.jointCount()) {
            return null;
        }
        target.computeFrom(skeleton, local);
        return target;
    }

    // ---- the transport (ours; UE's PhAT has none): pause, a tick at a time, slower or faster, the last 10 s ----

    public boolean isPaused() {
        return paused;
    }

    /** Everything stops where it is — the bodies and the preview's animation with them. */
    public void pause() {
        PoseSourceComponent driver = simulated;
        if (paused || driver == null) {
            return;
        }
        paused = true;
        animationWasPlaying = driver instanceof AnimationBlueprintComponent blueprint && blueprint.isPlaying();
        if (driver instanceof AnimationBlueprintComponent blueprint) {
            blueprint.pause();
        }
    }

    /** Live again from where the simulation is — looking back ends; what was looked at was only shown. */
    public void resume() {
        leaveReview();
        if (!paused) {
            return;
        }
        paused = false;
        lastFrame = Util.getNanos();
        if (animationWasPlaying && simulated instanceof AnimationBlueprintComponent blueprint) {
            blueprint.play();
        }
    }

    /**
     * One tick on: while looking back, the next pose kept (now, past the last); paused, one tick simulated, the test
     * motion with it — the preview's animation stays where it was paused, but for the node, which steps with its
     * animation: that goes a tick on too.
     */
    public void stepForward() {
        if (reviewing != null) {
            review(reviewing + PreviewPhysicsScene.TICK);
            return;
        }
        pause();
        PoseSourceComponent driver = simulated;
        if (!isRunning() || driver == null) {
            return;
        }
        prepareTick(driver);
        move(driver, PreviewPhysicsScene.TICK);
        if (inNode) {
            if (driver instanceof AnimationBlueprintComponent blueprint) {
                blueprint.play();
                blueprint.advance(PreviewPhysicsScene.TICK);
                blueprint.pause();
            }
        } else {
            PreviewPhysicsScene stepping = scene;
            if (!safely(stepping::tick)) {
                return;
            }
            driver.refreshPhysicsPose();
        }
        time += PreviewPhysicsScene.TICK;
        keep(driver);
    }

    /** One tick back in what was kept. */
    public void stepBackward() {
        Kept last = history.peekLast();
        if (last != null) {
            review((reviewing != null ? reviewing : last.time) - PreviewPhysicsScene.TICK);
        }
    }

    /**
     * Shows the pose kept at {@code at} (the simulation's own seconds), paused; at the last one or later, now again, still
     * paused. Nothing simulates while looking back.
     */
    public void review(float at) {
        Kept first = history.peekFirst(), last = history.peekLast();
        if (first == null) {
            return;
        }
        pause();
        if (at >= last.time - 1e-4f) {
            leaveReview();
            return;
        }
        if (reviewing == null) {
            ESObject root = simulated == null ? null : simulated.poseRoot();
            if (root != null) {
                liveAt.set(root.transform().localPosition());
                liveTurn.set(root.transform().localRotation());
            }
            reviewedRoot = root;
        }
        reviewing = Math.max(first.time, at);
    }

    /** Now again: the root put back where it is live, before anything reads it. */
    private void leaveReview() {
        if (reviewedRoot != null) {
            reviewedRoot.transform().localPosition(new Vector3f(liveAt));
            reviewedRoot.transform().localRotation(new Quaternionf(liveTurn));
            reviewedRoot = null;
        }
        reviewing = null;
    }

    @Nullable
    public Float reviewing() {
        return reviewing;
    }

    /** The span kept, {@code [first, last]} in the simulation's seconds; null with nothing kept. */
    @Nullable
    public float[] kept() {
        Kept first = history.peekFirst(), last = history.peekLast();
        return first == null ? null : new float[] {first.time, last.time};
    }

    public float rate() {
        return rate;
    }

    /** Slower or faster, the preview's animation alike. */
    public void setRate(float rate) {
        this.rate = Math.max(0.01f, rate);
        animationRate.accept(this.rate);
    }

    private void keep(PoseSourceComponent driver) {
        ModelPose pose = driver.modelPose();
        if (pose == null) {
            return;
        }
        Kept last = history.peekLast();
        if (last != null && last.pose.size() != pose.size()) {
            history.clear();
        } else if (last != null && time - last.time < HISTORY_GAP) {
            return;
        }
        ModelPose copy = new ModelPose(pose.size());
        for (int i = 0; i < pose.size(); i++) {
            copy.matrix(i).set(pose.matrix(i));
        }
        ESObject root = driver.poseRoot();
        history.addLast(new Kept(
                time,
                copy,
                root == null ? new Vector3f() : new Vector3f(root.transform().localPosition()),
                root == null
                        ? new Quaternionf()
                        : new Quaternionf(root.transform().localRotation())));
        while (history.peekFirst().time < time - HISTORY) {
            history.removeFirst();
        }
    }

    /** The pose kept last at or before {@code at}. */
    @Nullable
    private Kept keptAt(float at) {
        Kept found = history.peekFirst();
        for (Kept kept : history) {
            if (kept.time > at) {
                break;
            }
            found = kept;
        }
        return found;
    }

    // ---- the test motion ----

    public Motion motion() {
        return motion;
    }

    /** Which motion, kept for the next session; each starts from where the model stood, none leaves it there. */
    public void setMotion(Motion motion) {
        this.motion = motion;
        EditorPrefs.setChoice(MOTION, motion);
        putDown();
    }

    public static Motion lastMotion() {
        return EditorPrefs.choice(MOTION, Motion.NONE);
    }

    /**
     * The model where the motion has it {@code seconds} on: its pose root moved about where it was put down, turned to face
     * the way it goes. The bodies that follow the animation are taken along by velocity, the simulated ones swung by them;
     * a teleport takes every body along at once.
     */
    private void move(PoseSourceComponent driver, float seconds) {
        ESObject root = driver.poseRoot();
        if (motion == Motion.NONE || root == null) {
            return;
        }
        if (moved != root) {
            moved = root;
            home.set(root.transform().localPosition());
            homeTurn.set(root.transform().localRotation());
            motionTime = 0;
            teleports = 0;
        }
        motionTime += seconds;
        float t = motionTime;
        Vector3f offset = new Vector3f();
        float yaw = 0;
        boolean teleport = false;
        switch (motion) {
            case SWAY -> offset.x = SWAY_REACH * (float) Math.sin(2 * Math.PI * SWAY_HERTZ * t);
            case CIRCLE -> {
                float around = t * WALK / CIRCLE_RADIUS;
                offset.set(
                        CIRCLE_RADIUS * ((float) Math.cos(around) - 1), 0, -CIRCLE_RADIUS * (float) Math.sin(around));
                // facing the way it walks: its front, −z, at the start, round to the left
                yaw = around;
            }
            case RUN -> {
                float omega = SPRINT / RUN_HALF;
                offset.z = -RUN_HALF * (float) Math.sin(omega * t);
                float along = (float) Math.cos(omega * t);
                // forward (−z, its front) while going forward, turning round through a quarter as it stops at each end
                yaw = (float) (Math.PI / 2 * (1 - Math.max(-1, Math.min(1, along / 0.2f))));
            }
            case JUMP -> {
                float airtime = 2 * JUMP_SPEED / -LevelPhysics.GRAVITY;
                float phase = t % EVERY;
                if (phase < airtime) {
                    offset.y = JUMP_SPEED * phase + LevelPhysics.GRAVITY / 2 * phase * phase;
                }
            }
            case TURN -> {
                int turns = (int) (t / EVERY);
                float into = Math.min(1, (t % EVERY) / TURN_TIME);
                yaw = (float) (Math.PI * (turns + into * into * (3 - 2 * into)));
            }
            case TELEPORT -> {
                int now = (int) (t / EVERY);
                offset.x = now % 2 == 1 ? TELEPORT_REACH : 0;
                teleport = now != teleports;
                teleports = now;
            }
            default -> {}
        }
        Matrix4d before = new Matrix4d(root.transform().localToWorld());
        root.transform().localPosition(new Vector3f(home).add(offset));
        root.transform().localRotation(new Quaternionf().rotationY(yaw).mul(homeTurn));
        if (teleport) {
            teleported(driver, before);
        }
    }

    /**
     * The model jumped from {@code before}: every body taken along at once, as UE's teleport takes them — the pose
     * source's now; the node's at its next evaluation (UE's {@code ResetDynamics(TeleportPhysics)}), the pins held where
     * the bodies are after it.
     */
    private void teleported(PoseSourceComponent driver, Matrix4d before) {
        if (inNode) {
            if (driver instanceof AnimationBlueprintComponent blueprint) {
                blueprint.resetAnimInstanceDynamics(RigidBodyTeleportType.TeleportPhysics);
            }
            repinAfterFrame = true;
        } else {
            driver.physics().teleport(before);
            repin();
        }
    }

    /**
     * A teleport took every body along: each pin holds its body where it is now, else it would drag it back across the
     * teleport. A grab is the hand's and stays with the cursor.
     */
    private void repin() {
        withBodies(running -> {
            for (var entry : pins.entrySet()) {
                Body body = simulatingBody(running, entry.getKey());
                if (body != null) {
                    entry.getValue().grab(body, body.position(new Vector3d()), body.rotation(new Quaternionf()), true);
                }
            }
        });
    }

    /** The model back where it stood before the motion — at once, the bodies taken along as a teleport takes them. */
    private void putDown() {
        ESObject root = moved;
        moved = null;
        if (root == null) {
            return;
        }
        Matrix4d before = new Matrix4d(root.transform().localToWorld());
        root.transform().localPosition(new Vector3f(home));
        root.transform().localRotation(new Quaternionf(homeTurn));
        if (simulated != null) {
            teleported(simulated, before);
        }
    }

    // ---- the hand's tools (UE's sim interaction, PhysicsAssetSimInteraction.cpp, and ours) ----

    /** The body on {@code bone} while it simulates, else null: what the hand can move. */
    @Nullable
    private static Body simulatingBody(PhysicsAssetInstance running, @Nullable String bone) {
        int index = bone == null ? -1 : running.indexOf(bone);
        return index < 0 || !running.isSimulating(index) ? null : running.body(index);
    }

    /**
     * UE's Ctrl + left click: an impulse along the view at the point clicked, {@link SimulationOptions#pokeStrength} strong
     * — on the pose source, or on the node's body (UE's {@code AddImpulseAtLocation} on its Rigid Body node).
     */
    public void poke(String bone, Vector3dc at, Vector3fc direction) {
        if (simulated == null) {
            return;
        }
        Vector3f impulse = new Vector3f(direction).normalize().mul(OPTIONS.pokeStrength);
        if (!inNode) {
            simulated.physics().addImpulseAtLocation(impulse, at, bone);
            return;
        }
        withBodies(running -> {
            Body body = simulatingBody(running, bone);
            if (body != null) {
                body.applyLinearImpulse(impulse.x, impulse.y, impulse.z, at.x(), at.y(), at.z());
            }
        });
    }

    /**
     * UE's Ctrl + right drag: the body held at the point clicked on the editor's spring ({@link SimulationOptions}' handle
     * numbers), its turn held too; the drag moves the point across the view, the wheel along it.
     */
    public boolean grab(String bone, Vector3dc at, Vector3fc forward, float distance) {
        releaseGrab();
        withBodies(running -> {
            Body body = simulatingBody(running, bone);
            PhysicsScene in = sceneOfHands();
            if (body != null && in != null) {
                grab = handle(in, true);
                grab.grab(body, at, new Quaternionf(), true);
            }
        });
        if (grab == null) {
            return false;
        }
        grabbedBone = bone;
        grabAt.set(at);
        grabForward.set(forward).normalize();
        grabPush = 0;
        grabMinPush = MIN_HOLD_DISTANCE - distance;
        return true;
    }

    /** The grab moved to where the ray from the eye crosses the plane it is held in. */
    public void dragGrab(Vector3fc eye, Vector3fc direction) {
        if (grab == null) {
            return;
        }
        Vector3d plane = new Vector3d(grabForward).mul(grabPush).add(grabAt);
        float facing = grabForward.dot(direction);
        if (Math.abs(facing) < 1e-6f) {
            return;
        }
        double t = (grabForward.x * (plane.x - eye.x())
                        + grabForward.y * (plane.y - eye.y())
                        + grabForward.z * (plane.z - eye.z()))
                / facing;
        grab.setTargetLocation(new Vector3d(direction).mul(t).add(eye.x(), eye.y(), eye.z()));
    }

    /** UE's wheel while grabbing: a notch away from the eye or toward it, never nearer than 10 cm. */
    public void pushGrab(int notches, Vector3fc eye, Vector3fc direction) {
        if (grab != null) {
            grabPush = Math.max(grabMinPush, grabPush + notches * HOLD_DISTANCE_STEP);
            dragGrab(eye, direction);
        }
    }

    public void releaseGrab() {
        if (grab != null) {
            PhysicsHandle letGo = grab;
            held(letGo::release);
            grab = null;
        }
        grabbedBone = null;
    }

    public boolean isGrabbing() {
        return grab != null && grab.grabbed() != null;
    }

    @Nullable
    public String grabbedBone() {
        return isGrabbing() ? grabbedBone : null;
    }

    @Nullable
    public PhysicsHandle grabHandle() {
        return isGrabbing() ? grab : null;
    }

    /** Ours: the body held still where it is now — or let go again. Only a body that simulates. */
    public void togglePin(String bone) {
        PhysicsHandle pinned = pins.remove(bone);
        if (pinned != null) {
            held(pinned::release);
            return;
        }
        withBodies(running -> {
            Body body = simulatingBody(running, bone);
            PhysicsScene in = sceneOfHands();
            if (body != null && in != null) {
                PhysicsHandle pin = handle(in, false);
                pin.grab(body, body.position(new Vector3d()), body.rotation(new Quaternionf()), true);
                pins.put(bone, pin);
            }
        });
    }

    public Set<String> pinned() {
        return pins.keySet();
    }

    public void releasePins() {
        for (PhysicsHandle pin : pins.values()) {
            held(pin::release);
        }
        pins.clear();
    }

    @Nullable
    public PhysicsHandle pin(String bone) {
        return pins.get(bone);
    }

    /** Ours: while on, every body pulled back toward where the animation has it; off, the profile being edited again. */
    public void setPullingBack(boolean pulling) {
        pullingBack = pulling && isRunning();
        if (!pullingBack) {
            releasePulls();
        }
    }

    public boolean isPullingBack() {
        return pullingBack;
    }

    /**
     * The pull back in the node, which has no physical animation (UE's Rigid Body node takes none): each simulated body
     * held by the same springs on where the animation has its bone, the target moved there every frame.
     */
    private void pullBack(PhysicsAssetInstance running) {
        RigidBodySimulation in = node.simulation();
        ModelPose target = pullingBack ? animationTarget() : null;
        if (in == null || target == null) {
            releasePulls();
            return;
        }
        Matrix4d rig = in.modelToWorld(new Matrix4d());
        Matrix4d bone = new Matrix4d();
        Vector3d at = new Vector3d();
        Quaternionf turn = new Quaternionf();
        for (int i = 0; i < running.bodyCount(); i++) {
            String name = running.bodySource(i).bone;
            Body body = simulatingBody(running, name);
            PhysicsHandle pull = pulls.get(name);
            if (body == null) {
                if (pull != null) {
                    pull.release();
                    pulls.remove(name);
                }
                continue;
            }
            if (pull == null || pull.grabbed() != body) {
                // made again on the simulation stepping now: the bodies were made again, perhaps by another one
                if (pull != null) {
                    pull.release();
                }
                pull = handle(in.participants(), true);
                pull.interpolateTarget = false;
                pull.linearStiffness = pull.angularStiffness = PULL_BACK.position.springConstant();
                pull.linearDamping = pull.angularDamping = PULL_BACK.position.damperConstant();
                pull.grab(body, body.position(new Vector3d()), body.rotation(new Quaternionf()), true);
                pulls.put(name, pull);
            }
            rig.mul(bone.set(target.matrix(running.boneOf(i))), bone);
            pull.setTargetLocation(bone.getTranslation(at));
            pull.setTargetRotation(Rotations.of(bone, turn));
        }
    }

    private void releasePulls() {
        for (PhysicsHandle pull : pulls.values()) {
            held(pull::release);
        }
        pulls.clear();
    }

    /** What the hand's handles step in: the editor's scene, or the node's frames. */
    @Nullable
    private PhysicsScene sceneOfHands() {
        if (!inNode) {
            return scene;
        }
        RigidBodySimulation running = node.simulation();
        return running == null ? null : running.participants();
    }

    /** {@code action} on a handle's bodies with their world held — in the node only between its evaluations. */
    private void held(Runnable action) {
        if (!withBodies(running -> action.run())) {
            // no bodies, no world: what the handle held went with it — a node's world is closed by the time its
            // bodies are gone, so nothing is left to race
            action.run();
        }
    }

    /** A grab on the editor's spring, or a pin tied rigidly. */
    private static PhysicsHandle handle(PhysicsScene in, boolean soft) {
        PhysicsHandle handle = new PhysicsHandle(in);
        handle.softLinearConstraint = soft;
        handle.softAngularConstraint = soft;
        handle.linearStiffness = OPTIONS.handleLinearStiffness;
        handle.linearDamping = OPTIONS.handleLinearDamping;
        handle.angularStiffness = OPTIONS.handleAngularStiffness;
        handle.angularDamping = OPTIONS.handleAngularDamping;
        handle.interpolationSpeed = OPTIONS.interpolationSpeed;
        return handle;
    }

    /**
     * Bodies made again (an edit, a new model) are new bodies: the grab lets go, as UE's would of a body that went; a pin
     * holds the new one where it is now. One that stopped simulating is let go.
     */
    private void keepHolds(PhysicsAssetInstance running) {
        if (grab != null && (grab.grabbed() == null || simulatingBody(running, grabbedBone) != grab.grabbed())) {
            grab.release();
            grab = null;
            grabbedBone = null;
        }
        PhysicsScene in = sceneOfHands();
        for (var it = pins.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            Body body = simulatingBody(running, entry.getKey());
            if (body == null || in == null) {
                entry.getValue().release();
                it.remove();
            } else if (entry.getValue().grabbed() != body) {
                // made again on what steps now: the node's simulation may be another one since
                entry.getValue().release();
                PhysicsHandle pin = handle(in, false);
                pin.grab(body, body.position(new Vector3d()), body.rotation(new Quaternionf()), true);
                entry.setValue(pin);
            }
        }
    }

    // ---- the options ----

    /** UE's No Gravity Simulation, the other way round. */
    public static boolean gravity() {
        return EditorPrefs.flag(GRAVITY, true);
    }

    public void setGravity(boolean on) {
        EditorPrefs.setFlag(GRAVITY, on);
        optionsChanged();
    }

    /** UE's Enable Floor Collisions. */
    public static boolean floor() {
        return EditorPrefs.flag(FLOOR, true);
    }

    /** The bodies are woken: one asleep on a floor taken away would hang in the air. The node's takes it next frame. */
    public void setFloor(boolean on) {
        EditorPrefs.setFlag(FLOOR, on);
        if (scene != null) {
            scene.setFloor(on, 0);
        }
        if (simulated != null && !inNode) {
            simulated.physics().wakeAllRigidBodies();
        }
    }

    /**
     * The options were changed: kept, and taken on by what runs at once — gravity, the blend weight as {@link #retype} takes
     * it (UE sets it each tick, World with every body only: a weight of 0 turns the Default bodies off), the grab's spring;
     * the rest is read each frame — the node's gravity too.
     */
    public void optionsChanged() {
        OPTIONS.save();
        if (scene != null) {
            // Box3D only stores a new gravity: a body asleep stays where it is unless woken (UE wakes it)
            scene.setGravity(OPTIONS.gravity(gravity()));
            if (simulated != null) {
                simulated.physics().wakeAllRigidBodies();
            }
        }
        if (simulated != null && scene != null) {
            retype(simulated.physics());
        }
        if (grab != null) {
            PhysicsHandle grabbing = grab;
            grabbing.linearStiffness = OPTIONS.handleLinearStiffness;
            grabbing.linearDamping = OPTIONS.handleLinearDamping;
            grabbing.angularStiffness = OPTIONS.handleAngularStiffness;
            grabbing.angularDamping = OPTIONS.handleAngularDamping;
            grabbing.interpolationSpeed = OPTIONS.interpolationSpeed;
            held(grabbing::updateDriveSettings);
        }
    }

    /** Which the next Simulate runs: all, or the selected (UE's radio in the Simulate menu). */
    public static Scope lastScope() {
        return EditorPrefs.flag(SELECTED, false) ? Scope.SELECTED : Scope.ALL;
    }

    public static void setLastScope(Scope scope) {
        EditorPrefs.setFlag(SELECTED, scope == Scope.SELECTED);
    }

    @Nullable
    public PreviewPhysicsScene scene() {
        return scene;
    }

    private static PhysicalAnimationSettings pullBack() {
        PhysicalAnimationSettings settings = new PhysicalAnimationSettings();
        settings.local = false;
        settings.orientation.frequency = 4;
        settings.position.frequency = 4;
        return settings;
    }
}
