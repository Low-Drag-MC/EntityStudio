package com.lowdragmc.entitystudio.core.animgraph.nodes;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.control.AlphaSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.ControlRigBindings;
import com.lowdragmc.entitystudio.core.animgraph.control.ControlRigNodeSettings;
import com.lowdragmc.entitystudio.core.animgraph.control.SkeletalControlAlpha;
import com.lowdragmc.entitystudio.core.controlrig.ControlRig;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigPoseMapping;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.RigWorld;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigCurveElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;
import org.joml.Vector2f;
import org.joml.Vector3f;

/**
 * Runs a Control Rig on the pose flowing through: the pose goes into the rig's bones, the rig solves, the bones come
 * back out.
 *
 * <p>Not a {@link SkeletalControlNode}, though it borrows that node's alpha settings and pins so the two read the
 * same to an author: a rig keeps its own hierarchy and derives its own rig-space transforms as it needs them, and has
 * no use for the model-space pose that base class composes for every control each frame. Unreal's node is not a
 * skeletal control either.
 *
 * <p>Which rig, where the rig stands and what it may ask of the world are not things an evaluation on a worker can
 * find out, so the host hands them over on the game thread before each frame ({@link #preUpdate}). The rig instance
 * is made there too.
 *
 * <p>Besides the pose, the node carries across what its {@link ControlRigBindings} name: pins of the graph into
 * variables and controls of the rig, and curves both ways. The rig's own curves go both ways as well: each takes the
 * value the graph has for a curve of its name before the rig runs, and one the rig wrote goes back to the graph.
 *
 * <p>At an alpha below one the rig's result is blended with the incoming pose bone by bone in local space, which for
 * a single bone is exactly what Unreal's node arrives at by turning the result into an additive pose over its input
 * and accumulating that by the alpha. At an alpha of nothing, and past the LOD threshold, the rig does not run at
 * all, so anything it simulates stands still meanwhile; Unreal's does the same and says so.
 *
 * @implNote Unreal's {@code FAnimNode_ControlRig} / {@code FAnimNode_ControlRigBase}. One difference in timing: a
 *     curve the rig writes reaches the graph on the next frame. Curves here are summed while the graph updates and
 *     the rig runs after that, while the pose is worked out; Unreal's are part of the pose and are written with it.
 */
public final class ControlRigNode extends AnimNode {

    private final AnimNode source;
    private final SkeletalControlAlpha alpha;
    private final ValuePin alphaPin;
    private final ValuePin enabledPin;
    private final ControlRigNodeSettings settings;
    private final ControlRigBindings bindings;
    private final String rigRef;
    /** The reference lane the Control Rig pin reads, or {@code -1} when it is not wired. */
    private final int rigRefLane;

    public ControlRigNode(
            SkeletalControlNode.Links links,
            ControlRigNodeSettings settings,
            String rigRef,
            int rigRefLane,
            int stateSlot) {
        this(links, settings, ControlRigBindings.NONE, rigRef, rigRefLane, stateSlot);
    }

    public ControlRigNode(
            SkeletalControlNode.Links links,
            ControlRigNodeSettings settings,
            ControlRigBindings bindings,
            String rigRef,
            int rigRefLane,
            int stateSlot) {
        super(stateSlot);
        this.source = links.source();
        this.alpha = links.alpha();
        this.alphaPin = links.alphaPin();
        this.enabledPin = links.enabledPin();
        this.settings = settings;
        this.bindings = bindings;
        this.rigRef = rigRef;
        this.rigRefLane = rigRefLane;
    }

    /** What the node keeps per graph instance. */
    public static final class State {
        final AlphaSettings.State alphaState = new AlphaSettings.State();
        float actualAlpha;
        float deltaSeconds;
        boolean evaluated;
        int messagesSeen;

        @Nullable
        ControlRigDefinition definition;

        @Nullable
        ControlRig rig;

        final RigPoseMapping mapping = new RigPoseMapping();
        final LocalPose saved;
        final Trs rigToWorld = new Trs();
        RigWorld world = RigWorld.NONE;

