package com.lowdragmc.entitystudio.core.controlrig.units;

import com.lowdragmc.entitystudio.core.controlrig.RigContext;
import com.lowdragmc.entitystudio.core.controlrig.RigNameSets;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlLimit;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementWeight;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchyController;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigMultiParentElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.BoolRef;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigColor;
import com.lowdragmc.entitystudio.core.rigvm.RigMemory;
import com.lowdragmc.entitystudio.core.rigvm.RigSpace;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnit;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import com.lowdragmc.entitystudio.core.rigvm.units.RigFamilies;
import com.lowdragmc.entitystudio.core.skeleton.Skeleton;
import java.util.List;
import org.joml.Vector3f;

/**
 * Changing which elements the rig has and what hangs under what: making bones, nulls, sockets, controls and the
 * numbers under them, giving an element another parent, switching which parent it follows.
 *
 * <p><b>When.</b> Elements are made, removed and given parents only while the rig is constructed; a node that does
 * so anywhere else does nothing and says so. What a construction makes is gone when the rig is constructed again,
 * which starts from the rig as it was authored, so a name asked for is the name given every time. Which of its
 * parents an element follows, and how much each counts, may change at any time: that is a space switch.
 *
 * <p>A construction may make only so many elements ({@code ControlRigDefinition.proceduralElementLimit}), so that a
 * loop gone wrong stops there.
 *
 * @implNote Unreal's {@code RigUnit_DynamicHierarchy}. Where this departs from it:
 *     <ul>
 *       <li>A control's settings are a value wired from the nodes of {@link RigControlSettingsUnits}, where Unreal
 *           has a struct to fill in on the node; so Spawn Control is one family, a node for each kind of value, and
 *           Spawn Animation Channel another, where Unreal has six and eight nodes.
 *       <li>The weights of an element's parents are vectors, x for how much the parent's place counts, y its
 *           rotation, z its size; Add Spaces takes the spaces and what they are called as two lists.
 *       <li>The nodes that only work while the rig is constructed all say so when run elsewhere; Unreal's that give
 *           parents and spaces say nothing.
 *       <li>Spawn Bone makes a bone of the rig's own; Unreal marks it as one that came with the skeleton.
 *       <li>Spawn Socket has no colour and no description: a socket here has neither.
 *       <li>Import Skeleton takes the bones of the skeleton the rig is bound to as they are named; Unreal's name
 *           space, mesh sockets and virtual bones have nothing here to stand for.
 *     </ul>
 */
public final class RigDynamicHierarchyUnits {

    private RigDynamicHierarchyUnits() {}

    private static final String CATEGORY = "Dynamic Hierarchy";

    public static final String SPAWN_CONTROL = "hierarchy.spawn_control";
    public static final String SPAWN_CHANNEL = "hierarchy.spawn_channel";

    /** What Switch Parent makes an element follow. */
    public enum SwitchParentMode {
        /** Nothing in the rig: it stays put in the world while the rig moves. */
        WORLD,
        /** The parent it was made under. */
        DEFAULT_PARENT,
        /** The element named on the node. */
        PARENT_ITEM
    }

    /**
     * Whether a node that makes or removes elements may run: only while the rig is constructed, and when it makes
     * one, only while the construction may make more.
     */
    private static boolean mayBuild(RigContext context, String node, boolean making) {
        if (!context.isConstruction()) {
            context.report(RigContext.Severity.WARNING, node + ": elements are only made while the rig is constructed");
            return false;
        }
        if (making && context.rig().proceduralElementsLeft() <= 0) {
            context.report(
                    RigContext.Severity.ERROR,
                    node + ": the construction has made as many elements as it may ("
                            + context.rig().definition().proceduralElementLimit() + ")");
            return false;
        }
        return true;
    }

