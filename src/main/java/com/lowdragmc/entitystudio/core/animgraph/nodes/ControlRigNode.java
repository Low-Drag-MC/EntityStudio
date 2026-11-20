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
 * value the animation is playing for a curve of its name before the rig runs (one nothing plays this frame is left
 * with no value), and one the rig gave a value goes back to the graph.
 *
 * <p>The graph keeps one table of curves, summed from everything that plays as it updates, and has no curves that
 * travel with a pose. So the value a rig is handed for a curve is the whole graph's as the pose reaches this node,
 * with what the nodes before it have made of it this frame: a rig on a branch at half weight sees what the blend
 * comes to, not what its own branch plays. What the rig makes of a curve is written into that table as the node
 * evaluates ({@link AnimGraphInstance#workCurve}), by this node's weight and alpha, so a node after this one reads
 * it and the last to write a curve has it.
 *
 * <p>At an alpha below one the rig's result is blended with the incoming pose bone by bone in local space, which for
 * a single bone is exactly what Unreal's node arrives at by turning the result into an additive pose over its input
 * and accumulating that by the alpha. At an alpha of nothing, and past the LOD threshold, the rig does not run at
 * all, so anything it simulates stands still meanwhile; Unreal's does the same and says so.
 *
 * @implNote Unreal's {@code FAnimNode_ControlRig} / {@code FAnimNode_ControlRigBase}. One difference in timing: what
 *     reads a curve while the graph updates (a blend's alpha curve, the Event Graph) reads what the rig made of it
 *     the frame before, because the rig runs after the update, with the pose. What reads curves from then on (a node
 *     further along the pose, morph targets) reads this frame's.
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

        /** For each curve-to-variable: the graph's curve, and the rig's variable or -1. */
        final int[] curveInputCurve;

        final int[] curveInputVariable;
        /** For each variable-to-curve: the graph's curve, and the rig's variable or -1. */
        final int[] curveOutputCurve;

        final int[] curveOutputVariable;

        /** The rig's own curves, and the graph's curve of each one's name. */
        RigCurveElement[] rigCurves = new RigCurveElement[0];

        int[] rigCurveIndex = new int[0];
        int rigCurveCount;
        /** How much of what the rig makes of a curve reaches the graph: this node's weight by its alpha. */
        float curveShare;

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
        s.curveShare = 0f;
        if (alpha.lodThreshold >= 0 && instance.lodLevel() > alpha.lodThreshold) {
            return;
        }
        s.actualAlpha = clampAlpha(AlphaPins.alpha(alpha, s.alphaState, instance, alphaPin, enabledPin, false, dt));
        // The weight this node is updated at is only known here. The pose it puts out is weighed by whatever blends
        // it further on; the curves are not part of a pose (see the class comment), so what the rig makes of one is
        // weighed here.
        s.curveShare = Math.min(1f, weight * s.actualAlpha);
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
        if (rig.isConstructionRequired()) {
            variablesInBeforeConstruction(s, rig, instance);
        }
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
        // The controls before the pose, as Unreal sets them: a bone the rig hangs under a control is put where the
        // animation has it in the rig's space, and a control moved after that would carry the bone off by however
        // far the pin moved it this frame.
        controlsIn(s, rig);
        if (settings.transferInputPose) {
            s.mapping.input(out, settings.resetInputPoseToInitial);
        } else if (settings.resetInputPoseToInitial) {
            hierarchy.resetPoseToInitial(RigElementType.BONE.mask);
        }
        curvesIn(s, hierarchy, instance);
        variablesIn(s, rig, instance);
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
                s.pinVariable[i] = pinVariable(variables, input.name(), vector);
                if (s.pinVariable[i] < 0) {
                    RigVariables.Variable variable = inputVariable(variables, input.name());
                    rig.context()
                            .report(
                                    RigContext.Severity.WARNING,
                                    variable == null
                                            ? "no input variable called " + input.name()
                                            : "variable " + input.name() + " is a " + variable.type() + ", which a "
                                                    + (vector ? "vector" : "number") + " pin cannot set");
                }
            } else {
                RigControlElement control = hierarchy.findControl(input.name());
                if (control == null) {
                    rig.context().report(RigContext.Severity.WARNING, "no control called " + input.name());
                } else if (vector != ControlRigBindings.isVector(control.settings().controlType)
                        || !ControlRigBindings.isPinnable(control.settings().controlType)) {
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
        List<RigElement> curves = hierarchy.elementsOfType(RigElementType.CURVE);
        int count = curves.size();
        if (s.rigCurves.length < count) {
            s.rigCurves = new RigCurveElement[count];
            s.rigCurveIndex = new int[count];
        }
        s.rigCurveCount = count;
        for (int i = 0; i < count; i++) {
            RigCurveElement curve = (RigCurveElement) curves.get(i);
            s.rigCurves[i] = curve;
            // asked of the graph here and not when the graph starts: which curves a rig has is known once it is built
            s.rigCurveIndex[i] = instance.internCurve(curve.name());
        }
        for (int i = 0; i < s.curveInputVariable.length; i++) {
            String name = bindings.curveInput(i).variable();
            s.curveInputVariable[i] = curveVariable(variables, name, false);
            if (s.curveInputVariable[i] < 0) {
                rig.context()
                        .report(
                                RigContext.Severity.WARNING,
                                "no number variable called " + name + " for a curve to set");
            }
        }
        for (int i = 0; i < s.curveOutputVariable.length; i++) {
            String name = bindings.curveOutput(i).variable();
            s.curveOutputVariable[i] = curveVariable(variables, name, true);
            if (s.curveOutputVariable[i] < 0) {
                rig.context()
                        .report(
                                RigContext.Severity.WARNING,
                                "no number variable called " + name + " for a curve to come from");
            }
        }
    }

    /** A variable a host may set: there, public, and not read-only. Null for any other. */
    @Nullable
    private static RigVariables.Variable inputVariable(RigVariables variables, String name) {
        int index = variables.index(name);
        RigVariables.Variable variable =
                index < 0 ? null : variables.layout().variables().get(index);
        return variable == null || !variable.isPublic() || variable.readOnly() ? null : variable;
    }

    /** The variable a pin of that kind sets in this rig, or -1: an input variable of a type the pin carries. */
    private static int pinVariable(RigVariables variables, String name, boolean vector) {
        RigVariables.Variable variable = inputVariable(variables, name);
        return variable != null
                        && ControlRigBindings.isPinnable(variable.type())
                        && vector == ControlRigBindings.isVector(variable.type())
                ? variables.index(name)
                : -1;
    }

    /**
     * The number variable a curve sets or comes from, or -1. A public one, as a pin's has to be: what a rig keeps to
     * itself is not a host's to read or set.
     */
    private static int curveVariable(RigVariables variables, String name, boolean readable) {
        int index = variables.index(name);
        RigVariables.Variable variable =
                index < 0 ? null : variables.layout().variables().get(index);
        return variable != null
                        && variable.isPublic()
                        && variable.type() == RigType.FLOAT
                        && (readable || !variable.readOnly())
                ? index
                : -1;
    }

    private static void setVariable(RigVariables variables, int index, float x, float y, float z) {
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
    }

    /**
     * The rig's variables as this frame's pins and curves have them, found by name and with nothing said of a name
     * that is not there: for a construction, which may read its inputs, and runs before the pins are matched to the
     * rig it builds ({@link #resolve}, which does the complaining).
     */
    private void variablesInBeforeConstruction(State s, ControlRig rig, AnimGraphInstance instance) {
        RigVariables variables = rig.variables();
        for (int i = 0, n = bindings.inputCount(); i < n; i++) {
            ControlRigBindings.Input input = bindings.input(i);
            if (input.target() != ControlRigBindings.Target.VARIABLE) {
                continue;
            }
            int index = pinVariable(variables, input.name(), input.vector() != null);
            if (index >= 0) {
                setVariable(variables, index, s.pinValues[i * 3], s.pinValues[i * 3 + 1], s.pinValues[i * 3 + 2]);
            }
        }
        for (int i = 0; i < s.curveInputCurve.length; i++) {
            int index = curveVariable(variables, bindings.curveInput(i).variable(), false);
            if (index >= 0 && instance.curveShares(s.curveInputCurve[i]) > 0) {
                variables.setFloat(index, instance.curveValue(s.curveInputCurve[i]));
            }
        }
    }

    /** The values the pins had at this frame's update into the rig's variables, and the curves read into variables. */
    private void variablesIn(State s, ControlRig rig, AnimGraphInstance instance) {
        RigVariables variables = rig.variables();
        for (int i = 0, n = bindings.inputCount(); i < n; i++) {
            int index = s.pinVariable[i];
            if (index >= 0) {
                setVariable(variables, index, s.pinValues[i * 3], s.pinValues[i * 3 + 1], s.pinValues[i * 3 + 2]);
            }
        }
        // A curve nothing is playing this frame leaves its variable as it was, as Unreal's does: there is no value to
        // hand over, which is not a value of nothing.
        for (int i = 0; i < s.curveInputVariable.length; i++) {
            if (s.curveInputVariable[i] >= 0 && instance.curveShares(s.curveInputCurve[i]) > 0) {
                variables.setFloat(s.curveInputVariable[i], instance.curveValue(s.curveInputCurve[i]));
            }
        }
    }

    /** The values the pins had at this frame's update into the rig's controls. */
    private void controlsIn(State s, ControlRig rig) {
        for (int i = 0, n = bindings.inputCount(); i < n; i++) {
            RigControlElement control = s.pinControl[i];
            if (control == null) {
                continue;
            }
            float x = s.pinValues[i * 3];
            RigControlType type = control.settings().controlType;
            RigControlValue value = s.controlValue.setIdentity(type);
            switch (type) {
                case BOOL -> value.setBool(x != 0f);
                case INTEGER -> value.setInt(Math.round(x));
                case FLOAT, SCALE_FLOAT -> value.setFloat(x);
                default -> value.setVector(x, s.pinValues[i * 3 + 1], s.pinValues[i * 3 + 2]);
            }
            rig.setControlValue(control, value, null);
        }
    }

    /**
     * Gives each of the rig's curves the value the graph has for a curve of its name as the pose reaches this node,
     * and leaves one that nothing has played this frame with no value at all: after the rig has run, a curve with a
     * value is one the animation played or the rig wrote.
     */
    private void curvesIn(State s, RigHierarchy hierarchy, AnimGraphInstance instance) {
        if (s.rigCurveCount == 0) {
            return;
        }
        hierarchy.unsetCurveValues();
        if (!settings.transferInputCurves) {
            return;
        }
        for (int i = 0; i < s.rigCurveCount; i++) {
            int index = s.rigCurveIndex[i];
            if (instance.curveShares(index) > 0) {
                hierarchy.setCurveValue(s.rigCurves[i], instance.curveValue(index));
            }
        }
    }

    /**
     * Writes what the rig made of the curves into the graph's table for this frame: each variable that goes out as a
     * curve, and each curve of the rig's own that has a value. A curve both would write is the variable's, as it is
     * in Unreal, which writes the rig's curves and then the variables over them.
     */
    private void curvesOut(State s, ControlRig rig, AnimGraphInstance instance) {
        float share = s.curveShare;
        if (share <= 0f) {
            return;
        }
        RigVariables variables = rig.variables();
        for (int i = 0; i < s.curveOutputVariable.length; i++) {
            if (s.curveOutputVariable[i] >= 0) {
                workCurve(instance, s.curveOutputCurve[i], variables.getFloat(s.curveOutputVariable[i]), share);
            }
        }
        RigHierarchy hierarchy = rig.hierarchy();
        for (int i = 0; i < s.rigCurveCount; i++) {
            RigCurveElement curve = s.rigCurves[i];
            if (hierarchy.isCurveValueSet(curve) && !isVariablesCurve(s, s.rigCurveIndex[i])) {
                workCurve(instance, s.rigCurveIndex[i], hierarchy.getCurveValue(curve), share);
            }
        }
    }

    /** The graph's curve moved towards a value by this node's share: all the way at a share of one. */
    private static void workCurve(AnimGraphInstance instance, int index, float value, float share) {
        float now = instance.curveValue(index);
        instance.workCurve(index, now + (value - now) * share);
    }

    private static boolean isVariablesCurve(State s, int index) {
        for (int i = 0; i < s.curveOutputCurve.length; i++) {
            if (s.curveOutputCurve[i] == index && s.curveOutputVariable[i] >= 0) {
                return true;
            }
        }
        return false;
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