        // ---- the bindings, against the rig being run (see resolve)
        @Nullable
        ControlRig resolvedFor;

        int resolvedTopology = -1;
        /** Three numbers a pin, as last evaluated. */
        final float[] pinValues;
        /** For a pin that drives a variable: the variable's index, or {@code -1} for one it cannot drive. */
        final int[] pinVariable;
        /** For a pin that drives a control: the control, or null. */
        final RigControlElement[] pinControl;

        final int[] curveInputCurve;
        final int[] curveInputVariable;
        final int[] curveOutputCurve;
        final int[] curveOutputVariable;
        /**
         * For each curve-from-variable: how far the variable was from what the graph has for that curve by itself,
         * when the rig last ran. Added to the graph's sum at each update, by this node's share.
         */
        final float[] curveOutputOwed;
        /** What this node added to that curve at this frame's update: taken off again to see the graph's own. */
        final float[] curveOutputGiven;

        // ---- the rig's own curves against the graph's of the same names
        RigCurveElement[] rigCurves = new RigCurveElement[0];
        int[] rigCurveIndex = new int[0];
        /** Whether the graph had a curve of that name before this node asked for one. */
        boolean[] rigCurveInGraph = new boolean[0];

        /** What the graph has for each of them by itself this frame, without what this node added. */
        float[] rigCurveSeen = new float[0];

        float[] rigCurveOwed = new float[0];
        float[] rigCurveGiven = new float[0];
        int rigCurveCount;

        final RigControlValue controlValue = new RigControlValue();
        final Vector3f vector = new Vector3f();

        State(int jointCount, ControlRigBindings bindings) {
            saved = new LocalPose(jointCount);
            pinValues = new float[bindings.inputCount() * 3];
            pinVariable = new int[bindings.inputCount()];
            pinControl = new RigControlElement[bindings.inputCount()];
            curveInputCurve = new int[bindings.curveInputCount()];
            curveInputVariable = new int[bindings.curveInputCount()];
            curveOutputCurve = new int[bindings.curveOutputCount()];
            curveOutputVariable = new int[bindings.curveOutputCount()];
            curveOutputOwed = new float[bindings.curveOutputCount()];
            curveOutputGiven = new float[bindings.curveOutputCount()];
        }
    }

    @Override
    protected Object createState(AnimGraphBinding binding) {
        return new State(binding.skeleton().jointCount(), bindings);
    }

    @Override
    protected void reset(AnimGraphInstance instance) {
        State s = state(instance);
        s.alphaState.reinitialize();
        s.actualAlpha = 0f;
        s.alphaState.curveIndex = alpha.readsCurve() ? instance.internCurve(alpha.alphaCurveName) : -1;
        for (int i = 0; i < s.curveInputCurve.length; i++) {
            s.curveInputCurve[i] = instance.internCurve(bindings.curveInput(i).curve());
        }
        for (int i = 0; i < s.curveOutputCurve.length; i++) {
            s.curveOutputCurve[i] = instance.internCurve(bindings.curveOutput(i).curve());
        }
        forgetOwedCurves(s);
        if (s.rig != null) {
            s.rig.requestInit();
        }
    }

    @Override
    protected void visitChildren(Consumer<AnimNode> visitor) {
        visitor.accept(source);
    }

    /** The rig this node names: its pin's when wired, else its option's. Empty for none. */
    public String rigRef(AnimGraphInstance instance) {
        if (rigRefLane >= 0) {
            return instance.getRef(rigRefLane) instanceof String ref ? ref : "";
        }
        return rigRef;
    }