    /**
     * What a new element is to hang under.
     *
     * @return false, having said so, when a parent is named that the rig has no element with a transform of
     */
    private static boolean hasParent(RigContext context, RigElementKey parent, String node) {
        if (parent.isValid() && context.hierarchy().findTransform(parent) == null) {
            context.report(RigContext.Severity.WARNING, node + ": the rig has no " + parent + " to hang it under");
            return false;
        }
        return true;
    }

    // ------------------------------------------------------------------------------------------------ making

    /**
     * Makes a bone. Only while the rig is constructed.
     *
     * @param parent    what it hangs under, or nothing for the top
     * @param name      what to call it; if there is a bone of that name already it gets a number on the end
     * @param transform where it starts out
     * @param space     whether {@code transform} is in the rig's own space or from {@code parent}
     * @return the bone's key
     */
    @RigUnit(
            id = "hierarchy.spawn_bone",
            name = "Spawn Bone",
            category = CATEGORY,
            keywords = "add,create,new",
            result = "item")
    public static RigElementKey spawnBone(
            RigElementKey parent,
            @RigUnit.Pin(value = "NewBone") String name,
            Trs transform,
            @RigUnit.Pin(value = "LOCAL") RigSpace space,
            @RigUnit.Context RigContext context) {
        if (!mayBuild(context, "Spawn Bone", true) || !hasParent(context, parent, "Spawn Bone")) {
            return RigElementKey.NONE;
        }
        return context.controller()
                .addBone(
                        name,
                        context.hierarchy().findTransform(parent),
                        transform,
                        space == RigSpace.GLOBAL,
                        RigBoneType.USER)
                .key();
    }

    /**
     * Makes a null: an element with a transform and nothing else, to aim at or to hang things under. Only while the
     * rig is constructed.
     *
     * @param parent    what it hangs under, or nothing for the top
     * @param name      what to call it; if there is a null of that name already it gets a number on the end
     * @param transform where it starts out
     * @param space     whether {@code transform} is in the rig's own space or from {@code parent}
     * @return the null's key
     */
    @RigUnit(
            id = "hierarchy.spawn_null",
            name = "Spawn Null",
            category = CATEGORY,
            keywords = "add,create,new",
            result = "item")
    public static RigElementKey spawnNull(
            RigElementKey parent,
            @RigUnit.Pin(value = "NewNull") String name,
            Trs transform,
            @RigUnit.Pin(value = "LOCAL") RigSpace space,
            @RigUnit.Context RigContext context) {
        if (!mayBuild(context, "Spawn Null", true) || !hasParent(context, parent, "Spawn Null")) {
            return RigElementKey.NONE;
        }
        return context.controller()
                .addNull(name, context.hierarchy().findTransform(parent), transform, space == RigSpace.GLOBAL)
                .key();
    }

    /**
     * Makes a socket: a named place on an element for something else to be attached at. Only while the rig is
     * constructed.
     *
     * @param parent    what it is on
     * @param name      what to call it; if there is a socket of that name already it gets a number on the end
     * @param transform where it is
     * @param space     whether {@code transform} is in the rig's own space or from {@code parent}
     * @return the socket's key
     */
    @RigUnit(
            id = "hierarchy.spawn_socket",
            name = "Spawn Socket",
            category = CATEGORY,
            keywords = "add,create,new,attach",
            result = "item")
    public static RigElementKey spawnSocket(
            RigElementKey parent,
            @RigUnit.Pin(value = "NewSocket") String name,
            Trs transform,
            @RigUnit.Pin(value = "LOCAL") RigSpace space,
            @RigUnit.Context RigContext context) {
        if (!mayBuild(context, "Spawn Socket", true) || !hasParent(context, parent, "Spawn Socket")) {
            return RigElementKey.NONE;
        }
        return context.controller()
                .addSocket(name, context.hierarchy().findTransform(parent), transform, space == RigSpace.GLOBAL)
                .key();
    }

