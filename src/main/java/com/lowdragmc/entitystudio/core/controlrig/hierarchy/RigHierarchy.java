package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import com.lowdragmc.entitystudio.core.ik.Trs;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The elements of a rig and their poses: bones, nulls, controls, curves, references, sockets and connectors, who is
 * parented to whom, and for every element with a transform its initial and current place, in its parent's frame and
 * in the rig's.
 *
 * <p><b>Local and global are one fact kept two ways.</b> Of each pair the hierarchy holds one and derives the other
 * when it is asked for: a write of either marks the other stale and tells the elements below, and a read computes
 * only what is stale between the element and the nearest ancestor that is not. So setting a hand's global transform
 * and then reading a finger's costs the fingers and nothing else, and writing a whole pose in local space costs
 * nothing until something reads a global.
 *
 * <p><b>A write says what happens to the children.</b> {@code affectChildren = true}: they keep their local
 * transforms and move along. {@code false}: they keep their global transforms and stay where they are.
 *
 * <p><b>Rig space.</b> Global means the rig's own frame, which is the space the pose it works on is in (model
 * space). The world is one more frame the rig can be told about ({@link #worldSpaceReference}).
 *
 * <p><b>Who changes what.</b> Poses, control values, curve values and parent weights are changed here. Elements are
 * added, removed, renamed and reparented by the {@link #controller}, which a running rig may only use while it is
 * constructing.
 *
 * <p>Not thread-safe: an instance belongs to one rig instance, and whoever evaluates that rig is the only one
 * touching it.
 *
 * @implNote Unreal's {@code URigHierarchy}. The lazy evaluation is its {@code GetTransform} / {@code SetTransform} /
 *     {@code PropagateDirtyFlags}, the parent blending its {@code SolveParentConstraints}, read off the 5.8 source.
 *     Storage is one float array per transform type, ten floats an entry, where Unreal has a pool of
 *     {@code FTransform} the elements point into. Where behaviour departs from Unreal it is said at the method.
 */
public final class RigHierarchy {

    /** Floats per stored transform: translation, rotation (x, y, z, w), scale. */
    public static final int STRIDE = 10;

    private static final int IL = 0;
    private static final int CL = 1;
    private static final int IG = 2;
    private static final int CG = 3;
    /** Unreal's {@code FRigComputedTransform::Equals}: a write this close to what is stored is not a write. */
    private static final float EQUALS_TOLERANCE = 1e-4f;
    /**
     * How far, in degrees, the angles read off a control's rotation may be from the ones it was last given and still
     * be those: what a quaternion loses of an angle, which is most where the middle angle nears a quarter turn.
     */
    private static final float EULER_TOLERANCE = 0.05f;

    private static final float SMALL = RigElementWeight.SMALL;

    /** The name of the reference that stands for the world, under which a control can be parked. */
    public static final RigElementKey WORLD_SPACE = RigElementKey.reference("WorldSpace");
    /** The metadata a tag list is kept under. */
    public static final String TAGS_METADATA = "Tags";

    // ---- elements
    private RigElement[] elements = new RigElement[32];
    private int size;
    private final HashMap<RigElementKey, RigElement> byKey = new HashMap<>();

    @SuppressWarnings("unchecked")
    private final ArrayList<RigElement>[] byType = new ArrayList[RigElementType.count()];

    @SuppressWarnings("unchecked")
    private final List<RigElement>[] byTypeView = new List[RigElementType.count()];

    /** See {@link #traversed}. */
    private List<RigElement> traversed = List.of();

    private int traversedTopology = -1;

    // ---- transform storage, indexed [type][slot * STRIDE] and [type][slot]
    private final float[][] transforms = new float[RigTransformType.COUNT][STRIDE * 32];
    private final boolean[][] dirty = new boolean[RigTransformType.COUNT][32];
    private int slotCount;

    // ---- versions
    private int topologyVersion;
    private int parentWeightVersion;
    private int metadataVersion;
    private int poseVersion;

    private final RigHierarchyController controller = new RigHierarchyController(this);
    private boolean controllerEnabled = true;
    private boolean usePreferredEulerAngles = true;
    private final ArrayList<RigHierarchyListener> listeners = new ArrayList<>();

    // ---- which curves a rig wrote, for a host that sends on only those
    private boolean recordCurveChanges;
    private int[] changedCurves = new int[8];
    private int changedCurveCount;

    // ---- the plans of the last few filtered resets (see resetPoseToInitial): a frame may reset its bones and its
    // controls, each every frame, and a plan made again each time is garbage each time
    private record ResetPlan(
            int mask,
            int topology,
            RigTransformElement[] retainLocal,
            RigTransformElement[] whole,
            RigTransformElement[] localOnly) {}

    private final ResetPlan[] resetPlans = new ResetPlan[4];
    private int nextResetPlan;

    // ---- scratch. compute() and what it calls finish every recursion before they load anything, so one set serves
    // any depth; the solver has its own because compute() holds values across a call into it.
    private final Trs sLocal = new Trs();
    private final Trs sGlobal = new Trs();
    private final Trs sParent = new Trs();
    private final Trs sOffset = new Trs();
    private final Trs sResult = new Trs();
    private final Trs sKeep = new Trs();
    /**
     * Holds a value on its way into {@code setTransform} and the like. Nothing the lazy evaluation calls may use it:
     * a value parked here has to survive every recursion that happens before it is stored.
     */
    private final Trs sApi = new Trs();

    /** For {@link #setPose}, which reads and writes through the public calls and so may use none of the above. */
    private final Trs poseFrom = new Trs();

    private final Trs poseBlended = new Trs();

    private final Trs solveA = new Trs();
    private final Trs solveB = new Trs();
    private final Trs solveMixed = new Trs();
    private final Trs solveRelative = new Trs();
    private final Quaternionf solveQuat = new Quaternionf();
    private final Vector3f solveVec = new Vector3f();
    private final Vector3f solveScale = new Vector3f();
    private final Matrix3f solveMatrix = new Matrix3f();
    private final Matrix3f solveSum = new Matrix3f();
    private final RigControlValue valueScratch = new RigControlValue();
    private final RigElementWeight weightNone = new RigElementWeight(0f);
    private final RigElementWeight weightFull = new RigElementWeight(1f);
    /** {@code [n, first, second]} for location, rotation and scale: see {@link #countConstraints}. */
    private final int[] counts = new int[9];

    private final float[] totals = new float[3];

    public RigHierarchy() {
        for (int i = 0; i < byType.length; i++) {
            byType[i] = new ArrayList<>();
            byTypeView[i] = Collections.unmodifiableList(byType[i]);
        }
    }

    // ------------------------------------------------------------------------------------------------ elements

    public int size() {
        return size;
    }

    public RigElement get(int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException(index);
        }
        return elements[index];
    }

    /** The element of that key, or null. */
    @Nullable
    public RigElement find(@Nullable RigElementKey key) {
        return key == null ? null : byKey.get(key);
    }

    public boolean contains(RigElementKey key) {
        return byKey.containsKey(key);
    }

    /** The element's position in the hierarchy, or {@code -1}. */
    public int indexOf(RigElementKey key) {
        RigElement element = byKey.get(key);
        return element == null ? -1 : element.index;
    }

    @Nullable
    public RigTransformElement findTransform(RigElementKey key) {
        return byKey.get(key) instanceof RigTransformElement element ? element : null;
    }

    @Nullable
    public RigBoneElement findBone(String name) {
        return byKey.get(RigElementKey.bone(name)) instanceof RigBoneElement element ? element : null;
    }

    @Nullable
    public RigNullElement findNull(String name) {
        return byKey.get(RigElementKey.nul(name)) instanceof RigNullElement element ? element : null;
    }

    @Nullable
    public RigControlElement findControl(String name) {
        return byKey.get(RigElementKey.control(name)) instanceof RigControlElement element ? element : null;
    }

    @Nullable
    public RigCurveElement findCurve(String name) {
        return byKey.get(RigElementKey.curve(name)) instanceof RigCurveElement element ? element : null;
    }

    /** Every element of one type, in the order they were made. A live, read-only view. */
    public List<RigElement> elementsOfType(RigElementType type) {
        return byTypeView[type.ordinal()];
    }

    public int count(RigElementType type) {
        return byType[type.ordinal()].size();
    }

    /**
     * Every element, each after what it hangs under: the elements with no parent in the order they were made, and
     * under each, depth first, everything that names it as a parent. An element with several parents comes under
     * the first of them the walk reaches. Worked out again only when the elements change. Read-only.
     *
     * @implNote The order of Unreal's {@code URigHierarchy::Traverse} towards children, each element once.
     */
    public List<RigElement> traversed() {
        if (traversedTopology != topologyVersion) {
            ArrayList<RigElement> order = new ArrayList<>(size);
            boolean[] reached = new boolean[size];
            for (int i = 0; i < size; i++) {
                if (!(elements[i] instanceof RigTransformElement transform) || transform.parentCount() == 0) {
                    traverse(elements[i], reached, order);
                }
            }
            traversed = Collections.unmodifiableList(order);
            traversedTopology = topologyVersion;
        }
        return traversed;
    }

    private static void traverse(RigElement element, boolean[] reached, ArrayList<RigElement> order) {
        if (reached[element.index]) {
            return;
        }
        reached[element.index] = true;
        order.add(element);
        if (element instanceof RigTransformElement transform) {
            for (int i = 0; i < transform.dependentCount; i++) {
                traverse(transform.dependents[i], reached, order);
            }
        }
    }

    /**
     * Changes whenever an element is added, removed, renamed, reordered or reparented: what anything that remembers
     * elements compares to know it must look again.
     */
    public int topologyVersion() {
        return topologyVersion;
    }

    /** Changes whenever a parent weight does. */
    public int parentWeightVersion() {
        return parentWeightVersion;
    }

    /**
     * Changes whenever a metadata entry is made or removed or changes type, and whenever a list is written (the
     * tags are one). Not when any other entry's value changes.
     */
    public int metadataVersion() {
        return metadataVersion;
    }

    /** Changes with every write of a transform. */
    public int poseVersion() {
        return poseVersion;
    }

    /** The one way to change which elements there are. */
    public RigHierarchyController controller() {
        return controller;
    }

    /**
     * Whether the controller may be used. A rig turns it off while it runs anything but its construction: an element
     * appearing halfway through a solve is an element some node has already not seen.
     */
    public boolean isControllerEnabled() {
        return controllerEnabled;
    }

    public void setControllerEnabled(boolean enabled) {
        controllerEnabled = enabled;
    }

    public void addListener(RigHierarchyListener listener) {
        listeners.add(listener);
    }

    public void removeListener(RigHierarchyListener listener) {
        listeners.remove(listener);
    }

    void notify(RigHierarchyListener.Change change, @Nullable RigElement element) {
        for (int i = 0, n = listeners.size(); i < n; i++) {
            listeners.get(i).onHierarchyChanged(this, change, element);
        }
    }

    // ---------------------------------------------------------------------------------------------- transforms

    /** One of an element's four transforms, computed first if it is stale. */
    public Trs getTransform(RigTransformElement element, RigTransformType type, Trs dest) {
        int t = type.ordinal();
        clean(element, t);
        load(t, element.slot, dest);
        return dest;
    }

    public Trs getLocalTransform(RigTransformElement element, Trs dest) {
        return getTransform(element, RigTransformType.CURRENT_LOCAL, dest);
    }

    public Trs getGlobalTransform(RigTransformElement element, Trs dest) {
        return getTransform(element, RigTransformType.CURRENT_GLOBAL, dest);
    }

    public Trs getInitialLocalTransform(RigTransformElement element, Trs dest) {
        return getTransform(element, RigTransformType.INITIAL_LOCAL, dest);
    }

    public Trs getInitialGlobalTransform(RigTransformElement element, Trs dest) {
        return getTransform(element, RigTransformType.INITIAL_GLOBAL, dest);
    }

    /**
     * Sets one of an element's transforms.
     *
     * <p>A control set in global space is set through its value: the global transform is turned into the value that
     * gives it, the control's limits clamp that, and the value is what is stored. A control therefore may not end up
     * where it was asked to go.
     *
     * <p>A value within a ten-thousandth of what is stored is not written, so nothing below is told.
     *
     * @param affectChildren true: the children keep their local transforms and move along; false: they keep their
     *                       global transforms
     */
    public void setTransform(RigTransformElement element, RigTransformType type, Trs value, boolean affectChildren) {
        setTransform(element, type.ordinal(), value, affectChildren);
    }

    public void setLocalTransform(RigTransformElement element, Trs value, boolean affectChildren) {
        setTransform(element, CL, value, affectChildren);
    }

    public void setGlobalTransform(RigTransformElement element, Trs value, boolean affectChildren) {
        setTransform(element, CG, value, affectChildren);
    }

    public void setInitialLocalTransform(RigTransformElement element, Trs value, boolean affectChildren) {
        setTransform(element, IL, value, affectChildren);
    }

    public void setInitialGlobalTransform(RigTransformElement element, Trs value, boolean affectChildren) {
        setTransform(element, IG, value, affectChildren);
    }

    private void setTransform(RigTransformElement e, int type, Trs value, boolean affectChildren) {
        if (type >= IG && e instanceof RigControlElement control) {
            prepareControl(control, type);
            localControlValue(control, value, type, sApi);
            applyLimits(control, sApi, type == IG);
            setTransform(control, type & 1, sApi, affectChildren);
            return;
        }
        int slot = e.slot;
        if (!dirty[type][slot]) {
            load(type, slot, sLocal);
            if (sLocal.nearlyEquals(value, EQUALS_TOLERANCE)) {
                return;
            }
        }
        clean(e, type);
        boolean initial = (type & 1) == 0;
        propagateDirtyFlags(e, initial, affectChildren, true, true);
        store(type, slot, value);
        dirty[type][slot] = false;
        dirty[type ^ 2][slot] = true;
        poseVersion++;
        if (e instanceof RigControlElement control) {
            // the shape's local transform is always the half that is kept (setControlShape)
            dirty[type | 2][control.shapeSlot] = true;
            if (usePreferredEulerAngles && type < IG && control.settings.controlType.hasRotation()) {
                Vector3f preferred = initial ? control.initialPreferredEuler : control.preferredEuler;
                control.settings.rotationOrder().fromQuaternion(value.rotation, preferred, preferred);
            }
        }
        if (!affectChildren && type < IG) {
            // What stays behind now has its global transform as the half that is kept. This element's own is
            // worked out here rather than left stale, because a stale global transform is how a later write
            // higher up knows that everything below has already been told to move along (propagateDirtyFlags).
            clean(e, type | 2);
        }
    }

    /**
     * The frame an element's local transform is measured in, in rig space: its parent's global transform, the mix
     * of them for a null or a control that has several, the rig's own space for an element at the top. For a control
     * this is before where it rests is counted in.
     *
     * @param initial whether to give the frame as the rig starts out rather than as it is now
     * @implNote Unreal's {@code URigHierarchy::GetParentTransform}.
     */
    public Trs getParentTransform(RigTransformElement element, boolean initial, Trs dest) {
        int global = initial ? IG : CG;
        if (element instanceof RigMultiParentElement multi) {
            if (multi.constraintCount == 0) {
                return dest.identity();
            }
            cleanParents(multi, global);
            solve(multi, global, null, null, dest);
            return dest;
        }
        RigTransformElement parent = ((RigSingleParentElement) element).parent;
        if (parent == null) {
            return dest.identity();
        }
        clean(parent, global);
        load(global, parent.slot, dest);
        return dest;
    }

    /** Whether one of an element's transforms would have to be computed to be read. */
    public boolean isDirty(RigTransformElement element, RigTransformType type) {
        return dirty[type.ordinal()][element.slot];
    }

    // ------------------------------------------------------------------------------------------------ controls

    /**
     * Where a control rests: the frame its value is measured in. With a value of nothing the control sits exactly
     * here.
     */
    public Trs getControlOffsetTransform(RigControlElement control, RigTransformType type, Trs dest) {
        int t = type.ordinal();
        cleanOffset(control, t);
        load(t, control.offsetSlot, dest);
        return dest;
    }

    /**
     * Moves where a control rests. The control keeps its value, so it moves with the offset. Setting the initial
     * offset sets the current one too: an offset is authored, not animated, and one that moved without the other
     * would show a rig that is not the one that runs.
     */
    public void setControlOffsetTransform(
            RigControlElement control, RigTransformType type, Trs value, boolean affectChildren) {
        setControlOffset(control, type.ordinal(), value, affectChildren, true);
    }

    /** @param syncCurrent whether setting an initial offset sets the current one too */
    private void setControlOffset(
            RigControlElement control, int type, Trs value, boolean affectChildren, boolean syncCurrent) {
        cleanOffset(control, type);
        boolean initial = (type & 1) == 0;
        propagateDirtyFlags(control, initial, affectChildren, true, true);
        clean(control, type & 1);
        dirty[type | 2][control.slot] = true;
        store(type, control.offsetSlot, value);
        dirty[type][control.offsetSlot] = false;
        dirty[type ^ 2][control.offsetSlot] = true;
        dirty[type | 2][control.shapeSlot] = true;
        poseVersion++;
        if (!affectChildren) {
            // as in setTransform: nothing that stayed behind is left under a stale global transform
            clean(control, type | 2);
        }
        if (initial && syncCurrent) {
            setControlOffset(control, type | 1, value, affectChildren, false);
        }
    }

    /** Where a control's shape is drawn. Local is relative to the control itself. */
    public Trs getControlShapeTransform(RigControlElement control, RigTransformType type, Trs dest) {
        int t = type.ordinal();
        cleanShape(control, t);
        load(t, control.shapeSlot, dest);
        return dest;
    }

    /** Moves a control's shape without moving the control. As with the offset, the initial one sets the current. */
    public void setControlShapeTransform(RigControlElement control, RigTransformType type, Trs value) {
        setControlShape(control, type.ordinal(), value, true);
        notify(RigHierarchyListener.Change.CONTROL_SHAPE_TRANSFORM_CHANGED, control);
    }

    /** @param syncCurrent whether setting an initial shape transform sets the current one too */
    private void setControlShape(RigControlElement control, int type, Trs value, boolean syncCurrent) {
        store(type, control.shapeSlot, value);
        dirty[type][control.shapeSlot] = false;
        dirty[type ^ 2][control.shapeSlot] = true;
        if (type >= IG) {
            // kept as a local transform from here on, so that moving the control can mark the global one stale
            // without asking which half is the true one
            cleanShape(control, type & 1);
        }
        if ((type & 1) == 0 && syncCurrent) {
            setControlShape(control, type | 1, value, false);
        }
    }

    /**
     * A control's value: its current or initial one read off its local transform, or its minimum or maximum off its
     * settings.
     */
    public RigControlValue getControlValue(RigControlElement control, RigControlValueType which, RigControlValue dest) {
        RigControlSettings settings = control.settings;
        switch (which) {
            case MINIMUM -> dest.set(settings.minimumValue);
            case MAXIMUM -> dest.set(settings.maximumValue);
            default -> {
                boolean initial = which == RigControlValueType.INITIAL;
                int type = initial ? IL : CL;
                clean(control, type);
                load(type, control.slot, sLocal);
                RigControlType kind = settings.controlType;
                dest.setIdentity(kind);
                // the Euler kinds read their winding off what was last set, which the quaternion does not carry
                boolean wound = usePreferredEulerAngles && kind.isEuler();
                Vector3f preferred = initial ? control.initialPreferredEuler : control.preferredEuler;
                int at = kind == RigControlType.ROTATOR ? 0 : 3;
                if (wound) {
                    dest.values[at] = preferred.x;
                    dest.values[at + 1] = preferred.y;
                    dest.values[at + 2] = preferred.z;
                }
                dest.fromTransform(sLocal, kind, settings.primaryAxis, settings.rotationOrder());
                if (wound) {
                    float[] v = dest.values;
                    if (Math.abs(v[at] - preferred.x) < EULER_TOLERANCE
                            && Math.abs(v[at + 1] - preferred.y) < EULER_TOLERANCE
                            && Math.abs(v[at + 2] - preferred.z) < EULER_TOLERANCE) {
                        // still what was set: handed back to the digit, not as it survives a quaternion
                        v[at] = preferred.x;
                        v[at + 1] = preferred.y;
                        v[at + 2] = preferred.z;
                    } else {
                        // the control was moved without its angles being told (its local transform worked out
                        // from where it was put): these are its angles now
                        preferred.set(v[at], v[at + 1], v[at + 2]);
                    }
                }
            }
        }
        return dest;
    }

    /**
     * Sets a control's value, clamped by its limits. Its children move along. Setting the minimum or the maximum
     * changes the settings; the other end gives way if the two would cross.
     */
    public void setControlValue(RigControlElement control, RigControlValue value, RigControlValueType which) {
        RigControlSettings settings = control.settings;
        switch (which) {
            case MINIMUM -> {
                settings.minimumValue.set(value);
                for (int i = 0; i < settings.controlType.limitCount(); i++) {
                    settings.maximumValue.values[i] =
                            Math.max(settings.maximumValue.values[i], settings.minimumValue.values[i]);
                }
                notify(RigHierarchyListener.Change.CONTROL_SETTINGS_CHANGED, control);
            }
            case MAXIMUM -> {
                settings.maximumValue.set(value);
                for (int i = 0; i < settings.controlType.limitCount(); i++) {
                    settings.minimumValue.values[i] =
                            Math.min(settings.minimumValue.values[i], settings.maximumValue.values[i]);
                }
                notify(RigHierarchyListener.Change.CONTROL_SETTINGS_CHANGED, control);
            }
            default -> {
                boolean initial = which == RigControlValueType.INITIAL;
                valueScratch.set(value);
                valueScratch.applyLimits(settings);
                valueScratch.toTransform(settings.controlType, settings.primaryAxis, settings.rotationOrder(), sApi);
                boolean keepEuler = usePreferredEulerAngles;
                usePreferredEulerAngles = false;
                try {
                    setTransform(control, initial ? IL : CL, sApi, true);
                } finally {
                    usePreferredEulerAngles = keepEuler;
                }
                Vector3f preferred = initial ? control.initialPreferredEuler : control.preferredEuler;
                switch (settings.controlType) {
                    // the angles as given, winding and all
                    case ROTATOR ->
                        preferred.set(valueScratch.values[0], valueScratch.values[1], valueScratch.values[2]);
                    case EULER_TRANSFORM ->
                        preferred.set(valueScratch.values[3], valueScratch.values[4], valueScratch.values[5]);
                    // given as a quaternion: the angles follow it
                    case TRANSFORM, TRANSFORM_NO_SCALE ->
                        settings.rotationOrder().fromQuaternion(valueScratch.rotation, preferred, preferred);
                    default -> {}
                }
            }
        }
    }

    /** Replaces a control's settings and tells whoever listens. The control's value is left as it is. */
    public void setControlSettings(RigControlElement control, RigControlSettings settings) {
        if (control.settings.sameAs(settings)) {
            return;
        }
        boolean wasVisible = control.settings.isVisible();
        control.settings.set(settings);
        control.settings.setupLimitsForType();
        notify(RigHierarchyListener.Change.CONTROL_SETTINGS_CHANGED, control);
        if (wasVisible != control.settings.isVisible()) {
            notify(RigHierarchyListener.Change.CONTROL_VISIBILITY_CHANGED, control);
        }
    }

    public void setControlVisibility(RigControlElement control, boolean visible) {
        if (control.settings.shapeVisible == visible) {
            return;
        }
        control.settings.shapeVisible = visible;
        notify(RigHierarchyListener.Change.CONTROL_VISIBILITY_CHANGED, control);
    }

    /** Changes the colour a control's shape is drawn in, as {@code 0xAARRGGBB}. */
    public void setControlShapeColor(RigControlElement control, int argb) {
        if (control.settings.shapeColor == argb) {
            return;
        }
        control.settings.shapeColor = argb;
        notify(RigHierarchyListener.Change.CONTROL_SETTINGS_CHANGED, control);
    }

    /** Changes which shape of the rig's shape library is drawn for a control. */
    public void setControlShapeName(RigControlElement control, String name) {
        if (control.settings.shapeName.equals(name)) {
            return;
        }
        control.settings.shapeName = name;
        notify(RigHierarchyListener.Change.CONTROL_SETTINGS_CHANGED, control);
    }

    /** Replaces the list of controls a proxy control drives. */
    public void setControlDrivenControls(RigControlElement control, List<RigElementKey> driven) {
        if (control.settings.drivenControls.equals(driven)) {
            return;
        }
        control.settings.drivenControls.clear();
        control.settings.drivenControls.addAll(driven);
        notify(RigHierarchyListener.Change.CONTROL_SETTINGS_CHANGED, control);
    }

    /**
     * The animation channels shown with a control: those that hang under it, in the order they were put there, and
     * after them, unless only its own are asked for, those listed under it besides
     * ({@link RigHierarchyController#addChannelHost}), each after what it hangs under.
     *
     * @return {@code dest}, emptied and filled
     * @implNote Unreal's {@code URigHierarchy::GetAnimationChannels}.
     */
    public List<RigControlElement> getAnimationChannels(
            RigControlElement control, boolean onlyDirectChildren, List<RigControlElement> dest) {
        dest.clear();
        for (int i = 0, n = control.childCount(); i < n; i++) {
            if (control.child(i) instanceof RigControlElement child && child.isAnimationChannel()) {
                dest.add(child);
            }
        }
        if (onlyDirectChildren) {
            return dest;
        }
        List<RigElement> all = traversed();
        for (int i = 0, n = all.size(); i < n; i++) {
            if (all.get(i) instanceof RigControlElement channel && channel.isAnimationChannel()) {
                List<RigControlSettings.Space> hosts = channel.settings.availableSpaces;
                for (int j = 0, m = hosts.size(); j < m; j++) {
                    if (hosts.get(j).key().equals(control.key())) {
                        dest.add(channel);
                        break;
                    }
                }
            }
        }
        return dest;
    }

    /**
     * Whether the hierarchy keeps a control's Euler angles as they were set, winding and all. On unless a rig layered
     * on another turns it off: there the angles are differences and have no winding of their own.
     */
    public void setUsePreferredEulerAngles(boolean use) {
        usePreferredEulerAngles = use;
    }

    private void applyLimits(RigControlElement control, Trs local, boolean initial) {
        RigControlSettings settings = control.settings;
        boolean any = false;
        for (RigControlLimit limit : settings.limitEnabled) {
            if (limit.any()) {
                any = true;
                break;
            }
        }
        if (!any) {
            return;
        }
        valueScratch.setIdentity(settings.controlType);
        if (usePreferredEulerAngles && settings.controlType.isEuler()) {
            // limited as the angles the control is wound to, not as the ones a quaternion gives back: a control
            // at 200° under a limit of 0° to 270° is inside it
            Vector3f preferred = initial ? control.initialPreferredEuler : control.preferredEuler;
            int at = settings.controlType == RigControlType.ROTATOR ? 0 : 3;
            valueScratch.values[at] = preferred.x;
            valueScratch.values[at + 1] = preferred.y;
            valueScratch.values[at + 2] = preferred.z;
        }
        valueScratch.fromTransform(local, settings.controlType, settings.primaryAxis, settings.rotationOrder());
        if (valueScratch.applyLimits(settings)) {
            valueScratch.toTransform(settings.controlType, settings.primaryAxis, settings.rotationOrder(), local);
        }
    }

    // -------------------------------------------------------------------------------------------------- curves

    /** A curve's value; zero for one that has none. */
    public float getCurveValue(RigCurveElement curve) {
        return curve.valueSet ? curve.value : 0f;
    }

    public boolean isCurveValueSet(RigCurveElement curve) {
        return curve.valueSet;
    }

    public void setCurveValue(RigCurveElement curve, float value) {
        if (recordCurveChanges) {
            recordChangedCurve(curve.subIndex);
        }
        curve.value = value;
        curve.valueSet = true;
    }

    /** Takes a curve's value away, so that it is not sent on. */
    public void unsetCurveValue(RigCurveElement curve) {
        curve.valueSet = false;
        curve.value = 0f;
    }

    /** Gives every curve a value of zero. */
    public void resetCurveValues() {
        // by index, here and below: these run every frame, and a loop over the list would make an iterator each time
        ArrayList<RigElement> curves = byType[RigElementType.CURVE.ordinal()];
        for (int i = 0, n = curves.size(); i < n; i++) {
            RigCurveElement curve = (RigCurveElement) curves.get(i);
            curve.value = 0f;
            curve.valueSet = true;
        }
    }

    /** Takes every curve's value away: what a host does before it writes the incoming animation's curves. */
    public void unsetCurveValues() {
        ArrayList<RigElement> curves = byType[RigElementType.CURVE.ordinal()];
        for (int i = 0, n = curves.size(); i < n; i++) {
            RigCurveElement curve = (RigCurveElement) curves.get(i);
            curve.value = 0f;
            curve.valueSet = false;
        }
        changedCurveCount = 0;
    }

    /**
     * Whether writes to curves are noted, for a host that then sends on only the curves a rig wrote
     * ({@link #changedCurveCount}).
     */
    public void setRecordCurveChanges(boolean record) {
        recordCurveChanges = record;
    }

    public int changedCurveCount() {
        return changedCurveCount;
    }

    /** The {@code i}-th curve written since the changes were last cleared. */
    public RigCurveElement changedCurve(int i) {
        if (i < 0 || i >= changedCurveCount) {
            throw new IndexOutOfBoundsException(i);
        }
        return (RigCurveElement) byType[RigElementType.CURVE.ordinal()].get(changedCurves[i]);
    }

    public void clearChangedCurves() {
        changedCurveCount = 0;
    }

    private void recordChangedCurve(int subIndex) {
        for (int i = 0; i < changedCurveCount; i++) {
            if (changedCurves[i] == subIndex) {
                return;
            }
        }
        if (changedCurveCount == changedCurves.length) {
            changedCurves = Arrays.copyOf(changedCurves, changedCurveCount * 2);
        }
        changedCurves[changedCurveCount++] = subIndex;
    }

    // ------------------------------------------------------------------------------------------ parents, spaces

    /** The parent an element follows right now: the first whose weight is not nothing. Null for none. */
    @Nullable
    public RigTransformElement activeParent(RigTransformElement element) {
        if (element instanceof RigMultiParentElement multi) {
            for (int i = 0; i < multi.constraintCount; i++) {
                if (!multi.constraints[i].weight.isAlmostZero()) {
                    return multi.constraints[i].parent;
                }
            }
            return null;
        }
        return ((RigSingleParentElement) element).parent;
    }

    /**
     * Sets how much one parent of a null or a control counts.
     *
     * @param affectChildren true: the element keeps its local transform, so it jumps to where the new mix of parents
     *                       puts it; false: it keeps its place and its local transform changes
     * @return whether anything changed: false for a weight already in force, for an animation channel (which is a
     *     number, not a place), and for a weight that would make the element follow something that follows it
     */
    public boolean setParentWeight(
            RigMultiParentElement child,
            int parentIndex,
            RigElementWeight weight,
            boolean initial,
            boolean affectChildren) {
        if (parentIndex < 0 || parentIndex >= child.constraintCount) {
            return false;
        }
        if (child instanceof RigControlElement control && control.isAnimationChannel()) {
            return false;
        }
        RigParentConstraint constraint = child.constraints[parentIndex];
        float location = Math.max(weight.location, 0f);
        float rotation = Math.max(weight.rotation, 0f);
        float scale = Math.max(weight.scale, 0f);
        RigElementWeight target = constraint.weight(initial);
        if (Math.abs(location - target.location) <= SMALL
                && Math.abs(rotation - target.rotation) <= SMALL
                && Math.abs(scale - target.scale) <= SMALL) {
            return false;
        }
        boolean nothing = location <= SMALL && rotation <= SMALL && scale <= SMALL;
        if (!initial && !nothing && isParentedTo(constraint.parent, child)) {
            return false;
        }
        int local = initial ? IL : CL;
        int global = local | 2;
        int keep = affectChildren ? local : global;
        if (child instanceof RigControlElement control) {
            // the offset keeps its local transform either way: it is where the control rests under its parents
            cleanOffset(control, local);
        }
        clean(child, keep);
        propagateDirtyFlags(child, initial, affectChildren, true, true);
        dirty[keep ^ 2][child.slot] = true;
        target.set(location, rotation, scale);
        if (child instanceof RigControlElement control) {
            dirty[global][control.offsetSlot] = true;
            dirty[global][control.shapeSlot] = true;
        }
        parentWeightVersion++;
        poseVersion++;
        notify(RigHierarchyListener.Change.PARENT_WEIGHTS_CHANGED, child);
        return true;
    }

    /**
     * Makes one parent the only one an element follows: a space switch. The element keeps its place.
     *
     * <p>A parent the element does not have yet is added first, which is the one change of topology a running rig may
     * make outside its construction.
     *
     * @return false when {@code parent} follows {@code child}, when the child is an animation channel, and when the
     *     element already follows that parent alone (nothing to do)
     */
    public boolean switchToParent(RigMultiParentElement child, RigTransformElement parent, boolean initial) {
        return switchToParent(child, parent, initial, false);
    }

    /**
     * {@link #switchToParent(RigMultiParentElement, RigTransformElement, boolean)}, saying what the element keeps.
     *
     * @param affectChildren true: the element keeps its local transform and jumps; false: it keeps its place
     */
    public boolean switchToParent(
            RigMultiParentElement child, RigTransformElement parent, boolean initial, boolean affectChildren) {
        if (child instanceof RigControlElement control && control.isAnimationChannel()) {
            return false;
        }
        if (parent == child || isParentedTo(parent, child)) {
            return false;
        }
        int index = child.indexOfParent(parent);
        if (index < 0) {
            boolean enabled = controllerEnabled;
            controllerEnabled = true;
            try {
                if (!controller.addParent(child, parent, 0f, true)) {
                    return false;
                }
            } finally {
                controllerEnabled = enabled;
            }
            index = child.indexOfParent(parent);
        }
        boolean changed = false;
        // the others let go first, so the element is never following a mix it was not asked for
        for (int i = 0; i < child.constraintCount; i++) {
            if (i != index) {
                changed |= setParentWeight(child, i, weightNone, initial, affectChildren);
            }
        }
        changed |= setParentWeight(child, index, weightFull, initial, affectChildren);
        return changed;
    }

    /** Switches back to the first parent, the one the element was made under. */
    public boolean switchToDefaultParent(RigMultiParentElement child, boolean initial) {
        return child.constraintCount > 0 && switchToParent(child, child.constraints[0].parent, initial);
    }

    /** Parks an element under the world, so that it stays put while the rig moves. */
    public boolean switchToWorldSpace(RigMultiParentElement child, boolean initial) {
        return switchToParent(child, worldSpaceReference(), initial);
    }

    /**
     * The reference that stands for the world, made the first time it is asked for. Whoever hosts the rig gives it
     * its place ({@link #setReferenceSource}); until then it sits at the rig's origin.
     */
    public RigReferenceElement worldSpaceReference() {
        if (byKey.get(WORLD_SPACE) instanceof RigReferenceElement existing) {
            return existing;
        }
        boolean enabled = controllerEnabled;
        controllerEnabled = true;
        try {
            return controller.addReference(WORLD_SPACE.name(), null);
        } finally {
            controllerEnabled = enabled;
        }
    }

    public void setReferenceSource(RigReferenceElement reference, @Nullable RigReferenceElement.Source source) {
        reference.source = source;
    }

    /**
     * Asks every reference where it is and writes the answers in, initial and current. A host calls this once before
     * each run, when the things referred to have settled for the frame.
     */
    public void updateReferences() {
        ArrayList<RigElement> references = byType[RigElementType.REFERENCE.ordinal()];
        for (int i = 0, n = references.size(); i < n; i++) {
            RigReferenceElement reference = (RigReferenceElement) references.get(i);
            if (reference.source == null) {
                continue;
            }
            reference.source.transform(true, sApi);
            setTransform(reference, IG, sApi, true);
            reference.source.transform(false, sApi);
            setTransform(reference, CG, sApi, true);
        }
    }

    /**
     * Whether {@code element} is {@code ancestor} or below it by any chain of parents, followed right now or not.
     * What a reparent or a space switch asks before it makes a loop.
     */
    public boolean isParentedTo(RigTransformElement element, RigTransformElement ancestor) {
        if (element == ancestor) {
            return true;
        }
        for (int i = 0, n = element.parentCount(); i < n; i++) {
            if (isParentedTo(element.parent(i), ancestor)) {
                return true;
            }
        }
        return false;
    }

    // --------------------------------------------------------------------------------------------- reset, copy

    /**
     * Puts the current pose of every element of the given types back to its initial one, parent weights and control
     * offsets included.
     *
     * <p>A null or a control that is not reset and hangs under something that is keeps its local transform and so
     * moves with it: a control under a bone still sits where it sat relative to that bone. Anything else under a
     * reset parent (a socket under a bone) is reset with it. What is reset under something that is not takes its
     * initial local transform under where that parent is now.
     *
     * @param typeMask the types to reset: {@link RigElementType#ALL}, or {@code RigElementType.BONE.mask} for what a
     *                 host does to bones before it writes each frame's pose in
     * @implNote Unreal's {@code ResetPoseToInitial}. There, a bone reset under a control that is not copies its
     *     initial global transform as well, which leaves it where the rig was authored rather than under the
     *     control; here it follows the control.
     */
    public void resetPoseToInitial(int typeMask) {
        if ((typeMask & RigElementType.TRANSFORMS) == RigElementType.TRANSFORMS) {
            int floats = slotCount * STRIDE;
            System.arraycopy(transforms[IL], 0, transforms[CL], 0, floats);
            System.arraycopy(transforms[IG], 0, transforms[CG], 0, floats);
            System.arraycopy(dirty[IL], 0, dirty[CL], 0, slotCount);
            System.arraycopy(dirty[IG], 0, dirty[CG], 0, slotCount);
            for (int i = 0; i < size; i++) {
                resetWeights(elements[i]);
            }
            poseVersion++;
            return;
        }
        ResetPlan plan = null;
        for (ResetPlan each : resetPlans) {
            if (each != null && each.mask == typeMask && each.topology == topologyVersion) {
                plan = each;
                break;
            }
        }
        if (plan == null) {
            plan = planReset(typeMask);
            resetPlans[nextResetPlan] = plan;
            nextResetPlan = (nextResetPlan + 1) % resetPlans.length;
        }
        // First, while everything is still where it was: what is going to move along keeps its local transform, so
        // that has to be read now.
        for (RigTransformElement retained : plan.retainLocal) {
            if (retained instanceof RigControlElement control) {
                cleanOffset(control, CL);
            }
            clean(retained, CL);
            propagateDirtyFlags(retained, false, true, true, false);
        }
        for (RigTransformElement element : plan.localOnly) {
            if (element instanceof RigControlElement control) {
                cleanOffset(control, IL);
            }
            clean(element, IL);
            propagateDirtyFlags(element, false, true, true, false);
        }
        // Then the changes.
        for (RigTransformElement retained : plan.retainLocal) {
            if (isElementDirty(retained, CG)) {
                continue;
            }
            markElementDirty(retained, CG);
            propagateDirtyFlags(retained, false, true, false, true);
        }
        for (RigTransformElement element : plan.whole) {
            copyInitialToCurrent(element);
        }
        for (RigTransformElement element : plan.localOnly) {
            copyInitialLocalToCurrent(element);
        }
        poseVersion++;
    }

    private ResetPlan planReset(int typeMask) {
        ArrayList<RigTransformElement> retain = new ArrayList<>();
        ArrayList<RigTransformElement> whole = new ArrayList<>();
        ArrayList<RigTransformElement> localOnly = new ArrayList<>();
        // 0 = not decided, 1 = reset and so is everything above it, 2 = reset under something that is not, 3 = stays
        byte[] state = new byte[size];
        for (int i = 0; i < size; i++) {
            if (!(elements[i] instanceof RigTransformElement element)) {
                continue;
            }
            byte decided = resetState(element, typeMask, state);
            if (decided == 1) {
                whole.add(element);
            } else if (decided == 2) {
                localOnly.add(element);
            } else {
                for (int p = 0, n = element.parentCount(); p < n; p++) {
                    if (state[element.parent(p).index] != 3) {
                        retain.add(element);
                        break;
                    }
                }
            }
        }
        return new ResetPlan(
                typeMask,
                topologyVersion,
                retain.toArray(new RigTransformElement[0]),
                whole.toArray(new RigTransformElement[0]),
                localOnly.toArray(new RigTransformElement[0]));
    }

    private byte resetState(RigTransformElement element, int typeMask, byte[] state) {
        byte known = state[element.index];
        if (known != 0) {
            return known;
        }
        boolean allAbove = true;
        boolean anyAbove = false;
        for (int p = 0, n = element.parentCount(); p < n; p++) {
            byte above = resetState(element.parent(p), typeMask, state);
            allAbove &= above == 1;
            anyAbove |= above != 3;
        }
        boolean reset = element.type().in(typeMask) || (anyAbove && !(element instanceof RigMultiParentElement));
        byte decided = !reset ? 3 : allAbove ? (byte) 1 : (byte) 2;
        state[element.index] = decided;
        return decided;
    }

    private void copyInitialToCurrent(RigTransformElement element) {
        copySlotInitialToCurrent(element.slot);
        if (element instanceof RigControlElement control) {
            copySlotInitialToCurrent(control.offsetSlot);
            copySlotInitialToCurrent(control.shapeSlot);
        }
        resetWeights(element);
    }

    /** For an element reset under a parent that was not: the initial local transform, under where the parent is. */
    private void copyInitialLocalToCurrent(RigTransformElement element) {
        int at = element.slot * STRIDE;
        System.arraycopy(transforms[IL], at, transforms[CL], at, STRIDE);
        dirty[CL][element.slot] = false;
        dirty[CG][element.slot] = true;
        if (element instanceof RigControlElement control) {
            int offsetAt = control.offsetSlot * STRIDE;
            System.arraycopy(transforms[IL], offsetAt, transforms[CL], offsetAt, STRIDE);
            dirty[CL][control.offsetSlot] = false;
            dirty[CG][control.offsetSlot] = true;
            copySlotInitialToCurrent(control.shapeSlot);
            dirty[CG][control.shapeSlot] = true;
        }
        resetWeights(element);
        propagateDirtyFlags(element, false, true, false, true);
    }

    private void copySlotInitialToCurrent(int slot) {
        int at = slot * STRIDE;
        System.arraycopy(transforms[IL], at, transforms[CL], at, STRIDE);
        System.arraycopy(transforms[IG], at, transforms[CG], at, STRIDE);
        dirty[CL][slot] = dirty[IL][slot];
        dirty[CG][slot] = dirty[IG][slot];
    }

    private static void resetWeights(RigElement element) {
        if (element instanceof RigMultiParentElement multi) {
            for (int c = 0; c < multi.constraintCount; c++) {
                multi.constraints[c].weight.set(multi.constraints[c].initialWeight);
            }
        }
        if (element instanceof RigControlElement control) {
            control.preferredEuler.set(control.initialPreferredEuler);
        }
    }

    /**
     * Makes this hierarchy a copy of {@code source}: the same elements under the same parents with the same poses,
     * settings and metadata. Everything held from before (elements, cached lookups) is invalid afterwards.
     *
     * <p>How a rig instance gets its own hierarchy from its asset's, and how it gets it back before a construction.
     */
    public void copyFrom(RigHierarchy source) {
        clearElements();
        ensureElementCapacity(source.size);
        for (int i = 0; i < source.size; i++) {
            RigElement from = source.elements[i];
            RigElement to = newElement(from.key, from instanceof RigBoneElement bone ? bone.boneType : null);
            to.createdAtInstruction = from.createdAtInstruction;
            if (from.metadata != null) {
                to.metadata = new LinkedHashMap<>(from.metadata);
            }
            if (from instanceof RigControlElement fromControl) {
                RigControlElement toControl = (RigControlElement) to;
                toControl.settings.set(fromControl.settings);
                toControl.preferredEuler.set(fromControl.preferredEuler);
                toControl.initialPreferredEuler.set(fromControl.initialPreferredEuler);
            } else if (from instanceof RigCurveElement fromCurve) {
                ((RigCurveElement) to).value = fromCurve.value;
                ((RigCurveElement) to).valueSet = fromCurve.valueSet;
            } else if (from instanceof RigConnectorElement fromConnector) {
                RigConnectorElement toConnector = (RigConnectorElement) to;
                toConnector.description = fromConnector.description;
                toConnector.primary = fromConnector.primary;
                toConnector.optional = fromConnector.optional;
                toConnector.array = fromConnector.array;
            } else if (from instanceof RigReferenceElement fromReference) {
                ((RigReferenceElement) to).source = fromReference.source;
            }
            register(to);
        }
        // parents second: an element may be listed before its parent
        for (int i = 0; i < source.size; i++) {
            if (!(source.elements[i] instanceof RigTransformElement from)) {
                continue;
            }
            RigTransformElement to = (RigTransformElement) elements[i];
            if (from instanceof RigSingleParentElement fromSingle) {
                if (fromSingle.parent != null) {
                    RigTransformElement parent = (RigTransformElement) elements[fromSingle.parent.index];
                    ((RigSingleParentElement) to).parent = parent;
                    parent.addDependent(to);
                }
            } else {
                RigMultiParentElement fromMulti = (RigMultiParentElement) from;
                RigMultiParentElement toMulti = (RigMultiParentElement) to;
                for (int c = 0; c < fromMulti.constraintCount; c++) {
                    RigParentConstraint fromConstraint = fromMulti.constraints[c];
                    RigTransformElement parent = (RigTransformElement) elements[fromConstraint.parent.index];
                    RigParentConstraint constraint = toMulti.addConstraint(parent);
                    constraint.weight.set(fromConstraint.weight);
                    constraint.initialWeight.set(fromConstraint.initialWeight);
                    constraint.displayLabel = fromConstraint.displayLabel;
                    parent.addDependent(to);
                }
            }
            // by slot rather than in bulk: an element reordered since its slot was handed out is not where its
            // storage is
            copySlotFrom(source, from.slot, to.slot);
            if (from instanceof RigControlElement fromControl) {
                copySlotFrom(source, fromControl.offsetSlot, ((RigControlElement) to).offsetSlot);
                copySlotFrom(source, fromControl.shapeSlot, ((RigControlElement) to).shapeSlot);
            }
        }
        topologyVersion++;
        parentWeightVersion++;
        metadataVersion++;
        poseVersion++;
        notify(RigHierarchyListener.Change.HIERARCHY_RESET, null);
    }

    private void copySlotFrom(RigHierarchy source, int from, int to) {
        for (int t = 0; t < RigTransformType.COUNT; t++) {
            System.arraycopy(source.transforms[t], from * STRIDE, transforms[t], to * STRIDE, STRIDE);
            dirty[t][to] = source.dirty[t][from];
        }
    }

    /**
     * Copies poses from another hierarchy, element by element by key. Elements the other does not have keep theirs.
     *
     * @param current whether to copy current transforms and curve values
     * @param initial whether to copy initial transforms
     * @param weights whether to copy parent weights, for the parents both sides have
     */
    public void copyPose(RigHierarchy source, boolean current, boolean initial, boolean weights) {
        for (int i = 0; i < size; i++) {
            RigElement to = elements[i];
            RigElement from = source.byKey.get(to.key);
            if (from == null) {
                continue;
            }
            if (to instanceof RigCurveElement toCurve && from instanceof RigCurveElement fromCurve) {
                if (current) {
                    toCurve.value = fromCurve.value;
                    toCurve.valueSet = fromCurve.valueSet;
                }
                continue;
            }
            if (!(to instanceof RigTransformElement toTransform)
                    || !(from instanceof RigTransformElement fromTransform)) {
                continue;
            }
            if (weights
                    && to instanceof RigMultiParentElement toMulti
                    && from instanceof RigMultiParentElement fromMulti) {
                for (int c = 0; c < toMulti.constraintCount; c++) {
                    int other = indexOfParentByKey(fromMulti, toMulti.constraints[c].parent.key);
                    if (other >= 0) {
                        setParentWeight(toMulti, c, fromMulti.constraints[other].initialWeight, true, true);
                        setParentWeight(toMulti, c, fromMulti.constraints[other].weight, false, true);
                    }
                }
            }
            if (to instanceof RigControlElement toControl && from instanceof RigControlElement fromControl) {
                // each half by itself: an initial pose copied alone leaves the current one as it is
                if (initial) {
                    source.getControlOffsetTransform(fromControl, RigTransformType.INITIAL_LOCAL, sApi);
                    setControlOffset(toControl, IL, sApi, true, false);
                    source.getControlShapeTransform(fromControl, RigTransformType.INITIAL_LOCAL, sApi);
                    setControlShape(toControl, IL, sApi, false);
                    toControl.initialPreferredEuler.set(fromControl.initialPreferredEuler);
                }
                if (current) {
                    source.getControlOffsetTransform(fromControl, RigTransformType.CURRENT_LOCAL, sApi);
                    setControlOffset(toControl, CL, sApi, true, false);
                    source.getControlShapeTransform(fromControl, RigTransformType.CURRENT_LOCAL, sApi);
                    setControlShape(toControl, CL, sApi, false);
                    toControl.preferredEuler.set(fromControl.preferredEuler);
                }
            }
            boolean keepEuler = usePreferredEulerAngles;
            usePreferredEulerAngles = false;
            if (initial) {
                source.getTransform(fromTransform, RigTransformType.INITIAL_LOCAL, sApi);
                setTransform(toTransform, IL, sApi, true);
            }
            if (current) {
                source.getTransform(fromTransform, RigTransformType.CURRENT_LOCAL, sApi);
                setTransform(toTransform, CL, sApi, true);
            }
            usePreferredEulerAngles = keepEuler;
        }
    }

    /**
     * Puts back the current values another hierarchy has for the elements of the given types that both have: a
     * transform's local transform, a control's preferred angles with it, and a curve's value. Nothing else of an
     * element: a control's offset and shape stay as they are here, and so does every element of another type.
     *
     * @implNote Unreal's {@code URigHierarchy::SetPose(Pose, CurrentLocal)} for a pose taken of those types.
     */
    public void restoreCurrentValues(RigHierarchy source, int typeMask) {
        for (int i = 0; i < size; i++) {
            RigElement to = elements[i];
            if ((to.type().mask & typeMask) == 0) {
                continue;
            }
            RigElement from = source.byKey.get(to.key);
            if (from == null) {
                continue;
            }
            if (to instanceof RigCurveElement toCurve && from instanceof RigCurveElement fromCurve) {
                toCurve.value = fromCurve.value;
                toCurve.valueSet = fromCurve.valueSet;
                continue;
            }
            if (!(to instanceof RigTransformElement toTransform)
                    || !(from instanceof RigTransformElement fromTransform)) {
                continue;
            }
            if (to instanceof RigControlElement toControl && from instanceof RigControlElement fromControl) {
                toControl.preferredEuler.set(fromControl.preferredEuler);
            }
            boolean keepEuler = usePreferredEulerAngles;
            usePreferredEulerAngles = false;
            source.getTransform(fromTransform, RigTransformType.CURRENT_LOCAL, sApi);
            setTransform(toTransform, CL, sApi, true);
            usePreferredEulerAngles = keepEuler;
        }
    }

    private static int indexOfParentByKey(RigMultiParentElement element, RigElementKey parent) {
        for (int i = 0; i < element.constraintCount; i++) {
            if (element.constraints[i].parent.key.equals(parent)) {
                return i;
            }
        }
        return -1;
    }

    // ---------------------------------------------------------------------------------------- whole-pose access

    /**
     * The first of three steps by which a host writes a whole pose in without walking the tree once per bone: brings
     * every current local transform up to date, so that what is not written keeps its place under what is. Then
     * {@link #writeLocal} for each bone, then {@link #endPoseWrite}.
     *
     * @implNote Unreal's pose adapter does the same three things ({@code MarkDependentsDirty},
     *     {@code CopyBonesFrom}, {@code UpdateDirtyStates}); it shares the pose's memory where this copies ten floats
     *     a bone.
     */
    public void beginPoseWrite() {
        for (int i = 0; i < size; i++) {
            if (!(elements[i] instanceof RigTransformElement element)) {
                continue;
            }
            if (element instanceof RigControlElement control) {
                cleanOffset(control, CL);
            }
            clean(element, CL);
        }
    }

    /** Stores a current local transform between {@link #beginPoseWrite} and {@link #endPoseWrite}. */
    public void writeLocal(
            RigTransformElement element,
            float tx,
            float ty,
            float tz,
            float rx,
            float ry,
            float rz,
            float rw,
            float sx,
            float sy,
            float sz) {
        float[] a = transforms[CL];
        int at = element.slot * STRIDE;
        a[at] = tx;
        a[at + 1] = ty;
        a[at + 2] = tz;
        a[at + 3] = rx;
        a[at + 4] = ry;
        a[at + 5] = rz;
        a[at + 6] = rw;
        a[at + 7] = sx;
        a[at + 8] = sy;
        a[at + 9] = sz;
    }

    /** Marks every current global transform stale: all of them now follow from the local ones. */
    public void endPoseWrite() {
        for (int i = 0; i < size; i++) {
            if (!(elements[i] instanceof RigTransformElement element)) {
                continue;
            }
            dirty[CG][element.slot] = true;
            if (element instanceof RigControlElement control) {
                dirty[CG][control.offsetSlot] = true;
                dirty[CG][control.shapeSlot] = true;
            }
        }
        poseVersion++;
    }

    /**
     * Copies an element's current local transform into {@code dest} at {@code at} as {@link #STRIDE} floats
     * (translation, rotation x y z w, scale), computing it first if stale: how a host reads a pose out without a
     * {@link Trs} per bone.
     */
    public void readLocal(RigTransformElement element, float[] dest, int at) {
        clean(element, CL);
        System.arraycopy(transforms[CL], element.slot * STRIDE, dest, at, STRIDE);
    }

    // ------------------------------------------------------------------------------------------- snapshots

    /**
     * Takes a snapshot of where elements are and what curves are, into {@code dest}: every element of the types
     * asked for that has a transform or is a curve, in the order they were made.
     *
     * @param initial  whether to take them as the rig starts out rather than as they are now
     * @param typeMask the types to take, as {@link RigElementType#mask}s
     * @param items    the only elements to take; null or empty for all of them
     * @implNote Unreal's {@code URigHierarchy::GetPose}. A curve with no value is kept as having none, where
     *     Unreal's pose has it as nothing and so gives it a value when it is put back.
     */
    public RigPose getPose(
            boolean initial, int typeMask, @Nullable java.util.Collection<RigElementKey> items, RigPose dest) {
        dest.clear();
        boolean all = items == null || items.isEmpty();
        for (int i = 0; i < size; i++) {
            RigElement element = elements[i];
            if (!element.type().in(typeMask) || !(all || items.contains(element.key))) {
                continue;
            }
            if (element instanceof RigTransformElement transform) {
                int at = dest.add(element.key);
                getTransform(transform, RigTransformType.local(initial), dest.local(at));
                getTransform(transform, RigTransformType.global(initial), dest.global(at));
                RigTransformElement parent = activeParent(transform);
                if (parent != null) {
                    dest.setActiveParent(at, parent.key);
                }
            } else if (element instanceof RigCurveElement curve) {
                dest.setCurveValue(dest.add(element.key), curve.valueSet ? curve.value : Float.NaN);
            }
        }
        return dest;
    }

    /**
     * Puts elements where a snapshot has them, and curves at what it has them as. A null or a control that followed
     * another parent when the snapshot was taken is switched back to that parent first. What hangs under an element
     * moves with it. Elements the rig no longer has are passed over.
     *
     * @param global   whether elements go where they were in the rig's space, or to how they stood from their
     *                 parents
     * @param typeMask the types to put back
     * @param items    the only elements to put back; null or empty for all the snapshot has
     * @param weight   how much of the way to go from where each is; curves are set whole
     * @implNote Unreal's {@code URigHierarchy::SetPose}.
     */
    public void setPose(
            RigPose pose,
            boolean global,
            int typeMask,
            @Nullable java.util.Collection<RigElementKey> items,
            float weight) {
        float t = Math.min(weight, 1f);
        if (t < SMALL) {
            return;
        }
        boolean all = items == null || items.isEmpty();
        RigTransformType type = RigTransformType.global(false);
        if (!global) {
            type = RigTransformType.local(false);
        }
        for (int i = 0, n = pose.size(); i < n; i++) {
            RigElementKey key = pose.key(i);
            if (!key.type().in(typeMask) || !(all || items.contains(key))) {
                continue;
            }
            RigElement element = byKey.get(key);
            if (element instanceof RigTransformElement transform) {
                if (transform instanceof RigMultiParentElement multi
                        && byKey.get(pose.activeParent(i)) instanceof RigTransformElement followed
                        && activeParent(multi) != followed) {
                    switchToParent(multi, followed, false);
                }
                Trs target = global ? pose.global(i) : pose.local(i);
                if (t < 1f - 1e-6f) {
                    getTransform(transform, type, poseFrom);
                    target = poseBlended.lerp(poseFrom, target, t);
                }
                setTransform(transform, type, target, true);
            } else if (element instanceof RigCurveElement curve) {
                float value = pose.curveValue(i);
                if (Float.isNaN(value)) {
                    unsetCurveValue(curve);
                } else {
                    setCurveValue(curve, value);
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------------------ metadata

    /**
     * Stores a named value on an element: a number, a name, a vector, a key, or a list of one of those. What a
     * construction leaves for the solve to find, and what tags are kept as.
     *
     * @return whether an entry was made or changed type or a list was written, which is what
     *     {@link #metadataVersion} counts
     */
    public boolean setMetadata(RigElement element, String name, Object value) {
        if (element.metadata == null) {
            element.metadata = new LinkedHashMap<>();
        }
        Object before = element.metadata.put(name, value);
        // a list always counts: what it is a list of is part of its type and its class does not say, and which
        // elements have a tag (the tags are a list) is something lists are kept of
        if (before == null || before.getClass() != value.getClass() || value instanceof List<?>) {
            metadataVersion++;
            return true;
        }
        return false;
    }

    /** The value stored under {@code name}, or null. */
    @Nullable
    public Object getMetadata(RigElement element, String name) {
        return element.metadata == null ? null : element.metadata.get(name);
    }

    /** The value stored under {@code name} when it is a {@code type}, else {@code fallback}. */
    public <T> T getMetadata(RigElement element, String name, Class<T> type, T fallback) {
        Object value = getMetadata(element, name);
        return type.isInstance(value) ? type.cast(value) : fallback;
    }

    public boolean removeMetadata(RigElement element, String name) {
        if (element.metadata != null && element.metadata.remove(name) != null) {
            metadataVersion++;
            return true;
        }
        return false;
    }

    /** Removes everything stored on an element, its tags with the rest. */
    public boolean removeAllMetadata(RigElement element) {
        if (element.metadata == null || element.metadata.isEmpty()) {
            return false;
        }
        element.metadata.clear();
        metadataVersion++;
        return true;
    }

    /** The names of everything stored on an element. */
    public List<String> metadataNames(RigElement element) {
        return element.metadata == null ? List.of() : List.copyOf(element.metadata.keySet());
    }

    @SuppressWarnings("unchecked")
    public List<String> tags(RigElement element) {
        return getMetadata(element, TAGS_METADATA) instanceof List<?> tags ? (List<String>) tags : List.of();
    }

    public boolean hasTag(RigElement element, String tag) {
        return tags(element).contains(tag);
    }

    public boolean setTag(RigElement element, String tag) {
        List<String> tags = new ArrayList<>(tags(element));
        if (tags.contains(tag)) {
            return false;
        }
        tags.add(tag);
        setMetadata(element, TAGS_METADATA, Collections.unmodifiableList(tags));
        return true;
    }

    public boolean removeTag(RigElement element, String tag) {
        List<String> tags = new ArrayList<>(tags(element));
        if (!tags.remove(tag)) {
            return false;
        }
        setMetadata(element, TAGS_METADATA, Collections.unmodifiableList(tags));
        return true;
    }

    // ------------------------------------------------------------------------------------------ lazy evaluation

    private void clean(RigTransformElement e, int type) {
        if (dirty[type][e.slot]) {
            compute(e, type);
        }
    }

    /** Derives the stale half of a pair from the other half and the parents. */
    private void compute(RigTransformElement e, int type) {
        int local = type & 1;
        int global = local | 2;
        int slot = e.slot;
        if (type < IG) {
            if (e instanceof RigControlElement control) {
                prepareControl(control, global);
                load(global, slot, sKeep);
                localControlValue(control, sKeep, global, sResult);
                compensateZeroScale(e, type, sResult);
            } else if (e instanceof RigMultiParentElement multi) {
                cleanParents(multi, global);
                load(global, slot, sGlobal);
                inverseSolve(sGlobal, multi, global, null, sResult);
                compensateZeroScale(e, type, sResult);
            } else {
                RigTransformElement parent = ((RigSingleParentElement) e).parent;
                if (parent == null) {
                    load(global, slot, sResult);
                } else {
                    clean(parent, global);
                    load(global, slot, sGlobal);
                    load(global, parent.slot, sParent);
                    sResult.relativeTo(sGlobal, sParent);
                    compensateZeroScale(e, type, sResult);
                }
            }
        } else {
            if (e instanceof RigControlElement control) {
                cleanOffset(control, local);
                cleanParents(control, global);
                load(local, control.offsetSlot, sOffset);
                load(local, slot, sLocal);
                solve(control, global, sOffset, sLocal, sResult);
            } else if (e instanceof RigMultiParentElement multi) {
                cleanParents(multi, global);
                load(local, slot, sLocal);
                solve(multi, global, null, sLocal, sResult);
            } else {
                RigTransformElement parent = ((RigSingleParentElement) e).parent;
                if (parent == null) {
                    load(local, slot, sResult);
                } else {
                    clean(parent, global);
                    load(local, slot, sLocal);
                    load(global, parent.slot, sParent);
                    sResult.mul(sParent, sLocal);
                }
            }
        }
        store(type, slot, sResult);
        dirty[type][slot] = false;
    }

    /**
     * A local transform cannot be recovered from a global one through a parent scaled to nothing: any translation
     * and scale under it give the same global. So where both the element and its parent have a zero scale the local
     * translation and scale it already had are kept.
     */
    private void compensateZeroScale(RigTransformElement e, int localType, Trs computed) {
        if (!hasZero(computed.scale)) {
            return;
        }
        int global = localType | 2;
        if (e instanceof RigMultiParentElement multi) {
            // sParent is free here: only the single-parent branch of compute() holds it, and that is past using it
            solve(multi, global, null, null, sParent);
        } else {
            RigTransformElement parent = ((RigSingleParentElement) e).parent;
            if (parent == null) {
                return;
            }
            load(global, parent.slot, sParent);
        }
        if (hasZero(sParent.scale)) {
            float[] stored = transforms[localType];
            int at = e.slot * STRIDE;
            computed.translation.set(stored[at], stored[at + 1], stored[at + 2]);
            computed.scale.set(stored[at + 7], stored[at + 8], stored[at + 9]);
        }
    }

    private static boolean hasZero(Vector3f scale) {
        return Math.abs(scale.x) <= SMALL || Math.abs(scale.y) <= SMALL || Math.abs(scale.z) <= SMALL;
    }

    private void cleanParents(RigMultiParentElement multi, int global) {
        for (int i = 0; i < multi.constraintCount; i++) {
            clean(multi.constraints[i].parent, global);
        }
    }

    private void cleanOffset(RigControlElement control, int type) {
        int slot = control.offsetSlot;
        if (!dirty[type][slot]) {
            return;
        }
        int global = type | 2;
        cleanParents(control, global);
        if (type < IG) {
            load(global, slot, sGlobal);
            inverseSolve(sGlobal, control, global, null, sResult);
        } else {
            load(type & 1, slot, sOffset);
            solve(control, global, sOffset, null, sResult);
        }
        store(type, slot, sResult);
        dirty[type][slot] = false;
    }

    private void cleanShape(RigControlElement control, int type) {
        int slot = control.shapeSlot;
        if (!dirty[type][slot]) {
            return;
        }
        int global = type | 2;
        clean(control, global);
        load(global, control.slot, sParent);
        if (type < IG) {
            load(global, slot, sGlobal);
            sResult.relativeTo(sGlobal, sParent);
        } else {
            load(type & 1, slot, sLocal);
            sResult.mul(sParent, sLocal);
        }
        store(type, slot, sResult);
        dirty[type][slot] = false;
    }

    /** Brings up to date what {@link #localControlValue} reads. All the recursion of the pair happens here. */
    private void prepareControl(RigControlElement control, int globalType) {
        cleanOffset(control, globalType & 1);
        cleanParents(control, globalType);
    }

    /**
     * The value (local transform) that puts a control at {@code global}. Recurses into nothing, so {@code global} may
     * be a scratch loaded after {@link #prepareControl}.
     */
    private void localControlValue(RigControlElement control, Trs global, int globalType, Trs dest) {
        load(globalType & 1, control.offsetSlot, sOffset);
        inverseSolve(global, control, globalType, sOffset, solveRelative);
        dest.set(solveRelative);
    }

    /**
     * Tells the elements below {@code e} that it is about to change.
     *
     * <p>Two passes over everything below: first the half each is to keep is brought up to date (its local transform
     * if it moves along, its global one if it stays), all the way down; then the other half is marked stale, all the
     * way down. A child whose other half is already stale has been told, and so has everything below it, which is
     * what keeps a write at the top of a tall tree from walking it every time.
     *
     * <p>That shortcut is only sound while this holds: <b>under an element whose global transform is stale, every
     * element's global transform is stale</b>. Whatever leaves an element's global transform as the kept half
     * therefore also brings the global transforms above it up to date, or does not leave its own stale
     * ({@link #setTransform} with {@code affectChildren = false}, {@link #afterParentChange} in place).
     *
     * @implNote Unreal's {@code PropagateDirtyFlags}, with three differences.
     *     <ul>
     *       <li>There the two passes are made child by child. A null or a control with a second parent among its
     *           siblings then brings that sibling's global transform up to date after the sibling was marked, from
     *           the value about to be replaced, and it stays that way.
     *       <li>There a null always answers and marks for its global transform, whichever was asked
     *           ({@code FRigMultiParentElement::MarkElementDirty}), so a null under an element written with
     *           {@code affectChildren = false} moves along anyway, and what hangs under the null is left with a
     *           global transform that no longer agrees with it. Here a null keeps its place like any other child.
     *       <li>There a control that has been told to stay is taken to have been told for good, though its offset's
     *           global transform may have been read since and so be clean, and stale after the next move above
     *           ({@code FRigControlElement::IsElementDirty}). Here it has been told only while everything the
     *           telling marks is still marked.
     *     </ul>
     */
    private void propagateDirtyFlags(
            RigTransformElement e, boolean initial, boolean affectChildren, boolean computeOpposed, boolean markDirty) {
        int local = initial ? IL : CL;
        int global = local | 2;
        int typeToCompute = affectChildren ? local : global;
        int typeToDirty = typeToCompute ^ 2;
        if (computeOpposed) {
            for (int i = 0; i < e.dependentCount; i++) {
                RigTransformElement child = e.dependents[i];
                if (isElementDirty(child, typeToDirty)) {
                    continue;
                }
                if (child instanceof RigControlElement control) {
                    cleanOffset(control, local);
                }
                clean(child, typeToCompute);
                if (affectChildren) {
                    propagateDirtyFlags(child, initial, true, true, false);
                }
            }
        }
        if (markDirty) {
            for (int i = 0; i < e.dependentCount; i++) {
                RigTransformElement child = e.dependents[i];
                if (isElementDirty(child, typeToDirty)) {
                    continue;
                }
                markElementDirty(child, typeToDirty);
                if (affectChildren) {
                    propagateDirtyFlags(child, initial, true, false, true);
                }
            }
        }
    }

    /** Whether {@link #markElementDirty} has nothing left to mark: the element has been told already. */
    private boolean isElementDirty(RigTransformElement e, int type) {
        if (e instanceof RigControlElement control) {
            int global = type | 2;
            if (control.isAnimationChannel()) {
                // a channel's local transform is its value and is never the stale half
                type = global;
            }
            return dirty[type][control.slot] && dirty[global][control.offsetSlot] && dirty[global][control.shapeSlot];
        }
        return dirty[type][e.slot];
    }

    private void markElementDirty(RigTransformElement e, int type) {
        if (e instanceof RigControlElement control) {
            int global = type | 2;
            if (control.isAnimationChannel()) {
                type = global;
            }
            dirty[type][control.slot] = true;
            dirty[global][control.offsetSlot] = true;
            dirty[global][control.shapeSlot] = true;
            return;
        }
        dirty[type][e.slot] = true;
    }

    // ------------------------------------------------------------------------------------- parent constraints

    /** Counts, per channel, the parents in force; fills {@link #counts} and {@link #totals}. */
    private void countConstraints(RigMultiParentElement multi, boolean initial) {
        counts[0] = counts[3] = counts[6] = 0;
        counts[1] = counts[2] = counts[4] = counts[5] = counts[7] = counts[8] = -1;
        totals[0] = totals[1] = totals[2] = 0f;
        for (int i = 0; i < multi.constraintCount; i++) {
            RigElementWeight weight = multi.constraints[i].weight(initial);
            if (weight.affectsLocation()) {
                count(0, i, weight.location);
            }
            if (weight.affectsRotation()) {
                count(1, i, weight.rotation);
            }
            if (weight.affectsScale()) {
                count(2, i, weight.scale);
            }
        }
    }

    private void count(int channel, int constraint, float weight) {
        int at = channel * 3;
        counts[at]++;
        totals[channel] += weight;
        if (counts[at + 1] < 0) {
            counts[at + 1] = constraint;
        } else if (counts[at + 2] < 0) {
            counts[at + 2] = constraint;
        }
    }

    /**
     * Where one parent alone would put the element: {@code pose · offset · parent}, the offset and the pose each
     * left out when null. The parent's global transform must be clean.
     */
    private void candidate(
            RigMultiParentElement multi, int index, int global, @Nullable Trs offset, @Nullable Trs pose, Trs dest) {
        load(global, multi.constraints[index].parent.slot, dest);
        if (offset != null) {
            dest.mul(dest, offset);
        }
        if (pose != null) {
            dest.mul(dest, pose);
        }
        dest.rotation.normalize();
    }

    private static float weightForLerp(float a, float b) {
        float clampedA = Math.max(a, 0f);
        float clampedB = Math.max(b, 0f);
        float overall = clampedA + clampedB;
        return overall > SMALL ? clampedB / overall : 0f;
    }

    private static float channel(RigElementWeight weight, int channel) {
        return channel == 0 ? weight.location : channel == 1 ? weight.rotation : weight.scale;
    }

    /**
     * The global transform of an element under its parents: each parent in force proposes one, and position,
     * rotation and scale are each mixed by their own weights. A channel no parent holds is taken in rig space.
     *
     * @implNote Unreal's {@code SolveParentConstraints}. The parents' global transforms must be clean; nothing here
     *     recurses. {@code out} must not be a solver scratch.
     */
    private void solve(RigMultiParentElement multi, int global, @Nullable Trs offset, @Nullable Trs pose, Trs out) {
        boolean initial = (global & 1) == 0;
        countConstraints(multi, initial);
        int nLocation = counts[0];
        int nRotation = counts[3];
        int nScale = counts[6];
        if (nLocation == 1 && nRotation == 1 && nScale == 1 && counts[1] == counts[4] && counts[1] == counts[7]) {
            candidate(multi, counts[1], global, offset, pose, out);
            return;
        }
        int firstLocation = counts[1];
        int secondLocation = counts[2];
        int firstRotation = counts[4];
        int secondRotation = counts[5];
        int firstScale = counts[7];
        int secondScale = counts[8];
        float totalLocation = totals[0];
        float totalRotation = totals[1];
        float totalScale = totals[2];

        float tx = 0f;
        float ty = 0f;
        float tz = 0f;
        float rx = 0f;
        float ry = 0f;
        float rz = 0f;
        float rw = 1f;
        float sx = 1f;
        float sy = 1f;
        float sz = 1f;
        if (nLocation == 0 || nRotation == 0 || nScale == 0) {
            solveMixed.identity();
            if (offset != null) {
                solveMixed.set(offset);
            }
            if (pose != null) {
                solveMixed.mul(solveMixed, pose);
            }
            tx = solveMixed.translation.x;
            ty = solveMixed.translation.y;
            tz = solveMixed.translation.z;
            rx = solveMixed.rotation.x;
            ry = solveMixed.rotation.y;
            rz = solveMixed.rotation.z;
            rw = solveMixed.rotation.w;
            sx = solveMixed.scale.x;
            sy = solveMixed.scale.y;
            sz = solveMixed.scale.z;
        }

        if (nLocation == 1) {
            candidate(multi, firstLocation, global, offset, pose, solveA);
            tx = solveA.translation.x;
            ty = solveA.translation.y;
            tz = solveA.translation.z;
        } else if (nLocation == 2) {
            float w = weightForLerp(
                    multi.constraints[firstLocation].weight(initial).location,
                    multi.constraints[secondLocation].weight(initial).location);
            candidate(multi, firstLocation, global, offset, pose, solveA);
            candidate(multi, secondLocation, global, offset, pose, solveB);
            tx = solveA.translation.x + (solveB.translation.x - solveA.translation.x) * w;
            ty = solveA.translation.y + (solveB.translation.y - solveA.translation.y) * w;
            tz = solveA.translation.z + (solveB.translation.z - solveA.translation.z) * w;
        } else if (nLocation > 2) {
            tx = ty = tz = 0f;
            for (int i = 0; i < multi.constraintCount; i++) {
                RigElementWeight weight = multi.constraints[i].weight(initial);
                if (!weight.affectsLocation()) {
                    continue;
                }
                candidate(multi, i, global, offset, pose, solveA);
                float w = weight.location / totalLocation;
                tx += solveA.translation.x * w;
                ty += solveA.translation.y * w;
                tz += solveA.translation.z * w;
            }
        }

        if (nRotation == 1) {
            candidate(multi, firstRotation, global, offset, pose, solveA);
            rx = solveA.rotation.x;
            ry = solveA.rotation.y;
            rz = solveA.rotation.z;
            rw = solveA.rotation.w;
        } else if (nRotation == 2) {
            float w = weightForLerp(
                    multi.constraints[firstRotation].weight(initial).rotation,
                    multi.constraints[secondRotation].weight(initial).rotation);
            candidate(multi, firstRotation, global, offset, pose, solveA);
            candidate(multi, secondRotation, global, offset, pose, solveB);
            solveA.rotation.slerp(solveB.rotation, w, solveQuat);
            rx = solveQuat.x;
            ry = solveQuat.y;
            rz = solveQuat.z;
            rw = solveQuat.w;
        } else if (nRotation > 2) {
            mixRotations(multi, global, offset, pose, initial, 1, totalRotation, solveQuat);
            rx = solveQuat.x;
            ry = solveQuat.y;
            rz = solveQuat.z;
            rw = solveQuat.w;
        }

        if (nScale == 1) {
            candidate(multi, firstScale, global, offset, pose, solveA);
            sx = solveA.scale.x;
            sy = solveA.scale.y;
            sz = solveA.scale.z;
        } else if (nScale == 2) {
            float w = weightForLerp(
                    multi.constraints[firstScale].weight(initial).scale,
                    multi.constraints[secondScale].weight(initial).scale);
            candidate(multi, firstScale, global, offset, pose, solveA);
            candidate(multi, secondScale, global, offset, pose, solveB);
            sx = solveA.scale.x + (solveB.scale.x - solveA.scale.x) * w;
            sy = solveA.scale.y + (solveB.scale.y - solveA.scale.y) * w;
            sz = solveA.scale.z + (solveB.scale.z - solveA.scale.z) * w;
        } else if (nScale > 2) {
            sx = sy = sz = 0f;
            for (int i = 0; i < multi.constraintCount; i++) {
                RigElementWeight weight = multi.constraints[i].weight(initial);
                if (!weight.affectsScale()) {
                    continue;
                }
                candidate(multi, i, global, offset, pose, solveA);
                float w = weight.scale / totalScale;
                sx += solveA.scale.x * w;
                sy += solveA.scale.y * w;
                sz += solveA.scale.z * w;
            }
        }
        out.translation.set(tx, ty, tz);
        out.rotation.set(rx, ry, rz, rw).normalize();
        out.scale.set(sx, sy, sz);
    }

    /**
     * The weighted sum of the proposals' rotations, each flipped onto the first one's side so that two that are the
     * same rotation do not cancel, by the weights of {@code channel} (0 location, 1 rotation, 2 scale).
     */
    private void mixRotations(
            RigMultiParentElement multi,
            int global,
            @Nullable Trs offset,
            @Nullable Trs pose,
            boolean initial,
            int channel,
            float total,
            Quaternionf dest) {
        float qx = 0f;
        float qy = 0f;
        float qz = 0f;
        float qw = 0f;
        float firstX = 0f;
        float firstY = 0f;
        float firstZ = 0f;
        float firstW = 1f;
        boolean any = false;
        for (int i = 0; i < multi.constraintCount; i++) {
            float w = channel(multi.constraints[i].weight(initial), channel);
            if (w <= SMALL) {
                continue;
            }
            candidate(multi, i, global, offset, pose, solveA);
            Quaternionf r = solveA.rotation;
            w /= total;
            if (!any) {
                firstX = r.x;
                firstY = r.y;
                firstZ = r.z;
                firstW = r.w;
                any = true;
            } else if (r.x * firstX + r.y * firstY + r.z * firstZ + r.w * firstW <= 0f) {
                w = -w;
            }
            qx += w * r.x;
            qy += w * r.y;
            qz += w * r.z;
            qw += w * r.w;
        }
        dest.set(qx, qy, qz, qw).normalize();
    }

    /**
     * The local transform that puts an element at {@code global} under its parents: {@link #solve} undone, channel by
     * channel.
     *
     * @implNote Unreal's {@code InverseSolveParentConstraints}. Neither {@code global} nor {@code out} may be
     *     {@code solveA}, {@code solveB} or {@code solveMixed}.
     */
    private void inverseSolve(Trs global, RigMultiParentElement multi, int globalType, @Nullable Trs offset, Trs out) {
        boolean initial = (globalType & 1) == 0;
        countConstraints(multi, initial);
        int nLocation = counts[0];
        int nRotation = counts[3];
        int nScale = counts[6];
        if (nLocation == 1 && nRotation == 1 && nScale == 1 && counts[1] == counts[4] && counts[1] == counts[7]) {
            candidate(multi, counts[1], globalType, offset, null, solveA);
            out.relativeTo(global, solveA);
            return;
        }
        int firstLocation = counts[1];
        int secondLocation = counts[2];
        int firstRotation = counts[4];
        int secondRotation = counts[5];
        int firstScale = counts[7];
        int secondScale = counts[8];
        float totalLocation = totals[0];
        float totalRotation = totals[1];
        float totalScale = totals[2];

        float tx = 0f;
        float ty = 0f;
        float tz = 0f;
        float rx = 0f;
        float ry = 0f;
        float rz = 0f;
        float rw = 1f;
        float sx = 1f;
        float sy = 1f;
        float sz = 1f;
        if (nLocation == 0 || nRotation == 0 || nScale == 0) {
            if (offset != null) {
                solveMixed.relativeTo(global, offset);
            } else {
                solveMixed.set(global);
            }
            tx = solveMixed.translation.x;
            ty = solveMixed.translation.y;
            tz = solveMixed.translation.z;
            rx = solveMixed.rotation.x;
            ry = solveMixed.rotation.y;
            rz = solveMixed.rotation.z;
            rw = solveMixed.rotation.w;
            sx = solveMixed.scale.x;
            sy = solveMixed.scale.y;
            sz = solveMixed.scale.z;
        }
        if (nLocation > 1 && exactLocalTranslation(multi, globalType, offset, initial, totalLocation, global)) {
            tx = solveVec.x;
            ty = solveVec.y;
            tz = solveVec.z;
        } else if (nLocation > 0) {
            blendedParent(
                    multi, globalType, offset, initial, 0, nLocation, firstLocation, secondLocation, totalLocation);
            solveB.relativeTo(global, solveMixed);
            tx = solveB.translation.x;
            ty = solveB.translation.y;
            tz = solveB.translation.z;
        }
        if (nRotation > 0) {
            blendedParent(
                    multi, globalType, offset, initial, 1, nRotation, firstRotation, secondRotation, totalRotation);
            solveB.relativeTo(global, solveMixed);
            rx = solveB.rotation.x;
            ry = solveB.rotation.y;
            rz = solveB.rotation.z;
            rw = solveB.rotation.w;
        }
        if (nScale > 0) {
            blendedParent(multi, globalType, offset, initial, 2, nScale, firstScale, secondScale, totalScale);
            solveB.relativeTo(global, solveMixed);
            sx = solveB.scale.x;
            sy = solveB.scale.y;
            sz = solveB.scale.z;
        }
        out.translation.set(tx, ty, tz);
        out.rotation.set(rx, ry, rz, rw).normalize();
        out.scale.set(sx, sy, sz);
    }

    /**
     * The local translation that puts an element at {@code global}'s position under several parents, into
     * {@link #solveVec}.
     *
     * <p>Each parent carries the local translation to {@code Rᵢ·Sᵢ·t + Tᵢ}, and the position is the weighted sum of
     * those, so {@code t} is found by inverting the weighted sum of the {@code Rᵢ·Sᵢ}. That is not the inverse of
     * any one blended parent: rotations do not average into a rotation.
     *
     * @return false when the parents cancel (two facing opposite ways, equally weighted), where no translation is
     *     recoverable along the lost directions and the caller falls back on the blended parent
     * @implNote Unreal's {@code InverseSolveParentConstraints} takes the position relative to the blended parent in
     *     every case, which under parents turned differently does not give the global transform back: an element
     *     set in rig space and then carried by a parent jumps. Rotation and scale do invert through the blended
     *     parent exactly, and are left as Unreal has them.
     */
    private boolean exactLocalTranslation(
            RigMultiParentElement multi,
            int globalType,
            @Nullable Trs offset,
            boolean initial,
            float total,
            Trs global) {
        solveSum.zero();
        float sumX = 0f;
        float sumY = 0f;
        float sumZ = 0f;
        for (int i = 0; i < multi.constraintCount; i++) {
            RigElementWeight weight = multi.constraints[i].weight(initial);
            if (!weight.affectsLocation()) {
                continue;
            }
            float w = weight.location / total;
            candidate(multi, i, globalType, offset, null, solveA);
            solveMatrix.set(solveA.rotation).scale(solveA.scale);
            solveSum.m00 += w * solveMatrix.m00;
            solveSum.m01 += w * solveMatrix.m01;
            solveSum.m02 += w * solveMatrix.m02;
            solveSum.m10 += w * solveMatrix.m10;
            solveSum.m11 += w * solveMatrix.m11;
            solveSum.m12 += w * solveMatrix.m12;
            solveSum.m20 += w * solveMatrix.m20;
            solveSum.m21 += w * solveMatrix.m21;
            solveSum.m22 += w * solveMatrix.m22;
            sumX += w * solveA.translation.x;
            sumY += w * solveA.translation.y;
            sumZ += w * solveA.translation.z;
        }
        if (Math.abs(solveSum.determinant()) < 1e-6f) {
            return false;
        }
        solveSum.invert();
        solveVec.set(global.translation.x - sumX, global.translation.y - sumY, global.translation.z - sumZ);
        solveSum.transform(solveVec);
        return true;
    }

    /**
     * The one frame the parents holding {@code channel} amount to, into {@link #solveMixed}: the parent itself for
     * one, the two blended for two, the weighted sum for more. Uses {@code solveA}, {@code solveB},
     * {@code solveQuat}, {@code solveVec} and {@code solveScale}.
     */
    private void blendedParent(
            RigMultiParentElement multi,
            int globalType,
            @Nullable Trs offset,
            boolean initial,
            int channel,
            int n,
            int first,
            int second,
            float total) {
        if (n == 1) {
            candidate(multi, first, globalType, offset, null, solveMixed);
            return;
        }
        if (n == 2) {
            float w = weightForLerp(
                    channel(multi.constraints[first].weight(initial), channel),
                    channel(multi.constraints[second].weight(initial), channel));
            candidate(multi, first, globalType, offset, null, solveA);
            candidate(multi, second, globalType, offset, null, solveB);
            solveMixed.lerp(solveA, solveB, w);
            return;
        }
        solveVec.set(0f);
        solveScale.set(0f);
        for (int i = 0; i < multi.constraintCount; i++) {
            float w = channel(multi.constraints[i].weight(initial), channel);
            if (w <= SMALL) {
                continue;
            }
            candidate(multi, i, globalType, offset, null, solveA);
            w /= total;
            solveVec.add(solveA.translation.x * w, solveA.translation.y * w, solveA.translation.z * w);
            solveScale.add(solveA.scale.x * w, solveA.scale.y * w, solveA.scale.z * w);
        }
        mixRotations(multi, globalType, offset, null, initial, channel, total, solveQuat);
        solveMixed.translation.set(solveVec);
        solveMixed.rotation.set(solveQuat);
        solveMixed.scale.set(solveScale);
    }

    // ------------------------------------------------------------------------------------------------- storage

    private void load(int type, int slot, Trs dest) {
        float[] a = transforms[type];
        int at = slot * STRIDE;
        dest.translation.set(a[at], a[at + 1], a[at + 2]);
        dest.rotation.set(a[at + 3], a[at + 4], a[at + 5], a[at + 6]);
        dest.scale.set(a[at + 7], a[at + 8], a[at + 9]);
    }

    private void store(int type, int slot, Trs source) {
        float[] a = transforms[type];
        int at = slot * STRIDE;
        a[at] = source.translation.x;
        a[at + 1] = source.translation.y;
        a[at + 2] = source.translation.z;
        a[at + 3] = source.rotation.x;
        a[at + 4] = source.rotation.y;
        a[at + 5] = source.rotation.z;
        a[at + 6] = source.rotation.w;
        a[at + 7] = source.scale.x;
        a[at + 8] = source.scale.y;
        a[at + 9] = source.scale.z;
    }

    RigElement newElement(RigElementKey key, @Nullable RigBoneType boneType) {
        return switch (key.type()) {
            case BONE -> new RigBoneElement(key, boneType == null ? RigBoneType.USER : boneType);
            case NULL -> new RigNullElement(key);
            case CONTROL -> new RigControlElement(key);
            case CURVE -> new RigCurveElement(key);
            case REFERENCE -> new RigReferenceElement(key);
            case CONNECTOR -> new RigConnectorElement(key);
            case SOCKET -> new RigSocketElement(key);
        };
    }

    /** Appends an element and gives it storage. The caller parents it and bumps the topology version. */
    void register(RigElement element) {
        ensureElementCapacity(size + 1);
        element.index = size;
        elements[size++] = element;
        ArrayList<RigElement> ofType = byType[element.type().ordinal()];
        element.subIndex = ofType.size();
        ofType.add(element);
        byKey.put(element.key, element);
        if (element instanceof RigTransformElement transform) {
            transform.slot = allocateSlot();
            if (element instanceof RigControlElement control) {
                control.offsetSlot = allocateSlot();
                control.shapeSlot = allocateSlot();
            }
        }
    }

    /** A fresh slot holding identity four times over, local clean and global to be derived. */
    private int allocateSlot() {
        int slot = slotCount++;
        if (slotCount > dirty[0].length) {
            int capacity = slotCount * 2;
            for (int t = 0; t < RigTransformType.COUNT; t++) {
                transforms[t] = Arrays.copyOf(transforms[t], capacity * STRIDE);
                dirty[t] = Arrays.copyOf(dirty[t], capacity);
            }
        }
        int at = slot * STRIDE;
        for (int t = 0; t < RigTransformType.COUNT; t++) {
            Arrays.fill(transforms[t], at, at + STRIDE, 0f);
            transforms[t][at + 6] = 1f;
            transforms[t][at + 7] = transforms[t][at + 8] = transforms[t][at + 9] = 1f;
            dirty[t][slot] = t >= IG;
        }
        return slot;
    }

    private void ensureElementCapacity(int needed) {
        if (needed > elements.length) {
            elements = Arrays.copyOf(elements, Math.max(needed, elements.length * 2));
        }
    }

    /** Takes an element out of every table and closes the gap its storage leaves. Its parents are the caller's. */
    void unregister(RigElement element) {
        int index = element.index;
        System.arraycopy(elements, index + 1, elements, index, size - index - 1);
        elements[--size] = null;
        for (int i = index; i < size; i++) {
            elements[i].index = i;
        }
        ArrayList<RigElement> ofType = byType[element.type().ordinal()];
        ofType.remove(element.subIndex);
        for (int i = element.subIndex; i < ofType.size(); i++) {
            ofType.get(i).subIndex = i;
        }
        byKey.remove(element.key);
        if (element instanceof RigTransformElement transform) {
            int slots = element instanceof RigControlElement ? 3 : 1;
            int from = transform.slot;
            int moved = slotCount - from - slots;
            for (int t = 0; t < RigTransformType.COUNT; t++) {
                System.arraycopy(transforms[t], (from + slots) * STRIDE, transforms[t], from * STRIDE, moved * STRIDE);
                System.arraycopy(dirty[t], from + slots, dirty[t], from, moved);
            }
            slotCount -= slots;
            for (int i = 0; i < size; i++) {
                if (elements[i] instanceof RigTransformElement other && other.slot > from) {
                    other.slot -= slots;
                    if (other instanceof RigControlElement control) {
                        control.offsetSlot -= slots;
                        control.shapeSlot -= slots;
                    }
                }
            }
            transform.slot = -1;
        }
        element.index = -1;
        element.subIndex = -1;
        changedCurveCount = 0;
    }

    void rekey(RigElement element, RigElementKey key) {
        byKey.remove(element.key);
        element.key = key;
        byKey.put(key, element);
    }

    /** Moves an element to another position in the list; storage does not move. */
    void moveElement(RigElement element, int to) {
        int from = element.index;
        if (from == to) {
            return;
        }
        if (from < to) {
            System.arraycopy(elements, from + 1, elements, from, to - from);
        } else {
            System.arraycopy(elements, to, elements, to + 1, from - to);
        }
        elements[to] = element;
        for (int i = Math.min(from, to), end = Math.max(from, to); i <= end; i++) {
            elements[i].index = i;
        }
    }

    private void clearElements() {
        for (int i = 0; i < size; i++) {
            elements[i].index = -1;
            elements[i].subIndex = -1;
            elements[i] = null;
        }
        size = 0;
        slotCount = 0;
        byKey.clear();
        for (ArrayList<RigElement> ofType : byType) {
            ofType.clear();
        }
        changedCurveCount = 0;
    }

    /** Removes everything. */
    public void reset() {
        clearElements();
        topologyVersion++;
        notify(RigHierarchyListener.Change.HIERARCHY_RESET, null);
    }

    void topologyChanged() {
        topologyVersion++;
    }

    void parentWeightsChanged() {
        parentWeightVersion++;
    }

    /**
     * For the controller, before it changes an element's parents: brings up to date the half that is to survive the
     * change, initial and current, and when the element is going to move tells everything below it.
     *
     * @param maintainGlobal whether the element stays where it is (its local transform changes) or keeps its local
     *                       transform (and moves)
     */
    void beforeParentChange(RigTransformElement element, boolean maintainGlobal) {
        for (int local = IL; local <= CL; local++) {
            if (element instanceof RigControlElement control) {
                // Where a control rests under its parents, its offset's local transform, survives either way. Kept
                // in place, it is the control's value that makes up the difference, as in Unreal.
                cleanOffset(control, local);
            }
            clean(element, maintainGlobal ? local | 2 : local);
            if (!maintainGlobal) {
                propagateDirtyFlags(element, local == IL, true, true, true);
            }
        }
    }

    /** The other half of {@link #beforeParentChange}, once the parents are the new ones. */
    void afterParentChange(RigTransformElement element, boolean maintainGlobal) {
        for (int local = IL; local <= CL; local++) {
            int global = local | 2;
            RigControlElement control = element instanceof RigControlElement c ? c : null;
            if (control != null) {
                dirty[global][control.offsetSlot] = true;
                dirty[global][control.shapeSlot] = true;
            }
            if (!maintainGlobal) {
                dirty[global][element.slot] = true;
                continue;
            }
            dirty[local][element.slot] = true;
            // worked out under the new parents now rather than when next asked for: a global transform is not left
            // as the kept half under parents whose own may be stale (propagateDirtyFlags)
            clean(element, local);
            if (control != null && usePreferredEulerAngles && control.settings.controlType.hasRotation()) {
                load(local, control.slot, sLocal);
                Vector3f preferred = local == IL ? control.initialPreferredEuler : control.preferredEuler;
                control.settings.rotationOrder().fromQuaternion(sLocal.rotation, preferred, preferred);
            }
        }
        poseVersion++;
    }

    /** For the controller: gives a new element, already under its parent, its transform, initial and current alike. */
    void initialise(RigTransformElement element, Trs transform, boolean global) {
        int given = global ? IG : IL;
        for (int current = 0; current <= 1; current++) {
            store(given | current, element.slot, transform);
            dirty[given | current][element.slot] = false;
            dirty[(given | current) ^ 2][element.slot] = true;
        }
        if (global) {
            // as in afterParentChange: not left with its global transform the kept half
            clean(element, IL);
            clean(element, CL);
        }
    }
}