    /**
     * Hands the node what only the game thread can know, before each frame's evaluation.
     *
     * @param definition the rig {@link #rigRef} names, or null for none; a different one than last time makes a new
     *                   rig instance
     * @param rigToWorld where the rig's space sits in the world
     * @param world      what the rig may ask of the world; one that is this instance's own
     */
    public void preUpdate(
            AnimGraphInstance instance,
            @Nullable ControlRigDefinition definition,
            Matrix4fc rigToWorld,
            RigWorld world) {
        State s = state(instance);
        if (definition != s.definition) {
            s.definition = definition;
            s.rig = null;
            s.resolvedFor = null;
            s.messagesSeen = 0;
            if (definition != null) {
                Skeleton skeleton = instance.binding().skeleton();
                ControlRig rig = new ControlRig(definition);
                rig.bind(skeleton);
                if (settings.setInitialTransformsFromSkeleton) {
                    rig.setInitialTransformsFromSkeleton(skeleton);
                }
                // A construction starts the hierarchy from the rig as authored, and one is due whenever this node
                // starts over (a state entered again). What was set on the rig from outside, a control's value
                // above all, is not the construction's to take back.
                rig.setKeepCurrentTransformsThroughConstruction(true);
                if (bindings.hasEventQueue()) {
                    rig.setEventQueue(bindings.eventQueue());
                }
                s.rig = rig;
            }
        }
        s.rigToWorld.set(rigToWorld);
        s.world = world == null ? RigWorld.NONE : world;
    }

    @Override
    protected void updateNode(AnimGraphInstance instance, float weight, float dt) {
        State s = state(instance);
        // the source runs whatever this node decides: a rig gated off must not freeze the animation below it
        source.update(instance, weight, dt);
        s.deltaSeconds = dt;
        s.actualAlpha = 0f;
        if (alpha.lodThreshold >= 0 && instance.lodLevel() > alpha.lodThreshold) {
            forgetOwedCurves(s);
            return;
        }
        s.actualAlpha = clampAlpha(AlphaPins.alpha(alpha, s.alphaState, instance, alphaPin, enabledPin, false, dt));
        // pins are read here, where every pin of the graph is read, and handed to the rig when it runs
        for (int i = 0, n = bindings.inputCount(); i < n; i++) {
            ControlRigBindings.Input input = bindings.input(i);
            if (input.value() != null) {
                s.pinValues[i * 3] = input.value().eval(instance);
            } else {
                input.vector().eval(instance, s.vector);
                s.pinValues[i * 3] = s.vector.x;
                s.pinValues[i * 3 + 1] = s.vector.y;
                s.pinValues[i * 3 + 2] = s.vector.z;
            }
        }
        // And curves are summed here: what the rig made of each when it last ran, as a difference from what the
        // graph has for it by itself, by this node's share. Kept from frame to frame, so a frame the rig does not
        // run on holds the curve where it was.
        float share = weight * s.actualAlpha;
        for (int i = 0; i < s.rigCurveCount; i++) {
            float given = s.rigCurveOwed[i] * share;
            s.rigCurveGiven[i] = given;
            if (given != 0f) {
                instance.accumulateCurve(s.rigCurveIndex[i], given);
            }
        }
        for (int i = 0; i < s.curveOutputOwed.length; i++) {
            float given = s.curveOutputOwed[i] * share;
            s.curveOutputGiven[i] = given;
            if (given != 0f) {
                instance.accumulateCurve(s.curveOutputCurve[i], given);
            }
        }
    }

    private static void forgetOwedCurves(State s) {
        java.util.Arrays.fill(s.rigCurveOwed, 0f);
        java.util.Arrays.fill(s.rigCurveGiven, 0f);
        java.util.Arrays.fill(s.curveOutputOwed, 0f);
        java.util.Arrays.fill(s.curveOutputGiven, 0f);
    }