    /** Registers the families. The nodes written as methods are registered by naming this class. */
    public static void register() {
        RigType<RigSpace> space = RigType.enumOf(RigSpace.class);
        RigUnits.register(RigFamilies.family(
                SPAWN_CONTROL,
                "Spawn Control",
                CATEGORY,
                "Makes a control: something to be moved by hand or by a script, that the rig then reads. What kind"
                        + " of control is the kind of value it starts with, unless its settings say a kind with"
                        + " such a value: a size rather than a place, angles rather than a place. Only while the"
                        + " rig is constructed.",
                type -> {
                    RigControlUnits.requireValueType(type, "a control's value");
                    return RigUnitInfo.builder(SPAWN_CONTROL)
                            .keywords("add,create,new")
                            .context(RigContext.class)
                            .in("parent", RigElementKey.TYPE, "", false, "what it hangs under, or nothing for the top")
                            .in(
                                    "name",
                                    RigType.STRING,
                                    "NewControl",
                                    false,
                                    "what to call it; if there is a control of that name already it gets a number"
                                            + " on the end")
                            .in(
                                    "offsetTransform",
                                    RigType.TRANSFORM,
                                    "",
                                    false,
                                    "where it rests: where it is when its value is nothing")
                            .in(
                                    "offsetSpace",
                                    space,
                                    "LOCAL",
                                    false,
                                    "whether that is in the rig's own space or from the parent")
                            .in("initialValue", type, "", false, "the value it starts with")
                            .in(
                                    "initialSpace",
                                    space,
                                    "LOCAL",
                                    false,
                                    "whether that value is from where the control rests, as a value is, or a place"
                                            + " in the rig's own space to be turned into one")
                            .in(
                                    "settings",
                                    RigControlSettings.TYPE,
                                    "",
                                    false,
                                    "everything else about it; see Make Control Settings")
                            .in(
                                    "shapeTransform",
                                    RigType.TRANSFORM,
                                    "",
                                    false,
                                    "where its shape is drawn, from the control itself")
                            .out("item", RigElementKey.TYPE, "the control's key")
                            .op((m, a, c) -> m.o[a[8]] = spawnControl(type, m, a, (RigContext) c));
                }));
        RigUnits.register(RigFamilies.family(
                SPAWN_CHANNEL,
                "Spawn Animation Channel",
                CATEGORY,
                "Makes a channel: a number that hangs under a control to be set and keyed with it, with no shape of"
                        + " its own. What kind of number is the kind of value it starts with, unless its settings"
                        + " say a kind with such a value. Only while the rig is constructed.",
                type -> {
                    RigControlUnits.requireValueType(type, "a channel");
                    return RigUnitInfo.builder(SPAWN_CHANNEL)
                            .keywords("add,create,new,attribute")
                            .context(RigContext.class)
                            .in("parent", RigElementKey.TYPE, "", false, "the control it hangs under")
                            .in(
                                    "name",
                                    RigType.STRING,
                                    "NewChannel",
                                    false,
                                    "what to call it; if there is a control of that name already it gets a number"
                                            + " on the end")
                            .in("initialValue", type, "", false, "the value it starts with")
                            .in("minimumValue", type, "", false, "the least it may be")
                            .in("maximumValue", type, "", false, "the most it may be")
                            .in(
                                    "limitsEnabled",
                                    RigType.BOOL,
                                    "",
                                    false,
                                    "whether it is kept between the least and the most")
                            .in(
                                    "settings",
                                    RigControlSettings.TYPE,
                                    "",
                                    false,
                                    "everything else about it; see Make Control Settings")
                            .out("item", RigElementKey.TYPE, "the channel's key")
                            .op((m, a, c) -> m.o[a[7]] = spawnChannel(type, m, a, (RigContext) c));
                }));
    }

