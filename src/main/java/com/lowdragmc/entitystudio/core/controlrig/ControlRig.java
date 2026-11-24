package com.lowdragmc.entitystudio.core.controlrig;

import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigVmException;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * One running rig: its own hierarchy, its own logic and variables, and the clock and queue that drive them.
 *
 * <p><b>A frame.</b> The host writes the incoming pose into the bones ({@link RigPoseMapping}), sets what it wants
 * set (variables, control values, the time step, where the rig stands), calls {@link #evaluate}, and reads the bones
 * back. Evaluating runs the event queue: the construction first if one is due, then by default
 * {@link RigEvents#FORWARDS_SOLVE} with its pre and post events around it.
 *
 * <p><b>What lasts.</b> Control values, null transforms, variables and whatever the logic remembers last from frame
 * to frame. Bones do not: a host resets them and writes the incoming pose over them every frame. A construction
 * starts from the rig's hierarchy as authored, so what an earlier construction added is gone, and so is every
 * current transform unless the host asks for them to be kept.
 *
 * <p>Not thread-safe. A rig belongs to whoever evaluates it; set its inputs from that same thread, or before
 * handing it over.
 *
 * @implNote Unreal's {@code UControlRig}: {@code Evaluate_AnyThread}, {@code Execute}, the event queue of
 *     {@code URigVMHost} and {@code AdaptEventQueueForEvaluate}. One difference in the clock: Unreal adds the time
 *     step to the absolute time at the end of every event of the queue, so a rig with pre and post events runs three
 *     times as fast by that clock; here it is added once an evaluation.
 */
public final class ControlRig {

    /** Told when a control's value is set through the rig rather than by its own logic. */
    @FunctionalInterface
    public interface ControlModifiedListener {
        void onControlModified(ControlRig rig, RigControlElement control, RigControlModifiedContext context);
    }

    /**
     * Told around a construction: as it starts from the rig as authored, before the logic builds anything (initial
     * transforms set then are what it builds from), and once it is done.
     */
    public interface ConstructionListener {
        void preConstruction(ControlRig rig);

        void postConstruction(ControlRig rig);
    }

    private static final String[] DEFAULT_QUEUE = {RigEvents.FORWARDS_SOLVE};

    @Nullable
    private ConstructionListener constructionListener;

    private final ControlRigDefinition definition;
    private final RigHierarchy hierarchy = new RigHierarchy();
    /**
     * What a construction starts from when it is not the definition's hierarchy as it stands: with the bound
     * skeleton's bones imported, or with initial transforms taken from it. Null while the definition's will do.
     */
    @Nullable
    private RigHierarchy baseHierarchy;

    @Nullable
    private Skeleton skeleton;

    private RigLogic logic;
    private final RigVariables variables;
    private final RigContext context;
    private String[] eventQueue = DEFAULT_QUEUE;
    private boolean initRequired = true;
    private boolean constructionRequired = true;
    private boolean keepCurrentTransformsThroughConstruction;

    private static final int KEPT_THROUGH_CONSTRUCTION = RigElementType.BONE.mask
            | RigElementType.CONTROL.mask
            | RigElementType.CURVE.mask
            | RigElementType.SOCKET.mask;

    private boolean failed;
    private boolean evaluating;
    private float deltaTime;
    private float absoluteTime;
    private final List<ControlModifiedListener> controlListeners = new ArrayList<>();
    private final RigControlValue valueScratch = new RigControlValue();
    private final Trs scratch = new Trs();

    @Nullable
    private RigHierarchy keptPose;

    public ControlRig(ControlRigDefinition definition) {
        this.definition = definition;
        this.logic = definition.newLogic();
        this.variables = new RigVariables(definition.variables());
        this.context = new RigContext(this);
        hierarchy.copyFrom(definition.hierarchy());
        hierarchy.setControllerEnabled(false);
    }

    public ControlRigDefinition definition() {
        return definition;
    }

    public RigHierarchy hierarchy() {
        return hierarchy;
    }

    /**
     * What this rig runs: this instance's own, made by the definition. A {@link #requestInit} makes a new one, so
     * this is not kept across one.
     */
    public RigLogic logic() {
        return logic;
    }

    public RigVariables variables() {
        return variables;
    }

    public RigContext context() {
        return context;
    }

    // ------------------------------------------------------------------------------------------------ binding

    /**
     * Tells the rig which skeleton it is working on. A rig that imports its bones on bind takes them from here; the
     * next evaluation constructs again.
     */
    public void bind(Skeleton skeleton) {
        this.skeleton = skeleton;
        if (definition.importBonesOnBind()) {
            RigHierarchy base = privateBase();
            base.controller().importBones(skeleton, true);
            base.setControllerEnabled(false);
        }
        requestInit();
    }

    /**
     * Takes the initial transform of every bone the skeleton also has from the skeleton's reference pose, in place
     * of the rig's own: for a rig authored on one character and run on another of different proportions.
     *
     * @implNote Unreal's {@code SetBoneInitialTransformsFromSkeletalMesh} (the node's "Set Initial Transforms From
     *     Mesh").
     */
    public void setInitialTransformsFromSkeleton(Skeleton skeleton) {
        RigHierarchy base = privateBase();
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        Trs local = new Trs();
        for (int joint = 0; joint < skeleton.jointCount(); joint++) {
            RigBoneElement bone = base.findBone(skeleton.joint(joint).name());
            if (bone == null) {
                continue;
            }
            local.translation.set(bind.tx(joint), bind.ty(joint), bind.tz(joint));
            local.rotation.set(bind.rx(joint), bind.ry(joint), bind.rz(joint), bind.rw(joint));
            local.scale.set(bind.sx(joint), bind.sy(joint), bind.sz(joint));
            base.setInitialLocalTransform(bone, local, true);
            base.setLocalTransform(bone, local, true);
        }
        requestConstruction();
    }

    /** The skeleton the rig was last told it is working on ({@link #bind}), or null. */
    @Nullable
    public Skeleton skeleton() {
        return skeleton;
    }

    /**
     * Puts the rig's elements back as its construction found them: whatever the construction has made or changed
     * since is gone, and every element held from before is no longer the rig's. For a construction to call.
     *
     * @implNote Unreal's {@code URigHierarchy::ResetToDefault}, the Reset Hierarchy node.
     */
    public void resetHierarchy() {
        boolean enabled = hierarchy.isControllerEnabled();
        hierarchy.copyFrom(constructionBase());
        hierarchy.resetPoseToInitial(RigElementType.ALL);
        hierarchy.updateReferences();
        hierarchy.setControllerEnabled(enabled);
    }

    /** How many more elements the construction may make ({@link ControlRigDefinition#proceduralElementLimit}). */
    public int proceduralElementsLeft() {
        return constructionBase().size() + definition.proceduralElementLimit() - hierarchy.size();
    }

    private RigHierarchy constructionBase() {
        return baseHierarchy != null ? baseHierarchy : definition.hierarchy();
    }

    private RigHierarchy privateBase() {
        if (baseHierarchy == null) {
            baseHierarchy = new RigHierarchy();
            baseHierarchy.copyFrom(definition.hierarchy());
        }
        baseHierarchy.setControllerEnabled(true);
        return baseHierarchy;
    }

    // -------------------------------------------------------------------------------------------- time, queue

    /** The time step the next evaluation sees. Spent by that evaluation: a second one without a step sees zero. */
    public void setDeltaTime(float seconds) {
        deltaTime = seconds;
    }

    public float absoluteTime() {
        return absoluteTime;
    }

    /** What each evaluation runs. Null or empty puts back the default, {@link RigEvents#FORWARDS_SOLVE} alone. */
    public void setEventQueue(String... events) {
        eventQueue = events == null || events.length == 0 ? DEFAULT_QUEUE : events.clone();
    }

    public String[] eventQueue() {
        return eventQueue.clone();
    }

    /** Whether the rig's logic does anything on {@code event}. */
    public boolean supportsEvent(String event) {
        return logic.supports(event);
    }

    /**
     * Starts the rig over at the next evaluation: its own variables back to their defaults, the clock to zero, the
     * logic made anew (so everything it remembered is gone), and a construction. The public variables keep what the
     * host set them to ({@link RigVariables#resetLocals}).
     */
    public void requestInit() {
        initRequired = true;
        constructionRequired = true;
        // asked to start over, it is not stopped any more: a host that skips a stopped rig would otherwise never
        // run the evaluation that starts it
        failed = false;
    }

    /** Runs the construction again at the next evaluation. */
    public void requestConstruction() {
        constructionRequired = true;
    }

    public boolean isConstructionRequired() {
        return constructionRequired;
    }

    /**
     * Whether a construction leaves the current values of bones, controls, curves and sockets as it found them, for
     * the ones still there afterwards: what a host or an animator has put in them. A host turns it on when it has
     * already written this frame's pose in, or when what was set on the rig is to last through its starting over.
     *
     * <p>Not nulls and not a control's offset: where those are is what a construction is for.
     *
     * @implNote Unreal's {@code bResetCurrentTransformsAfterConstruction}, over
     *     {@code ERigElementType::ToResetAfterConstructionEvent}.
     */
    public void setKeepCurrentTransformsThroughConstruction(boolean keep) {
        keepCurrentTransformsThroughConstruction = keep;
    }

    /** Who is told around each construction; null for nobody. Called on whatever thread constructs. */
    public void setConstructionListener(@Nullable ConstructionListener listener) {
        constructionListener = listener;
    }

    /** Whether the rig's logic threw. It stays stopped until {@link #requestInit}; the message is in the context. */
    public boolean hasFailed() {
        return failed;
    }

    // ----------------------------------------------------------------------------------------------- evaluate

    /** Runs the event queue once. */
    public void evaluate() {
        if (evaluating) {
            context.report(RigContext.Severity.ERROR, "the rig was evaluated from inside its own evaluation");
            return;
        }
        evaluating = true;
        try {
            context.draw().reset();
            if (initRequired) {
                initialise();
            }
            logic.beginEvaluation();
            hierarchy.updateReferences();
            if (constructionRequired) {
                construct();
            }
            for (String event : eventQueue) {
                if (RigEvents.FORWARDS_SOLVE.equals(event)) {
                    if (context.interacting) {
                        run(RigEvents.INTERACTION);
                    }
                    run(RigEvents.PRE_FORWARDS_SOLVE);
                    run(RigEvents.FORWARDS_SOLVE);
                    run(RigEvents.POST_FORWARDS_SOLVE);
                } else if (RigEvents.CONSTRUCTION.equals(event)) {
                    construct();
                } else {
                    run(event);
                }
            }
            context.interactionJustBegan = false;
            absoluteTime += deltaTime;
            deltaTime = 0f;
        } finally {
            evaluating = false;
        }
    }

    /**
     * Runs one event now, outside the queue: a backwards solve to bake with, an event of the rig's own. A
     * construction that is due runs first.
     *
     * @return whether the rig has that event
     */
    public boolean execute(String event) {
        if (evaluating) {
            context.report(RigContext.Severity.ERROR, "the rig was executed from inside its own evaluation");
            return false;
        }
        evaluating = true;
        try {
            if (initRequired) {
                initialise();
            }
            logic.beginEvaluation();
            if (RigEvents.CONSTRUCTION.equals(event)) {
                // asked for by name, it runs once, due or not
                construct();
                return true;
            }
            if (constructionRequired) {
                construct();
            }
            return run(event);
        } finally {
            evaluating = false;
        }
    }

    /**
     * Runs the construction now if one is due: for a host that has to know the rig's bones before it evaluates, to
     * match a pose to them.
     *
     * @return whether it ran
     */
    public boolean constructIfRequired() {
        if (!initRequired && !constructionRequired) {
            return false;
        }
        execute(RigEvents.CONSTRUCTION);
        return true;
    }

    private void initialise() {
        initRequired = false;
        failed = false;
        absoluteTime = 0f;
        variables.resetLocals();
        RigLogic before = logic;
        logic = definition.newLogic();
        // Whoever was watching the logic there was goes on watching the one there is: the two are of the same
        // definition, and a rig starts over the first time it is evaluated, which is after anyone has had the
        // chance to start watching it.
        if (before instanceof RigGraphLogic watched
                && logic instanceof RigGraphLogic fresh
                && watched.debug() != null
                && watched.program() == fresh.program()) {
            fresh.setDebug(watched.debug());
        }
        context.clearMessages();
    }

    private void construct() {
        if (logic.isHalted()) {
            // stopped by whoever is watching, earlier in this evaluation: nothing more runs, and what the rig has
            // of itself so far is what is to be looked at, not taken down to be put up again
            return;
        }
        constructionRequired = false;
        if (keepCurrentTransformsThroughConstruction) {
            if (keptPose == null) {
                keptPose = new RigHierarchy();
            }
            keptPose.copyFrom(hierarchy);
        }
        RigHierarchy base = constructionBase();
        hierarchy.copyFrom(base);
        hierarchy.resetPoseToInitial(RigElementType.ALL);
        hierarchy.updateReferences();
        ConstructionListener listener = constructionListener;
        if (listener != null) {
            listener.preConstruction(this);
        }
        hierarchy.setControllerEnabled(true);
        try {
            run(RigEvents.CONSTRUCTION);
            run(RigEvents.POST_CONSTRUCTION);
        } finally {
            hierarchy.controller().setCurrentInstruction(-1);
            hierarchy.setControllerEnabled(false);
        }
        if (hierarchy.size() > base.size() + definition.proceduralElementLimit()) {
            context.report(
                    RigContext.Severity.ERROR,
                    "the construction added more than " + definition.proceduralElementLimit() + " elements");
        }
        if (keepCurrentTransformsThroughConstruction && keptPose != null) {
            hierarchy.restoreCurrentValues(keptPose, KEPT_THROUGH_CONSTRUCTION);
        }
        if (listener != null) {
            listener.postConstruction(this);
        }
        if (logic.isHalted()) {
            // Somebody watching stopped the rig partway through putting itself together. It is put together again
            // on every evaluation for as long as it is stopped there: a stop is the rig run from the top and
            // stopped at the same place each time, and a rig left half built would be solved as if it were whole.
            constructionRequired = true;
        }
    }

    private boolean run(String event) {
        if (failed || logic.isHalted() || !logic.supports(event)) {
            return false;
        }
        context.event = event;
        context.deltaTime = deltaTime;
        context.absoluteTime = absoluteTime;
        context.framesPerSecond = deltaTime > 1e-6f ? 1f / deltaTime : 60f;
        try {
            switch (event) {
                case RigEvents.CONSTRUCTION -> logic.construction(context);
                case RigEvents.POST_CONSTRUCTION -> logic.postConstruction(context);
                case RigEvents.PRE_FORWARDS_SOLVE -> logic.preForwardsSolve(context);
                case RigEvents.FORWARDS_SOLVE -> logic.forwardsSolve(context);
                case RigEvents.POST_FORWARDS_SOLVE -> logic.postForwardsSolve(context);
                case RigEvents.BACKWARDS_SOLVE -> logic.backwardsSolve(context);
                case RigEvents.INTERACTION -> logic.interaction(context);
                default -> {
                    return logic.userEvent(event, context);
                }
            }
            return true;
        } catch (RuntimeException thrown) {
            // one broken rig must not take the frame down with it, nor say so sixty times a second
            failed = true;
            // a graph's run that broke knows the instruction it broke at, watched or not
            context.report(
                    RigContext.Severity.ERROR,
                    event + " threw " + thrown,
                    thrown instanceof RigVmException broke ? broke.instruction() : -1);
            return false;
        }
    }

    // ----------------------------------------------------------------------------------------------- controls

    public void addControlModifiedListener(ControlModifiedListener listener) {
        controlListeners.add(listener);
    }

    public void removeControlModifiedListener(ControlModifiedListener listener) {
        controlListeners.remove(listener);
    }

    /**
     * Sets a control's value from outside the rig: an animator's drag, a script, a keyframe being applied. Clamped by
     * the control's limits. Stays set until something sets it again.
     *
     * @param modified who is told and how: null tells nobody, which is what a host feeding values every frame wants
     */
    public void setControlValue(
            RigControlElement control, RigControlValue value, @Nullable RigControlModifiedContext modified) {
        hierarchy.setControlValue(control, value, RigControlValueType.CURRENT);
        if (modified != null) {
            for (int i = 0, n = controlListeners.size(); i < n; i++) {
                controlListeners.get(i).onControlModified(this, control, modified);
            }
        }
    }

    public RigControlValue getControlValue(RigControlElement control, RigControlValue dest) {
        return hierarchy.getControlValue(control, RigControlValueType.CURRENT, dest);
    }

    /**
     * Puts a control at a place in rig space, as a drag does: the place is turned into the value that gives it,
     * which the control's limits may clamp.
     */
    public void setControlGlobalTransform(
            RigControlElement control, Trs global, @Nullable RigControlModifiedContext modified) {
        hierarchy.setGlobalTransform(control, global, true);
        if (modified != null) {
            for (int i = 0, n = controlListeners.size(); i < n; i++) {
                controlListeners.get(i).onControlModified(this, control, modified);
            }
        }
    }

    /** {@link #setControlValue} for a control found by name; false when there is none. */
    public boolean setControlFloat(String name, float value) {
        RigControlElement control = hierarchy.findControl(name);
        if (control == null) {
            return false;
        }
        setControlValue(
                control,
                valueScratch.setIdentity(control.settings().controlType).setFloat(value),
                null);
        return true;
    }

    public boolean setControlBool(String name, boolean value) {
        RigControlElement control = hierarchy.findControl(name);
        if (control == null) {
            return false;
        }
        setControlValue(
                control,
                valueScratch.setIdentity(control.settings().controlType).setBool(value),
                null);
        return true;
    }

    /** Sets a position, scale or rotator (Euler degrees) control found by name. */
    public boolean setControlVector(String name, float x, float y, float z) {
        RigControlElement control = hierarchy.findControl(name);
        if (control == null) {
            return false;
        }
        setControlValue(
                control,
                valueScratch.setIdentity(control.settings().controlType).setVector(x, y, z),
                null);
        return true;
    }

    /** Sets a transform control found by name to a local transform (its value). */
    public boolean setControlTransform(String name, Trs value) {
        RigControlElement control = hierarchy.findControl(name);
        if (control == null) {
            return false;
        }
        valueScratch.setIdentity(control.settings().controlType);
        valueScratch.fromTransform(
                value,
                control.settings().controlType,
                control.settings().primaryAxis,
                control.settings().rotationOrder());
        setControlValue(control, valueScratch, null);
        return true;
    }

    public float getControlFloat(String name, float fallback) {
        RigControlElement control = hierarchy.findControl(name);
        return control == null
                ? fallback
                : getControlValue(control, valueScratch).getFloat();
    }

    /** A control's place in rig space; false when there is no such control. */
    public boolean getControlGlobalTransform(String name, Trs dest) {
        RigControlElement control = hierarchy.findControl(name);
        if (control == null) {
            return false;
        }
        hierarchy.getTransform(control, RigTransformType.CURRENT_GLOBAL, dest);
        return true;
    }

    // -------------------------------------------------------------------------------------------- interaction

    /**
     * Says a control is being dragged, which adds the {@link RigEvents#INTERACTION} event to each evaluation until
     * {@link #endInteraction}.
     */
    public void beginInteraction() {
        if (!context.interacting) {
            context.interacting = true;
            context.interactionJustBegan = true;
        }
    }

    public void endInteraction() {
        context.interacting = false;
        context.interactionJustBegan = false;
    }
}