    @Override
    public void evaluate(AnimGraphInstance instance, LocalPose out) {
        State s = state(instance);
        source.evaluate(instance, out);
        s.evaluated = false;
        ControlRig rig = s.rig;
        if (rig == null || rig.hasFailed() || s.actualAlpha < RELEVANCY_EPS) {
            return;
        }
        rig.context().setToWorldTransform(s.rigToWorld);
        rig.context().setWorld(s.world);
        // a construction changes which bones there are, so it has to have happened before the pose is matched to
        // them; left to the evaluation it would run after the pose went in and throw it away
        if (rig.constructIfRequired() && rig.hasFailed()) {
            return;
        }
        Skeleton skeleton = instance.binding().skeleton();
        RigHierarchy hierarchy = rig.hierarchy();
        if (s.mapping.isStale(hierarchy, skeleton)) {
            s.mapping.rebuild(hierarchy, skeleton);
        }
        if (s.resolvedFor != rig || s.resolvedTopology != hierarchy.topologyVersion()) {
            resolve(s, rig, instance);
        }
        boolean partial = s.actualAlpha < 1f - RELEVANCY_EPS;
        if (partial) {
            s.saved.copyFrom(out);
        }
        if (settings.transferInputPose) {
            s.mapping.input(out, settings.resetInputPoseToInitial);
        } else if (settings.resetInputPoseToInitial) {
            hierarchy.resetPoseToInitial(RigElementType.BONE.mask);
        }
        curvesIn(s, hierarchy, instance);
        pinsIn(s, rig, instance);
        rig.setDeltaTime(s.deltaSeconds);
        rig.evaluate();
        if (rig.hasFailed()) {
            // a rig that broke partway has its bones half moved; what goes on is the pose that came in, which
            // nothing here has written to
            return;
        }
        if (s.mapping.isStale(hierarchy, skeleton)) {
            // a queue with a construction in it: the rig is not the elements the pose went into any more
            s.mapping.rebuild(hierarchy, skeleton);
            resolve(s, rig, instance);
        }
        s.mapping.output(out);
        if (partial) {
            float back = 1f - s.actualAlpha;
            for (int i = 0, n = s.mapping.mappedCount(); i < n; i++) {
                out.blendJoint(s.mapping.mappedJoint(i), s.saved, back);
            }
        }
        curvesOut(s, rig, instance);
        s.evaluated = true;
    }

    // ------------------------------------------------------------------------------------------ the bindings

    /**
     * Finds, in the rig being run, what the bindings name. Done again when the rig is another or has other
     * elements; a name the rig does not have, or has as something the pin cannot be, is said once and not driven.
     */
    private void resolve(State s, ControlRig rig, AnimGraphInstance instance) {
        s.resolvedFor = rig;
        RigHierarchy hierarchy = rig.hierarchy();
        s.resolvedTopology = hierarchy.topologyVersion();
        RigVariables variables = rig.variables();
        for (int i = 0, n = bindings.inputCount(); i < n; i++) {
            ControlRigBindings.Input input = bindings.input(i);
            boolean vector = input.vector() != null;
            s.pinVariable[i] = -1;
            s.pinControl[i] = null;
            if (input.target() == ControlRigBindings.Target.VARIABLE) {
                int index = variables.index(input.name());
                RigVariables.Variable variable =
                        index < 0 ? null : variables.layout().variables().get(index);
                if (variable == null || !variable.isPublic() || variable.readOnly()) {
                    rig.context().report(RigContext.Severity.WARNING, "no input variable called " + input.name());
                } else if (vector != isVector(variable.type()) || !isPinnable(variable.type())) {
                    rig.context()
                            .report(
                                    RigContext.Severity.WARNING,
                                    "variable " + input.name() + " is a " + variable.type() + ", which a "
                                            + (vector ? "vector" : "number") + " pin cannot set");
                } else {
                    s.pinVariable[i] = index;
                }
            } else {
                RigControlElement control = hierarchy.findControl(input.name());
                if (control == null) {
                    rig.context().report(RigContext.Severity.WARNING, "no control called " + input.name());
                } else if (vector != isVector(control.settings().controlType)
                        || !isPinnable(control.settings().controlType)) {
                    rig.context()
                            .report(
                                    RigContext.Severity.WARNING,
                                    "control " + input.name() + " is a " + control.settings().controlType + ", which a "
                                            + (vector ? "vector" : "number") + " pin cannot set");
                } else {
                    s.pinControl[i] = control;
                }
            }
        }
        for (int i = 0; i < s.curveInputVariable.length; i++) {
            s.curveInputVariable[i] = numberVariable(rig, bindings.curveInput(i).variable(), false);
        }
        for (int i = 0; i < s.curveOutputVariable.length; i++) {
            s.curveOutputVariable[i] =
                    numberVariable(rig, bindings.curveOutput(i).variable(), true);
        }
        List<RigElement> curves = hierarchy.elementsOfType(RigElementType.CURVE);
        int count = curves.size();
        if (s.rigCurves.length < count) {
            s.rigCurves = new RigCurveElement[count];
            s.rigCurveIndex = new int[count];
            s.rigCurveInGraph = new boolean[count];
            s.rigCurveSeen = new float[count];
            s.rigCurveOwed = new float[count];
            s.rigCurveGiven = new float[count];
        }
        s.rigCurveCount = count;
        for (int i = 0; i < count; i++) {
            RigCurveElement curve = (RigCurveElement) curves.get(i);
            s.rigCurves[i] = curve;
            s.rigCurveInGraph[i] = instance.curveIndex(curve.name()) >= 0;
            // asked for here and not when the graph starts: which curves a rig has is known once it is built
            s.rigCurveIndex[i] = instance.internCurve(curve.name());
            s.rigCurveSeen[i] = 0f;
            s.rigCurveOwed[i] = 0f;
            s.rigCurveGiven[i] = 0f;
        }
    }