    private static RigControlType kindFor(RigType<?> type) {
        if (type == RigType.BOOL) {
            return RigControlType.BOOL;
        }
        if (type == RigType.FLOAT) {
            return RigControlType.FLOAT;
        }
        if (type == RigType.INT) {
            return RigControlType.INTEGER;
        }
        if (type == RigType.VECTOR2) {
            return RigControlType.VECTOR2D;
        }
        return type == RigType.VECTOR3 ? RigControlType.POSITION : RigControlType.EULER_TRANSFORM;
    }

    /** The settings wired to a node, as its own to change, and of a kind that has a value of the type. */
    private static RigControlSettings settingsFor(RigType<?> type, Object wired) {
        RigControlSettings settings = ((RigControlSettings) wired).copy();
        if (!RigControlUnits.fits(type, settings.controlType)) {
            RigControlSettingsUnits.setKind(settings, kindFor(type));
        }
        return settings;
    }

    private static RigElementKey spawnControl(RigType<?> type, RigMemory m, int[] a, RigContext context) {
        RigElementKey parentKey = (RigElementKey) m.o[a[0]];
        if (!mayBuild(context, "Spawn Control", true) || !hasParent(context, parentKey, "Spawn Control")) {
            return RigElementKey.NONE;
        }
        RigHierarchy h = context.hierarchy();
        RigTransformElement parent = h.findTransform(parentKey);
        RigControlSettings settings = settingsFor(type, m.o[a[6]]);
        // made once when the rig is constructed, so what is worked out here is made as it is needed
        Trs offset = new Trs().set((Trs) m.o[a[2]]);
        Trs parentGlobal = parent == null ? new Trs() : h.getGlobalTransform(parent, new Trs());
        if (m.i[a[3]] == RigSpace.GLOBAL.ordinal()) {
            offset.relativeTo((Trs) m.o[a[2]], parentGlobal);
            offset.rotation.normalize();
        }
        RigControlValue value = new RigControlValue();
        RigControlUnits.write(type, settings, value, m, a[4]);
        RigControlType kind = settings.controlType;
        boolean placed = kind == RigControlType.POSITION || kind == RigControlType.SCALE || kind.hasRotation();
        if (placed && m.i[a[5]] == RigSpace.GLOBAL.ordinal()) {
            // the value given is a place in the rig's space: turned into the value that puts the control there
            Trs rest = new Trs().mul(parentGlobal, offset);
            Trs given = value.toTransform(kind, settings.primaryAxis, settings.rotationOrder(), new Trs());
            value.fromTransform(
                    new Trs().relativeTo(given, rest), kind, settings.primaryAxis, settings.rotationOrder());
        }
        return context.controller()
                .addControl((String) m.o[a[1]], parent, settings, value, offset, (Trs) m.o[a[7]])
                .key();
    }

    private static RigElementKey spawnChannel(RigType<?> type, RigMemory m, int[] a, RigContext context) {
        if (!mayBuild(context, "Spawn Animation Channel", true)) {
            return RigElementKey.NONE;
        }
        RigHierarchy h = context.hierarchy();
        RigElementKey parentKey = (RigElementKey) m.o[a[0]];
        if (!(h.find(parentKey) instanceof RigControlElement host) || host.isAnimationChannel()) {
            context.report(
                    RigContext.Severity.WARNING,
                    "Spawn Animation Channel: the rig has no control " + parentKey.name() + " to hang it under");
            return RigElementKey.NONE;
        }
        RigControlSettings settings = settingsFor(type, m.o[a[6]]);
        if (m.i[a[5]] != 0) {
            RigControlUnits.write(type, settings, settings.minimumValue, m, a[3]);
            RigControlUnits.write(type, settings, settings.maximumValue, m, a[4]);
            for (RigControlLimit limit : settings.limitEnabled) {
                limit.set(true, true);
            }
        }
        RigControlElement channel = context.controller().addAnimationChannel((String) m.o[a[1]], host, settings);
        RigControlValue value = new RigControlValue();
        RigControlUnits.write(type, channel.settings(), value, m, a[2]);
        h.setControlValue(channel, value, RigControlValueType.INITIAL);
        h.setControlValue(channel, value, RigControlValueType.CURRENT);
        return channel.key();
    }

