package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.skeleton.LocalPose;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Changes which elements a {@link RigHierarchy} has and who is parented to whom. Everything that edits a rig's
 * structure goes through here: the editor, a rig built in Java, a construction that spawns elements.
 *
 * <p>Usable only while the hierarchy allows it ({@link RigHierarchy#isControllerEnabled}); a running rig allows it
 * during its construction and at no other time. A call made otherwise throws: it is a mistake in the caller, not a
 * state to carry on from.
 *
 * <p>Names are made safe and unique on the way in, so the name asked for may not be the name given: read it back
 * off the element returned.
 *
 * @implNote Unreal's {@code URigHierarchyController}.
 */
public final class RigHierarchyController {

    /** The longest a name may be. */
    public static final int MAX_NAME_LENGTH = 100;

    private final RigHierarchy hierarchy;
    private final Trs scratch = new Trs();
    private final RigControlValue valueScratch = new RigControlValue();
    /**
     * The instruction a construction is running, which elements made now are stamped with so the next construction
     * knows to make them again; {@code -1} while an author (or plain code) is the one making them.
     */
    private int currentInstruction = -1;

    RigHierarchyController(RigHierarchy hierarchy) {
        this.hierarchy = hierarchy;
    }

    public RigHierarchy hierarchy() {
        return hierarchy;
    }

    /** Marks what is added from now on as made by a construction, at that instruction; {@code -1} ends it. */
    public void setCurrentInstruction(int instruction) {
        currentInstruction = instruction;
    }

    private void checkEnabled() {
        if (!hierarchy.isControllerEnabled()) {
            throw new IllegalStateException("a rig's elements can only be changed while it is constructing");
        }
    }

    // ---------------------------------------------------------------------------------------------------- add

    /**
     * Adds a bone.
     *
     * @param transform its initial transform; null for none
     * @param global    whether {@code transform} is in rig space rather than in {@code parent}'s
     */
    public RigBoneElement addBone(
            String name,
            @Nullable RigTransformElement parent,
            @Nullable Trs transform,
            boolean global,
            RigBoneType type) {
        checkEnabled();
        RigBoneElement bone = (RigBoneElement) hierarchy.newElement(key(RigElementType.BONE, name), type);
        addTransformElement(bone, parent, transform, global);
        return bone;
    }

    public RigBoneElement addBone(String name, @Nullable RigTransformElement parent, @Nullable Trs localTransform) {
        return addBone(name, parent, localTransform, false, RigBoneType.USER);
    }

    public RigNullElement addNull(
            String name, @Nullable RigTransformElement parent, @Nullable Trs transform, boolean global) {
        checkEnabled();
        RigNullElement element = (RigNullElement) hierarchy.newElement(key(RigElementType.NULL, name), null);
        addTransformElement(element, parent, transform, global);
        return element;
    }

    public RigSocketElement addSocket(
            String name, @Nullable RigTransformElement parent, @Nullable Trs transform, boolean global) {
        checkEnabled();
        RigSocketElement element = (RigSocketElement) hierarchy.newElement(key(RigElementType.SOCKET, name), null);
        addTransformElement(element, parent, transform, global);
        return element;
    }

    /** Adds a frame placed from outside the rig; see {@link RigHierarchy#setReferenceSource}. */
    public RigReferenceElement addReference(String name, @Nullable RigTransformElement parent) {
        checkEnabled();
        RigReferenceElement element =
                (RigReferenceElement) hierarchy.newElement(key(RigElementType.REFERENCE, name), null);
        addTransformElement(element, parent, null, false);
        return element;
    }

    /**
     * Adds a control.
     *
     * @param settings what kind of control it is; copied
     * @param value    its initial value, clamped by the settings' limits; null for the kind's "nothing"
     * @param offset   where it rests, in {@code parent}'s frame; null for at the parent
     * @param shape    where its shape is drawn, relative to the control; null for on it
     */
    public RigControlElement addControl(
            String name,
            @Nullable RigTransformElement parent,
            RigControlSettings settings,
            @Nullable RigControlValue value,
            @Nullable Trs offset,
            @Nullable Trs shape) {
        checkEnabled();
        RigControlElement control = (RigControlElement) hierarchy.newElement(key(RigElementType.CONTROL, name), null);
        control.settings.set(settings);
        control.settings.setupLimitsForType();
        addTransformElement(control, parent, null, false);
        if (offset != null) {
            hierarchy.setControlOffsetTransform(control, RigTransformType.INITIAL_LOCAL, offset, true);
        }
        if (shape != null) {
            hierarchy.setControlShapeTransform(control, RigTransformType.INITIAL_LOCAL, shape);
        }
        if (value == null) {
            value = valueScratch.setIdentity(control.settings.controlType);
        }
        hierarchy.setControlValue(control, value, RigControlValueType.INITIAL);
        hierarchy.setControlValue(control, value, RigControlValueType.CURRENT);
        return control;
    }

    /**
     * Adds a number under a control: no shape, listed and keyed with its host.
     *
     * @param settings what kind of number; its animation type is made a channel's whatever it says
     */
    public RigControlElement addAnimationChannel(String name, RigControlElement host, RigControlSettings settings) {
        RigControlSettings channel = settings.copy();
        channel.animationType = RigControlAnimationType.ANIMATION_CHANNEL;
        channel.groupWithParentControl = true;
        return addControl(name, host, channel, null, null, null);
    }

    /**
     * Lists an animation channel under one more control besides the one it hangs under, so that it is shown with
     * either ({@link RigHierarchy#getAnimationChannels}). It stays the one channel with the one value, hanging
     * where it hung: the control is added to the spaces the channel offers, which for a channel are its hosts.
     *
     * @return false when {@code channel} is no animation channel, when {@code host} is one, and when the channel
     *     hangs under that control or is listed under it already
     * @implNote Unreal's {@code URigHierarchyController::AddChannelHost}.
     */
    public boolean addChannelHost(RigControlElement channel, RigControlElement host) {
        checkEnabled();
        if (!channel.isAnimationChannel() || host.isAnimationChannel() || channel.indexOfParent(host) >= 0) {
            return false;
        }
        return addAvailableSpace(channel, host.key(), "");
    }

    /** Takes an animation channel off a control it was listed under. */
    public boolean removeChannelHost(RigControlElement channel, RigControlElement host) {
        checkEnabled();
        return channel.isAnimationChannel() && removeAvailableSpace(channel, host.key());
    }

    public RigCurveElement addCurve(String name, float value) {
        checkEnabled();
        RigCurveElement curve = (RigCurveElement) hierarchy.newElement(key(RigElementType.CURVE, name), null);
        curve.createdAtInstruction = currentInstruction;
        hierarchy.register(curve);
        // a new curve has no value until something sets one, so a rig that only declares it sends nothing on
        curve.value = value;
        curve.valueSet = false;
        added(curve);
        return curve;
    }

    public RigConnectorElement addConnector(
            String name, boolean primary, boolean optional, boolean array, String description) {
        checkEnabled();
        RigConnectorElement connector =
                (RigConnectorElement) hierarchy.newElement(key(RigElementType.CONNECTOR, name), null);
        connector.createdAtInstruction = currentInstruction;
        connector.primary = primary;
        connector.optional = !primary && optional;
        connector.array = !primary && array;
        connector.description = description == null ? "" : description;
        hierarchy.register(connector);
        added(connector);
        return connector;
    }

    private void addTransformElement(
            RigTransformElement element,
            @Nullable RigTransformElement parent,
            @Nullable Trs transform,
            boolean global) {
        if (!mayHangUnder(element, parent)) {
            throw new IllegalArgumentException(
                    element.key + " cannot be added under " + (parent == null ? "nothing" : parent.key)
                            + ": an animation channel hangs under a control, and nothing hangs under an animation channel");
        }
        element.createdAtInstruction = currentInstruction;
        hierarchy.register(element);
        if (parent != null) {
            link(element, parent, 1f);
        }
        if (transform != null) {
            hierarchy.initialise(element, transform, global);
        }
        added(element);
    }

    private void added(RigElement element) {
        hierarchy.topologyChanged();
        hierarchy.notify(RigHierarchyListener.Change.ELEMENT_ADDED, element);
    }

    // ------------------------------------------------------------------------------------------------- remove

    /**
     * Removes an element. What was parented to it stays where it is, under whatever other parents it has or under
     * nothing; whatever named it (a control's spaces, the controls a proxy drives) stops naming it.
     */
    public boolean removeElement(RigElement element) {
        checkEnabled();
        if (element.index < 0 || hierarchy.get(element.index) != element) {
            return false;
        }
        hierarchy.notify(RigHierarchyListener.Change.ELEMENT_REMOVED, element);
        if (element instanceof RigTransformElement transform) {
            while (transform.dependentCount > 0) {
                unlink(transform.dependents[transform.dependentCount - 1], transform, true);
            }
            for (int i = transform.parentCount() - 1; i >= 0; i--) {
                transform.parent(i).removeDependent(transform);
            }
        }
        RigElementKey key = element.key;
        for (RigElement other : hierarchy.elementsOfType(RigElementType.CONTROL)) {
            RigControlSettings settings = ((RigControlElement) other).settings;
            settings.availableSpaces.removeIf(space -> space.key().equals(key));
            settings.removedSpaces.remove(key);
            settings.drivenControls.remove(key);
        }
        hierarchy.unregister(element);
        hierarchy.topologyChanged();
        return true;
    }

    // ------------------------------------------------------------------------------------------------- rename

    /**
     * Renames an element.
     *
     * @return the key it has now, whose name is {@code name} made safe and unique; the old key when nothing changed
     */
    public RigElementKey renameElement(RigElement element, String name) {
        checkEnabled();
        String safe = sanitizeName(name);
        if (safe.isEmpty() || safe.equals(element.name())) {
            return element.key;
        }
        RigElementKey before = element.key;
        RigElementKey after = key(element.type(), safe);
        hierarchy.rekey(element, after);
        for (RigElement other : hierarchy.elementsOfType(RigElementType.CONTROL)) {
            RigControlSettings settings = ((RigControlElement) other).settings;
            for (int i = 0; i < settings.availableSpaces.size(); i++) {
                RigControlSettings.Space space = settings.availableSpaces.get(i);
                if (space.key().equals(before)) {
                    settings.availableSpaces.set(i, new RigControlSettings.Space(after, space.label()));
                }
            }
            replace(settings.removedSpaces, before, after);
            replace(settings.drivenControls, before, after);
        }
        hierarchy.topologyChanged();
        hierarchy.notify(RigHierarchyListener.Change.ELEMENT_RENAMED, element);
        return after;
    }

    private static void replace(List<RigElementKey> keys, RigElementKey before, RigElementKey after) {
        for (int i = 0; i < keys.size(); i++) {
            if (keys.get(i).equals(before)) {
                keys.set(i, after);
            }
        }
    }

    /**
     * Moves an element among its siblings (the elements with the same first parent), to be the {@code index}-th of
     * them.
     */
    public boolean reorderElement(RigElement element, int index) {
        checkEnabled();
        RigTransformElement parent = element instanceof RigTransformElement transform ? transform.firstParent() : null;
        List<RigElement> siblings = new ArrayList<>();
        for (int i = 0; i < hierarchy.size(); i++) {
            RigElement other = hierarchy.get(i);
            RigTransformElement otherParent =
                    other instanceof RigTransformElement transform ? transform.firstParent() : null;
            if (otherParent == parent
                    && (other instanceof RigTransformElement) == (element instanceof RigTransformElement)) {
                siblings.add(other);
            }
        }
        int from = siblings.indexOf(element);
        index = Math.max(0, Math.min(index, siblings.size() - 1));
        if (from < 0 || from == index) {
            return false;
        }
        hierarchy.moveElement(element, siblings.get(index).index);
        hierarchy.topologyChanged();
        hierarchy.notify(RigHierarchyListener.Change.ELEMENT_REORDERED, element);
        return true;
    }

    // ------------------------------------------------------------------------------------------------ parents

    /**
     * Gives an element one parent in place of whatever it had; null for none.
     *
     * @param maintainGlobal whether it stays where it is (its local transform changes; for a control that is its
     *                       value, and where it rests under its parent is kept) or keeps its local transform (and
     *                       moves)
     * @return false when nothing would change, when the parent hangs under the child, and when an animation channel
     *     is involved in a way it cannot be ({@link #addParent})
     */
    public boolean setParent(RigTransformElement child, @Nullable RigTransformElement parent, boolean maintainGlobal) {
        checkEnabled();
        if (parent != null && (parent == child || hierarchy.isParentedTo(parent, child))) {
            return false;
        }
        if (!mayHangUnder(child, parent)) {
            return false;
        }
        if (child instanceof RigControlElement control && control.isAnimationChannel()) {
            // a number, not a place: nothing to maintain
            maintainGlobal = false;
        }
        if (parent != null && child.parentCount() == 1 && child.parent(0) == parent) {
            return false;
        }
        if (parent == null && child.parentCount() == 0) {
            return false;
        }
        hierarchy.beforeParentChange(child, maintainGlobal);
        for (int i = child.parentCount() - 1; i >= 0; i--) {
            detach(child, child.parent(i));
        }
        if (parent != null) {
            link(child, parent, 1f);
        }
        hierarchy.afterParentChange(child, maintainGlobal);
        changedParents(child);
        return true;
    }

    /**
     * Adds a parent. A bone, a reference or a socket has one parent, so for those this replaces it; a null or a
     * control gains another, counted by {@code weight} (nothing: a space it could switch to, which does not move it).
     *
     * @return false when it already has that parent, when the parent hangs under the child, when the parent is an
     *     animation channel (a number, and no place to hang anything), and when the child is one and the parent is
     *     not a control
     */
    public boolean addParent(
            RigTransformElement child, RigTransformElement parent, float weight, boolean maintainGlobal) {
        checkEnabled();
        if (parent == child || hierarchy.isParentedTo(parent, child)) {
            return false;
        }
        if (!mayHangUnder(child, parent)) {
            return false;
        }
        for (int i = 0, n = child.parentCount(); i < n; i++) {
            if (child.parent(i) == parent) {
                return false;
            }
        }
        boolean channel = child instanceof RigControlElement control && control.isAnimationChannel();
        if (channel) {
            // a channel sits under one control and nowhere else, and is not a place: nothing to maintain
            maintainGlobal = false;
            weight = 1f;
        }
        hierarchy.beforeParentChange(child, maintainGlobal);
        if (child instanceof RigSingleParentElement || channel) {
            for (int i = child.parentCount() - 1; i >= 0; i--) {
                detach(child, child.parent(i));
            }
        }
        link(child, parent, weight);
        hierarchy.afterParentChange(child, maintainGlobal);
        changedParents(child);
        return true;
    }

    public boolean removeParent(RigTransformElement child, RigTransformElement parent, boolean maintainGlobal) {
        checkEnabled();
        return unlink(child, parent, maintainGlobal);
    }

    public boolean removeAllParents(RigTransformElement child, boolean maintainGlobal) {
        return setParent(child, null, maintainGlobal);
    }

    private boolean unlink(RigTransformElement child, RigTransformElement parent, boolean maintainGlobal) {
        boolean has = false;
        for (int i = 0, n = child.parentCount(); i < n; i++) {
            has |= child.parent(i) == parent;
        }
        if (!has) {
            return false;
        }
        if (child instanceof RigControlElement control && control.isAnimationChannel()) {
            maintainGlobal = false;
        }
        hierarchy.beforeParentChange(child, maintainGlobal);
        detach(child, parent);
        hierarchy.afterParentChange(child, maintainGlobal);
        changedParents(child);
        return true;
    }

    /**
     * The one rule about what may hang under what: nothing hangs under an animation channel, which is a number and no
     * place, and a channel hangs under a control and under nothing else.
     */
    private static boolean mayHangUnder(RigTransformElement child, @Nullable RigTransformElement parent) {
        if (parent instanceof RigControlElement control && control.isAnimationChannel()) {
            return false;
        }
        if (child instanceof RigControlElement control && control.isAnimationChannel()) {
            return parent instanceof RigControlElement;
        }
        return true;
    }

    private void changedParents(RigTransformElement child) {
        hierarchy.topologyChanged();
        hierarchy.parentWeightsChanged();
        hierarchy.notify(RigHierarchyListener.Change.PARENT_CHANGED, child);
    }

    private static void link(RigTransformElement child, RigTransformElement parent, float weight) {
        if (child instanceof RigSingleParentElement single) {
            single.parent = parent;
        } else {
            RigParentConstraint constraint = ((RigMultiParentElement) child).addConstraint(parent);
            constraint.weight.set(weight, weight, weight);
            constraint.initialWeight.set(weight, weight, weight);
        }
        parent.addDependent(child);
    }

    private static void detach(RigTransformElement child, RigTransformElement parent) {
        if (child instanceof RigSingleParentElement single) {
            single.parent = null;
        } else {
            RigMultiParentElement multi = (RigMultiParentElement) child;
            multi.removeConstraint(multi.indexOfParent(parent));
        }
        parent.removeDependent(child);
    }

    // ------------------------------------------------------------------------------------------------- spaces

    /** Offers a control one more space to switch to. */
    public boolean addAvailableSpace(RigControlElement control, RigElementKey space, String label) {
        checkEnabled();
        for (RigControlSettings.Space existing : control.settings.availableSpaces) {
            if (existing.key().equals(space)) {
                return false;
            }
        }
        control.settings.availableSpaces.add(new RigControlSettings.Space(space, label == null ? "" : label));
        hierarchy.notify(RigHierarchyListener.Change.CONTROL_SETTINGS_CHANGED, control);
        return true;
    }

    public boolean removeAvailableSpace(RigControlElement control, RigElementKey space) {
        checkEnabled();
        if (control.settings.availableSpaces.removeIf(existing -> existing.key().equals(space))) {
            hierarchy.notify(RigHierarchyListener.Change.CONTROL_SETTINGS_CHANGED, control);
            return true;
        }
        return false;
    }

    /** What one of an element's parents is called where spaces are listed. */
    public void setParentLabel(RigMultiParentElement child, int parentIndex, String label) {
        checkEnabled();
        child.constraint(parentIndex).displayLabel = label == null ? "" : label;
        hierarchy.notify(RigHierarchyListener.Change.PARENT_CHANGED, child);
    }

    // ------------------------------------------------------------------------------------------------- import

    /**
     * Makes the hierarchy's imported bones those of a skeleton: one bone per joint, under the same parents, with the
     * skeleton's reference pose as its initial and current pose.
     *
     * <p>A bone that is already there is brought in line (its parent and its pose) rather than made again, so
     * whatever hangs under it stays. Bones the author added are left alone.
     *
     * @param removeObsolete whether imported bones the skeleton no longer has are removed
     * @return the bones, in joint order
     */
    public List<RigBoneElement> importBones(Skeleton skeleton, boolean removeObsolete) {
        checkEnabled();
        LocalPose bind = new LocalPose(skeleton.jointCount());
        skeleton.copyBindPoseTo(bind);
        List<RigBoneElement> bones = new ArrayList<>(skeleton.jointCount());
        for (int joint = 0; joint < skeleton.jointCount(); joint++) {
            String name = skeleton.joint(joint).name();
            int parentJoint = skeleton.joint(joint).parent();
            RigBoneElement parent = parentJoint < 0 ? null : bones.get(parentJoint);
            scratch.translation.set(bind.tx(joint), bind.ty(joint), bind.tz(joint));
            scratch.rotation.set(bind.rx(joint), bind.ry(joint), bind.rz(joint), bind.rw(joint));
            scratch.scale.set(bind.sx(joint), bind.sy(joint), bind.sz(joint));
            RigBoneElement bone = hierarchy.findBone(name);
            if (bone == null) {
                bone = (RigBoneElement) hierarchy.newElement(RigElementKey.bone(name), RigBoneType.IMPORTED);
                addTransformElement(bone, parent, scratch, false);
            } else {
                bone.boneType = RigBoneType.IMPORTED;
                if (bone.parent != parent) {
                    setParent(bone, parent, false);
                }
                hierarchy.setTransform(bone, RigTransformType.INITIAL_LOCAL, scratch, true);
                hierarchy.setTransform(bone, RigTransformType.CURRENT_LOCAL, scratch, true);
            }
            bones.add(bone);
        }
        if (removeObsolete) {
            List<RigElement> obsolete = new ArrayList<>();
            for (RigElement element : hierarchy.elementsOfType(RigElementType.BONE)) {
                if (((RigBoneElement) element).boneType == RigBoneType.IMPORTED
                        && skeleton.indexOf(element.name()) < 0) {
                    obsolete.add(element);
                }
            }
            for (RigElement element : obsolete) {
                removeElement(element);
            }
        }
        return bones;
    }

    /** Declares one curve per name that is not there yet. */
    public void importCurves(Iterable<String> names) {
        checkEnabled();
        for (String name : names) {
            if (hierarchy.findCurve(name) == null) {
                addCurve(name, 0f);
            }
        }
    }

    // -------------------------------------------------------------------------------------------------- names

    private RigElementKey key(RigElementType type, String name) {
        return new RigElementKey(type, safeNewName(name, type));
    }

    /**
     * {@code name} with everything a name may not hold replaced by an underscore, cut to
     * {@link #MAX_NAME_LENGTH}. Letters, digits, {@code _ - . |} and, after the first character, spaces are what a
     * name may hold.
     */
    public static String sanitizeName(String name) {
        if (name == null) {
            return "";
        }
        StringBuilder safe = new StringBuilder(Math.min(name.length(), MAX_NAME_LENGTH));
        for (int i = 0; i < name.length() && safe.length() < MAX_NAME_LENGTH; i++) {
            char c = name.charAt(i);
            boolean good =
                    Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.' || c == '|' || (c == ' ' && i > 0);
            safe.append(good ? c : '_');
        }
        return safe.toString();
    }

    /** {@code name} made safe, and with a number on the end if an element of that type already has it. */
    public String safeNewName(String name, RigElementType type) {
        String safe = sanitizeName(name);
        if (safe.isEmpty()) {
            safe = type.label();
        }
        if (!hierarchy.contains(new RigElementKey(type, safe))) {
            return safe;
        }
        for (int suffix = 2; ; suffix++) {
            String tail = "_" + suffix;
            String base = safe.length() + tail.length() > MAX_NAME_LENGTH
                    ? safe.substring(0, MAX_NAME_LENGTH - tail.length())
                    : safe;
            String candidate = base + tail;
            if (!hierarchy.contains(new RigElementKey(type, candidate))) {
                return candidate;
            }
        }
    }
}