    private static int numberVariable(ControlRig rig, String name, boolean readable) {
        RigVariables variables = rig.variables();
        int index = variables.index(name);
        RigVariables.Variable variable =
                index < 0 ? null : variables.layout().variables().get(index);
        if (variable == null || variable.type() != RigType.FLOAT || (!readable && variable.readOnly())) {
            rig.context()
                    .report(
                            RigContext.Severity.WARNING,
                            "no number variable called " + name + " for a curve to "
                                    + (readable ? "come from" : "set"));
            return -1;
        }
        return index;
    }

    private static boolean isVector(RigType<?> type) {
        return type == RigType.VECTOR3 || type == RigType.VECTOR2;
    }

    private static boolean isPinnable(RigType<?> type) {
        return type == RigType.FLOAT || type == RigType.INT || type == RigType.BOOL || isVector(type);
    }

    private static boolean isVector(RigControlType type) {
        return type == RigControlType.POSITION
                || type == RigControlType.SCALE
                || type == RigControlType.ROTATOR
                || type == RigControlType.VECTOR2D;
    }

    private static boolean isPinnable(RigControlType type) {
        return isVector(type)
                || type == RigControlType.FLOAT
                || type == RigControlType.SCALE_FLOAT
                || type == RigControlType.INTEGER
                || type == RigControlType.BOOL;
    }

    /** The values the pins had at this frame's update, into the rig's variables and controls. */
    private void pinsIn(State s, ControlRig rig, AnimGraphInstance instance) {
        RigVariables variables = rig.variables();
        for (int i = 0, n = bindings.inputCount(); i < n; i++) {
            float x = s.pinValues[i * 3];
            float y = s.pinValues[i * 3 + 1];
            float z = s.pinValues[i * 3 + 2];
            int index = s.pinVariable[i];
            if (index >= 0) {
                RigType<?> type = variables.type(index);
                if (type == RigType.FLOAT) {
                    variables.setFloat(index, x);
                } else if (type == RigType.INT) {
                    variables.setInt(index, Math.round(x));
                } else if (type == RigType.BOOL) {
                    variables.setBool(index, x != 0f);
                } else if (type == RigType.VECTOR3) {
                    variables.<Vector3f>get(index).set(x, y, z);
                } else {
                    variables.<Vector2f>get(index).set(x, y);
                }
                continue;
            }
            RigControlElement control = s.pinControl[i];
            if (control == null) {
                continue;
            }
            RigControlType type = control.settings().controlType;
            RigControlValue value = s.controlValue.setIdentity(type);
            switch (type) {
                case BOOL -> value.setBool(x != 0f);
                case INTEGER -> value.setInt(Math.round(x));
                case FLOAT, SCALE_FLOAT -> value.setFloat(x);
                default -> value.setVector(x, y, z);
            }
            rig.setControlValue(control, value, null);
        }
        for (int i = 0; i < s.curveInputVariable.length; i++) {
            if (s.curveInputVariable[i] >= 0) {
                variables.setFloat(s.curveInputVariable[i], instance.curveValue(s.curveInputCurve[i]));
            }
        }
    }