    // ----------------------------------------------------------------------------------------------- unmaking

    /**
     * Removes an element. What hung under it stays where it is, under whatever else it hangs under or under
     * nothing. Only while the rig is constructed.
     *
     * @param item the element
     * @return whether there was one
     */
    @RigUnit(
            id = "hierarchy.remove_item",
            name = "Remove Item",
            category = CATEGORY,
            keywords = "delete,destroy",
            result = "success")
    public static boolean removeItem(RigElementKey item, @RigUnit.Context RigContext context) {
        if (!mayBuild(context, "Remove Item", false)) {
            return false;
        }
        RigElement element = context.hierarchy().find(item);
        return element != null && context.controller().removeElement(element);
    }

    /**
     * Puts the rig's elements back as the construction found them: everything it has made or changed so far is
     * gone. Only while the rig is constructed.
     */
    @RigUnit(id = "hierarchy.reset", name = "Reset Hierarchy", category = CATEGORY, keywords = "clear,default")
    public static void reset(@RigUnit.Context RigContext context) {
        if (mayBuild(context, "Reset Hierarchy", false)) {
            context.rig().resetHierarchy();
        }
    }

    /**
     * Gives the rig the bones of the skeleton it is working on: a bone for each joint, under the same parents, as
     * the skeleton stands at rest. A bone that is there already is put in line with the skeleton rather than made
     * again. Only while the rig is constructed.
     *
     * @param items the bones, in the skeleton's order
     */
    @RigUnit(
            id = "hierarchy.import_skeleton",
            name = "Import Skeleton",
            category = CATEGORY,
            keywords = "bones,joints,mesh")
    public static void importSkeleton(
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray items,
            @RigUnit.Context RigContext context) {
        items.clear();
        if (!mayBuild(context, "Import Skeleton", true)) {
            return;
        }
        Skeleton skeleton = context.rig().skeleton();
        if (skeleton == null) {
            context.report(RigContext.Severity.WARNING, "Import Skeleton: the rig is not working on a skeleton");
            return;
        }
        List<RigBoneElement> bones = context.controller().importBones(skeleton, false);
        for (int i = 0, n = bones.size(); i < n; i++) {
            items.add(bones.get(i).key());
        }
    }

    // ------------------------------------------------------------------------------------------------ parents

    /**
     * Gives an element one more parent it could follow, without following it yet: a space to switch to. A bone or a
     * socket has one parent, so for those this changes it. Only while the rig is constructed.
     *
     * @param child        the element
     * @param parent       the parent to add
     * @param displayLabel what the parent is called where the element's spaces are listed
     */
    @RigUnit(
            id = "hierarchy.add_parent",
            name = "Create Parent Relationship",
            category = CATEGORY,
            keywords = "space,constraint")
    public static void addParent(
            RigElementKey child, RigElementKey parent, String displayLabel, @RigUnit.Context RigContext context) {
        if (!mayBuild(context, "Create Parent Relationship", false)) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        RigTransformElement childElement = h.findTransform(child);
        RigTransformElement parentElement = h.findTransform(parent);
        if (childElement == null || parentElement == null) {
            context.report(
                    RigContext.Severity.WARNING,
                    "Create Parent Relationship: the rig has no " + (childElement == null ? child : parent));
            return;
        }
        RigHierarchyController controller = context.controller();
        if (controller.addParent(childElement, parentElement, 0f, true)
                && !displayLabel.isEmpty()
                && childElement instanceof RigMultiParentElement multi) {
            controller.setParentLabel(multi, multi.indexOfParent(parentElement), displayLabel);
        }
    }

    /**
     * Hangs an element under another and under nothing else, where it is. Only while the rig is constructed.
     *
     * @param child  the element
     * @param parent what it is to hang under
     */
    @RigUnit(
            id = "hierarchy.set_default_parent",
            name = "Set Default Parent",
            category = CATEGORY,
            keywords = "reparent")
    public static void setDefaultParent(
            RigElementKey child, RigElementKey parent, @RigUnit.Context RigContext context) {
        if (!mayBuild(context, "Set Default Parent", false)) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        RigTransformElement childElement = h.findTransform(child);
        RigTransformElement parentElement = h.findTransform(parent);
        if (childElement == null || parentElement == null) {
            context.report(
                    RigContext.Severity.WARNING,
                    "Set Default Parent: the rig has no " + (childElement == null ? child : parent));
            return;
        }
        context.controller().setParent(childElement, parentElement, true);
    }

    /**
     * Offers a control more spaces to be switched to by whoever animates it, without making them its parents.
     * Only while the rig is constructed.
     *
     * @param control the control
     * @param spaces  the elements it may be switched to follow
     * @param labels  what each is called in the list; fewer of them than spaces leaves the rest their own names
     */
    @RigUnit(id = "hierarchy.add_spaces", name = "Add Spaces", category = CATEGORY, keywords = "space,switch")
    public static void addSpaces(
            RigElementKey control,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray spaces,
            @RigUnit.Pin(elements = String.class) RigArray labels,
            @RigUnit.Context RigContext context) {
        if (!mayBuild(context, "Add Spaces", false)) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        if (!(h.find(control) instanceof RigControlElement element)) {
            context.report(RigContext.Severity.WARNING, "Add Spaces: the rig has no control " + control.name());
            return;
        }
        for (int i = 0, n = spaces.size(); i < n; i++) {
            RigElementKey space = spaces.get(i);
            if (h.findTransform(space) == null) {
                context.report(RigContext.Severity.WARNING, "Add Spaces: the rig has no " + space);
                continue;
            }
            context.controller().addAvailableSpace(element, space, i < labels.size() ? labels.<String>get(i) : "");
        }
    }

    /**
     * Lists a channel under more controls besides the one it hangs under, so that it is shown with each of them.
     * It stays the one channel, read and written by the name of the control it hangs under. Only while the rig is
     * constructed.
     *
     * @param channel the channel
     * @param hosts   the controls to list it under
     */
    @RigUnit(
            id = "hierarchy.set_channel_hosts",
            name = "Set Channel Hosts",
            category = CATEGORY,
            keywords = "attribute")
    public static void setChannelHosts(
            RigElementKey channel,
            @RigUnit.Pin(elements = RigElementKey.class) RigArray hosts,
            @RigUnit.Context RigContext context) {
        if (!mayBuild(context, "Set Channel Hosts", false)) {
            return;
        }
        RigHierarchy h = context.hierarchy();
        if (!(h.find(channel) instanceof RigControlElement element) || !element.isAnimationChannel()) {
            context.report(RigContext.Severity.WARNING, "Set Channel Hosts: " + channel + " is no animation channel");
            return;
        }
        for (int i = 0, n = hosts.size(); i < n; i++) {
            RigElementKey host = hosts.get(i);
            if (!(h.find(host) instanceof RigControlElement control) || control.isAnimationChannel()) {
                context.report(
                        RigContext.Severity.WARNING,
                        "Set Channel Hosts: " + host + " is no control to list a channel under");
                continue;
            }
            context.controller().addChannelHost(element, control);
        }
    }