    /**
     * Gives each of the rig's curves the value the graph has for a curve of its name, and leaves the rest with no
     * value at all, so that after the rig has run a curve with a value is one the graph had or the rig wrote.
     */
    private void curvesIn(State s, RigHierarchy hierarchy, AnimGraphInstance instance) {
        if (s.rigCurveCount == 0) {
            return;
        }
        hierarchy.unsetCurveValues();
        for (int i = 0; i < s.rigCurveCount; i++) {
            // the graph's own: what this node added at this frame's update is the rig's doing last time, and
            // handing that back would have a rig that doubles a curve double it again every frame
            float own = instance.curveValue(s.rigCurveIndex[i]) - s.rigCurveGiven[i];
            s.rigCurveSeen[i] = own;
            if (settings.transferInputCurves && s.rigCurveInGraph[i]) {
                hierarchy.setCurveValue(s.rigCurves[i], own);
            }
        }
    }

    /**
     * Notes how far what the rig's curves and its curve variables come to is from what the graph has for them by
     * itself. Added to the graph's sum at each update from the next one on, which is when curves are summed.
     */
    private void curvesOut(State s, ControlRig rig, AnimGraphInstance instance) {
        RigHierarchy hierarchy = rig.hierarchy();
        for (int i = 0; i < s.rigCurveCount; i++) {
            RigCurveElement curve = s.rigCurves[i];
            s.rigCurveOwed[i] =
                    hierarchy.isCurveValueSet(curve) ? hierarchy.getCurveValue(curve) - s.rigCurveSeen[i] : 0f;
        }
        RigVariables variables = rig.variables();
        for (int i = 0; i < s.curveOutputVariable.length; i++) {
            float own = instance.curveValue(s.curveOutputCurve[i]) - s.curveOutputGiven[i];
            s.curveOutputOwed[i] =
                    s.curveOutputVariable[i] < 0 ? 0f : variables.getFloat(s.curveOutputVariable[i]) - own;
        }
    }

    // --------------------------------------------------------------------------------------------- for a host

    /**
     * The next thing the rig has said that this has not handed out yet, or null: for the host to pass on to a log or
     * an editor. Asked on the game thread, between evaluations.
     */
    @Nullable
    public RigContext.Message nextMessage(AnimGraphInstance instance) {
        State s = state(instance);
        if (s.rig == null) {
            return null;
        }
        List<RigContext.Message> messages = s.rig.context().messages();
        if (s.messagesSeen > messages.size()) {
            // the rig started over and cleared them
            s.messagesSeen = 0;
        }
        return s.messagesSeen < messages.size() ? messages.get(s.messagesSeen++) : null;
    }

    private State state(AnimGraphInstance instance) {
        return (State) instance.nodeState(stateSlot);
    }

    /** The rig instance this graph instance runs, or null: for a debugger, a gizmo, a script setting a control. */
    @Nullable
    public ControlRig rig(AnimGraphInstance instance) {
        return state(instance).rig;
    }

    /** The strength the last update settled on. */
    public float actualAlpha(AnimGraphInstance instance) {
        return state(instance).actualAlpha;
    }

    /** Whether the rig ran on the frame just evaluated. */
    public boolean hasEvaluated(AnimGraphInstance instance) {
        return state(instance).evaluated;
    }

    public ControlRigNodeSettings settings() {
        return settings;
    }

    public ControlRigBindings bindings() {
        return bindings;
    }
}