    /**
     * Makes a null or a control follow one parent and no other: a space switch. In any event; while the rig is
     * constructed it is also what the element starts out following.
     *
     * @param mode           what it is to follow: nothing in the rig, the parent it was made under, or
     *                       {@code parent}
     * @param child          the null or the control
     * @param parent         what it is to follow, when {@code mode} says the element named; one it does not have
     *                       yet becomes its parent
     * @param maintainGlobal whether it stays where it is and its value changes, or keeps its value and jumps to
     *                       where that puts it under the new parent
     */
    @RigUnit(id = "hierarchy.switch_parent", name = "Switch Parent", category = CATEGORY, keywords = "space,follow")
    public static void switchParent(
            @RigUnit.Pin(value = "PARENT_ITEM") SwitchParentMode mode,
            RigElementKey child,
            RigElementKey parent,
            @RigUnit.Pin(value = "true") boolean maintainGlobal,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigTransformElement element = h.findTransform(child);
        if (element == null) {
            context.report(RigContext.Severity.WARNING, "Switch Parent: the rig has no " + child);
            return;
        }
        if (!(element instanceof RigMultiParentElement multi)) {
            context.report(
                    RigContext.Severity.WARNING,
                    "Switch Parent: " + child + " follows the one parent it has (only nulls and controls switch)");
            return;
        }
        RigTransformElement to;
        switch (mode) {
            case WORLD -> to = h.worldSpaceReference();
            case DEFAULT_PARENT -> to = multi.firstParent();
            default -> {
                to = h.findTransform(parent);
                if (to == null) {
                    context.report(RigContext.Severity.WARNING, "Switch Parent: the rig has no " + parent);
                    return;
                }
            }
        }
        if (to == null) {
            return;
        }
        // to stay where it is the element's own transform gives way; to keep its value it is carried along
        boolean jump = !maintainGlobal;
        h.switchToParent(multi, to, false, jump);
        if (context.isConstruction()) {
            h.switchToParent(multi, to, true, jump);
        }
    }

    /**
     * The parents of an element and how much each counts.
     *
     * @param child   the element
     * @param weights for each parent, how much it counts: x for where the element is, y for which way it is turned,
     *                z for how big it is
     * @param parents the parents, in the same order
     */
    @RigUnit(
            id = "hierarchy.get_parent_weights",
            name = "Get Parent Weights",
            category = CATEGORY,
            keywords = "space,follow",
            pure = true)
    public static void getParentWeights(
            RigElementKey child,
            @RigUnit.Out @RigUnit.Pin(elements = Vector3f.class) RigArray weights,
            @RigUnit.Out @RigUnit.Pin(elements = RigElementKey.class) RigArray parents,
            @RigUnit.Context RigContext context) {
        weights.clear();
        parents.clear();
        RigElement found = context.hierarchy().find(child);
        if (found == null) {
            if (child.isValid()) {
                context.report(RigContext.Severity.WARNING, "Get Parent Weights: the rig has no " + child);
            }
            return;
        }
        if (!(found instanceof RigTransformElement element)) {
            return;
        }
        for (int i = 0, n = element.parentCount(); i < n; i++) {
            parents.add(element.parent(i).key());
            weights.addDefault();
            Vector3f weight = weights.get(i);
            if (element instanceof RigMultiParentElement multi) {
                RigElementWeight of = multi.constraint(i).weight(false);
                weight.set(of.location, of.rotation, of.scale);
            } else {
                weight.set(1f);
            }
        }
    }

    /** What {@link #setParentWeights} remembers: room to hand a weight on in. */
    public static final class Weights {
        final RigElementWeight weight = new RigElementWeight();
    }

    /**
     * Says how much each of a null's or a control's parents counts, so that it can follow several at once, part
     * each. In any event; while the rig is constructed it is also how it starts out.
     *
     * @param child   the null or the control
     * @param weights for each of its parents in their order, how much it counts: x for where the element is, y for
     *                which way it is turned, z for how big it is. Another number of them than it has parents does
     *                nothing
     */
    @RigUnit(
            id = "hierarchy.set_parent_weights",
            name = "Set Parent Weights",
            category = CATEGORY,
            keywords = "space,follow,blend")
    public static void setParentWeights(
            RigElementKey child,
            @RigUnit.Pin(elements = Vector3f.class) RigArray weights,
            @RigUnit.State Weights state,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        RigTransformElement element = h.findTransform(child);
        if (element == null) {
            context.report(RigContext.Severity.WARNING, "Set Parent Weights: the rig has no " + child);
            return;
        }
        if (!(element instanceof RigMultiParentElement multi)) {
            context.report(
                    RigContext.Severity.WARNING,
                    "Set Parent Weights: " + child + " follows the one parent it has (only nulls and controls"
                            + " follow several)");
            return;
        }
        if (weights.size() != multi.parentCount()) {
            context.report(
                    RigContext.Severity.WARNING,
                    "Set Parent Weights: " + weights.size() + " weights for the " + multi.parentCount() + " parents of "
                            + child);
            return;
        }
        for (int i = 0, n = weights.size(); i < n; i++) {
            Vector3f weight = weights.get(i);
            state.weight.set(weight.x, weight.y, weight.z);
            h.setParentWeight(multi, i, state.weight, false, true);
            if (context.isConstruction()) {
                h.setParentWeight(multi, i, state.weight, true, true);
            }
        }
    }

    // -------------------------------------------------------------------------------------------------- shape

    /**
     * How a control is drawn.
     *
     * @param item      the control
     * @param visible   whether its shape is shown
     * @param color     the colour it is drawn in
     * @param transform where its shape is drawn, from the control itself
     * @return which shape of the rig's shapes is drawn for it
     */
    @RigUnit(
            id = "hierarchy.get_shape_settings",
            name = "Get Shape Settings",
            category = CATEGORY,
            keywords = "gizmo,draw",
            pure = true,
            result = "name")
    public static String getShapeSettings(
            RigElementKey item,
            @RigUnit.Out BoolRef visible,
            @RigUnit.Out RigColor color,
            @RigUnit.Out Trs transform,
            @RigUnit.Context RigContext context) {
        if (!(context.hierarchy().find(item) instanceof RigControlElement control)) {
            if (item.isValid()) {
                context.report(
                        RigContext.Severity.WARNING, "Get Shape Settings: the rig has no control " + item.name());
            }
            visible.value = false;
            color.set(0f, 0f, 0f, 1f);
            transform.identity();
            return RigControlSettings.DEFAULT_SHAPE;
        }
        RigControlSettings settings = control.settings();
        visible.value = settings.shapeVisible;
        color.setArgb(settings.shapeColor);
        context.hierarchy().getControlShapeTransform(control, RigTransformType.INITIAL_LOCAL, transform);
        return settings.shapeName;
    }

    /**
     * Changes how a control is drawn.
     *
     * @param item      the control
     * @param visible   whether its shape is shown
     * @param name      which shape of the rig's shapes is drawn for it
     * @param color     the colour it is drawn in
     * @param transform where its shape is drawn, from the control itself
     */
    @RigUnit(
            id = "hierarchy.set_shape_settings",
            name = "Set Shape Settings",
            category = CATEGORY,
            keywords = "gizmo,draw")
    public static void setShapeSettings(
            RigElementKey item,
            @RigUnit.Pin(value = "true") boolean visible,
            @RigUnit.Pin(value = RigControlSettings.DEFAULT_SHAPE, choices = RigNameSets.SHAPE) String name,
            @RigUnit.Pin(value = "1, 0, 0, 1") RigColor color,
            Trs transform,
            @RigUnit.Context RigContext context) {
        RigHierarchy h = context.hierarchy();
        if (!(h.find(item) instanceof RigControlElement control)) {
            if (item.isValid()) {
                context.report(
                        RigContext.Severity.WARNING, "Set Shape Settings: the rig has no control " + item.name());
            }
            return;
        }
        h.setControlVisibility(control, visible);
        h.setControlShapeName(control, name);
        h.setControlShapeColor(control, color.argb());
        h.setControlShapeTransform(control, RigTransformType.INITIAL_LOCAL, transform);
    }
}
