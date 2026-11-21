package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.controlrig.ControlRigAsset;
import com.lowdragmc.entitystudio.core.controlrig.ControlRigDefinition;
import com.lowdragmc.entitystudio.core.controlrig.RigVariables;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigBoneType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigConnectorElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlAnimationType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlAxis;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlLimit;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlSettings;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlTransformChannel;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValue;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlValueType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigControlVisibility;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigCurveElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementKey;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementType;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigElementWeight;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchy;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigHierarchyController;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigMultiParentElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformElement;
import com.lowdragmc.entitystudio.core.controlrig.hierarchy.RigTransformType;
import com.lowdragmc.entitystudio.core.ik.Trs;
import com.lowdragmc.entitystudio.core.rigvm.EulerRotationOrder;
import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.graph.RigGraph;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

/**
 * A rig on disk: {@code <name>.es_control_rig.nbt}.
 *
 * <pre>
 * settings   importBonesOnBind, proceduralElementLimit
 * variables  [ name, type (a rig type's id), public, readOnly, default ]
 * hierarchy  [ type, name, then by type:
 *                bone        bone (IMPORTED | USER)
 *                any place   parents [ type, name, weight, initialWeight, label ], initial (its transform from them)
 *                control     settings { ... }, value, offset, shape
 *                curve       value, set
 *                connector   description, primary, optional, array
 *              and metadata [ name, type, value | values ] ]
 * ir         the graph: nodes [ id, kind, ref, types, count, values { pin: text } ],
 *            links [ from, fromPin, to, toPin ], functions [ name, inputs, outputs, pure, body ]
 * </pre>
 *
 * <p>Those four are what the game reads. An editor keeps what else it needs to draw the rig's graph (where each
 * node is, its comments) beside them under keys of its own, which this neither reads nor disturbs
 * ({@link #write(ControlRigAsset, CompoundTag)}).
 *
 * <p>Numbers are stored as the bits they are, so a rig read back is the rig that was written to the last digit.
 * Enums are stored by name, and a name that is no longer one reads as the default: reordering an enum changes no
 * file. A value is stored as its type's own text; a type with no text (most that are not numbers, vectors or names)
 * is not stored and reads as the type's default.
 */
public final class ControlRigCodec {

    public static final String TYPE = "es_control_rig";

    public static final String SETTINGS = "settings";
    public static final String VARIABLES = "variables";
    public static final String HIERARCHY = "hierarchy";
    public static final String GRAPH = "ir";

    private ControlRigCodec() {}

    // ---------------------------------------------------------------------------------------------- the whole

    public static CompoundTag write(ControlRigAsset asset) {
        return write(asset, new CompoundTag());
    }

    /** Writes a rig's four segments into a tag, in place of the ones it has; its other keys are left alone. */
    public static CompoundTag write(ControlRigAsset asset, CompoundTag into) {
        CompoundTag settings = new CompoundTag();
        settings.putBoolean("importBonesOnBind", asset.importBonesOnBind());
        settings.putInt("proceduralElementLimit", asset.proceduralElementLimit());
        into.put(SETTINGS, settings);
        into.put(VARIABLES, writeVariables(asset.variables()));
        into.put(HIERARCHY, writeHierarchy(asset.hierarchy()));
        into.put(GRAPH, writeGraph(asset.graph()));
        return into;
    }

    public static ControlRigAsset readAsset(@Nullable CompoundTag tag) {
        ControlRigAsset asset = new ControlRigAsset();
        if (tag == null) {
            return asset;
        }
        CompoundTag settings = tag.getCompound(SETTINGS);
        asset.setImportBonesOnBind(settings.getBoolean("importBonesOnBind"));
        if (settings.contains("proceduralElementLimit")) {
            asset.setProceduralElementLimit(settings.getInt("proceduralElementLimit"));
        }
        asset.variables().addAll(readVariables(tag.getList(VARIABLES, Tag.TAG_COMPOUND)));
        readHierarchy(tag.getList(HIERARCHY, Tag.TAG_COMPOUND), asset.hierarchy());
        asset.setGraph(readGraph(tag.getCompound(GRAPH)));
        return asset;
    }

    /** The rig a file comes to: what the game asks for. */
    public static ControlRigDefinition read(@Nullable CompoundTag tag) {
        return readAsset(tag).define();
    }

    // ---------------------------------------------------------------------------------------------- variables

    public static ListTag writeVariables(List<RigVariables.Variable> variables) {
        ListTag list = new ListTag();
        for (RigVariables.Variable variable : variables) {
            CompoundTag tag = new CompoundTag();
            tag.putString("name", variable.name());
            tag.putString("type", variable.type().id());
            tag.putBoolean("public", variable.isPublic());
            tag.putBoolean("readOnly", variable.readOnly());
            if (variable.defaultValue() != null) {
                Tag value = writeValue(variable.type(), variable.defaultValue());
                if (value != null) {
                    tag.put("default", value);
                }
            }
            list.add(tag);
        }
        return list;
    }

    /** A variable of a type nothing registers any more is left out: there is nothing it could hold. */
    public static List<RigVariables.Variable> readVariables(ListTag list) {
        List<RigVariables.Variable> variables = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag tag = list.getCompound(i);
            RigType<?> type = RigType.byId(tag.getString("type"));
            if (type == null) {
                continue;
            }
            variables.add(new RigVariables.Variable(
                    tag.getString("name"),
                    type,
                    tag.getBoolean("public"),
                    tag.getBoolean("readOnly"),
                    tag.contains("default") ? readValue(type, tag.get("default")) : null));
        }
        return variables;
    }

    /**
     * A value as it is stored: its type's text, or for an array a list of its elements' texts. Null for a value of a
     * type that has no text.
     */
    @Nullable
    static Tag writeValue(RigType<?> type, Object value) {
        if (type.isArray()) {
            RigType<?> element = type.elementType();
            if (!element.hasText() || !(value instanceof RigArray array)) {
                return null;
            }
            ListTag list = new ListTag();
            for (int i = 0; i < array.size(); i++) {
                list.add(StringTag.valueOf(element.format(boxed(array, i))));
            }
            return list;
        }
        return type.hasText() ? StringTag.valueOf(type.format(value)) : null;
    }

    private static Object boxed(RigArray array, int index) {
        return switch (array.elementType().lane()) {
            case FLOAT -> array.getFloat(index);
            case INT -> intValue(array.elementType(), array.getInt(index));
            case OBJECT -> array.get(index);
        };
    }

    /** What a whole number in the integer lane is as a value of its type: a flag, an enum's constant, itself. */
    private static Object intValue(RigType<?> type, int raw) {
        if (type == RigType.BOOL) {
            return raw != 0;
        }
        if (type.isEnum()) {
            Object[] constants = type.constants();
            return constants[Math.max(0, Math.min(raw, constants.length - 1))];
        }
        return raw;
    }

    /** Null for what does not read as a value of the type: the type's own default is used then. */
    @Nullable
    static Object readValue(RigType<?> type, @Nullable Tag tag) {
        try {
            if (type.isArray()) {
                if (!(tag instanceof ListTag list)) {
                    return null;
                }
                RigType<?> element = type.elementType();
                RigArray array = new RigArray(element);
                for (int i = 0; i < list.size(); i++) {
                    Object value = element.parse(list.getString(i));
                    switch (element.lane()) {
                        case FLOAT -> array.addFloat((Float) value);
                        case INT ->
                            array.addInt(
                                    value instanceof Boolean flag
                                            ? (flag ? 1 : 0)
                                            : value instanceof Enum<?> constant ? constant.ordinal() : (Integer) value);
                        case OBJECT -> array.add(value);
                    }
                }
                return array;
            }
            return tag instanceof StringTag text ? type.parse(text.getAsString()) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------------------------------------- hierarchy

    public static ListTag writeHierarchy(RigHierarchy hierarchy) {
        ListTag list = new ListTag();
        Trs transform = new Trs();
        RigControlValue value = new RigControlValue();
        for (int i = 0; i < hierarchy.size(); i++) {
            RigElement element = hierarchy.get(i);
            if (element instanceof RigControlElement control && control.settings().transientControl) {
                // made by an editor for the moment, to drag something by
                continue;
            }
            CompoundTag tag = new CompoundTag();
            tag.putString("type", element.type().name());
            tag.putString("name", element.name());
            if (element instanceof RigBoneElement bone) {
                tag.putString("bone", bone.boneType().name());
            }
            if (element instanceof RigTransformElement place) {
                writeParents(hierarchy, place, tag);
                if (element instanceof RigControlElement control) {
                    tag.put("settings", writeSettings(control.settings()));
                    hierarchy.getControlValue(control, RigControlValueType.INITIAL, value);
                    tag.putIntArray("value", bits(value));
                    tag.putIntArray(
                            "offset",
                            bits(hierarchy.getControlOffsetTransform(
                                    control, RigTransformType.INITIAL_LOCAL, transform)));
                    tag.putIntArray(
                            "shape",
                            bits(hierarchy.getControlShapeTransform(
                                    control, RigTransformType.INITIAL_LOCAL, transform)));
                } else {
                    tag.putIntArray("initial", bits(hierarchy.getInitialLocalTransform(place, transform)));
                }
            } else if (element instanceof RigCurveElement curve) {
                tag.putFloat("value", hierarchy.getCurveValue(curve));
                tag.putBoolean("set", hierarchy.isCurveValueSet(curve));
            } else if (element instanceof RigConnectorElement connector) {
                tag.putString("description", connector.description());
                tag.putBoolean("primary", connector.isPrimary());
                tag.putBoolean("optional", connector.isOptional());
                tag.putBoolean("array", connector.isArray());
            }
            ListTag metadata = writeMetadata(hierarchy, element);
            if (!metadata.isEmpty()) {
                tag.put("metadata", metadata);
            }
            list.add(tag);
        }
        return list;
    }

    private static void writeParents(RigHierarchy hierarchy, RigTransformElement element, CompoundTag tag) {
        ListTag parents = new ListTag();
        for (int p = 0; p < element.parentCount(); p++) {
            RigTransformElement parent = element.parent(p);
            CompoundTag link = new CompoundTag();
            link.putString("type", parent.type().name());
            link.putString("name", parent.name());
            if (element instanceof RigMultiParentElement multi) {
                link.putIntArray("weight", bits(multi.constraint(p).weight(false)));
                link.putIntArray("initialWeight", bits(multi.constraint(p).weight(true)));
                link.putString("label", multi.constraint(p).displayLabel());
            }
            parents.add(link);
        }
        tag.put("parents", parents);
    }

    /**
     * Fills an empty hierarchy from what {@link #writeHierarchy} wrote. An element of a type that is no longer one,
     * and a parent that is no longer there, are left out.
     */
    public static void readHierarchy(ListTag list, RigHierarchy hierarchy) {
        boolean enabled = hierarchy.isControllerEnabled();
        hierarchy.setControllerEnabled(true);
        RigHierarchyController controller = hierarchy.controller();
        // every element first, in the order they are listed, which is the order they answer in when asked for
        // "all the bones"; an element may be listed before what it hangs under
        RigElement[] made = new RigElement[list.size()];
        RigControlSettings settings = new RigControlSettings();
        // An animation channel cannot be made without the control it hangs under, which may be listed after it:
        // it is made as a control of the same kind, and told it is a channel once it hangs there.
        RigControlSettings[] channels = new RigControlSettings[list.size()];
        for (int i = 0; i < list.size(); i++) {
            CompoundTag tag = list.getCompound(i);
            RigElementType type = enumOf(RigElementType.class, tag.getString("type"), null);
            String name = tag.getString("name");
            if (type == null || name.isEmpty() || hierarchy.find(new RigElementKey(type, name)) != null) {
                continue;
            }
            made[i] = switch (type) {
                case BONE ->
                    controller.addBone(
                            name,
                            null,
                            null,
                            false,
                            enumOf(RigBoneType.class, tag.getString("bone"), RigBoneType.USER));
                case NULL -> controller.addNull(name, null, null, false);
                case SOCKET -> controller.addSocket(name, null, null, false);
                case REFERENCE -> controller.addReference(name, null);
                case CONTROL -> {
                    readSettings(tag.getCompound("settings"), settings);
                    if (settings.animationType == RigControlAnimationType.ANIMATION_CHANNEL) {
                        channels[i] = settings.copy();
                        settings.animationType = RigControlAnimationType.ANIMATION_CONTROL;
                    }
                    yield controller.addControl(name, null, settings, null, null, null);
                }
                case CURVE -> {
                    RigCurveElement curve = controller.addCurve(name, 0f);
                    if (tag.getBoolean("set")) {
                        hierarchy.setCurveValue(curve, tag.getFloat("value"));
                    }
                    yield curve;
                }
                case CONNECTOR ->
                    controller.addConnector(
                            name,
                            !tag.contains("primary") || tag.getBoolean("primary"),
                            tag.getBoolean("optional"),
                            tag.getBoolean("array"),
                            tag.getString("description"));
                default -> null;
            };
        }
        RigElementWeight weight = new RigElementWeight();
        for (int i = 0; i < list.size(); i++) {
            if (made[i] instanceof RigTransformElement element) {
                readParents(list.getCompound(i).getList("parents", Tag.TAG_COMPOUND), element, hierarchy, weight);
            }
            if (channels[i] != null && made[i] instanceof RigControlElement channel) {
                // only under a control is it a channel: one whose control is gone stays a control of its kind
                if (channel.parentCount() == 1 && channel.parent(0) instanceof RigControlElement) {
                    hierarchy.setControlSettings(channel, channels[i]);
                }
            }
        }
        // where each stands, last: a transform from a parent means nothing until the parent is the parent
        Trs transform = new Trs();
        RigControlValue value = new RigControlValue();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag tag = list.getCompound(i);
            if (made[i] instanceof RigControlElement control) {
                if (readBits(tag, "offset", transform)) {
                    hierarchy.setControlOffsetTransform(control, RigTransformType.INITIAL_LOCAL, transform, true);
                }
                if (readBits(tag, "shape", transform)) {
                    hierarchy.setControlShapeTransform(control, RigTransformType.INITIAL_LOCAL, transform);
                }
                if (readBits(tag, "value", value)) {
                    hierarchy.setControlValue(control, value, RigControlValueType.INITIAL);
                }
            } else if (made[i] instanceof RigTransformElement element && readBits(tag, "initial", transform)) {
                hierarchy.setInitialLocalTransform(element, transform, true);
            }
            if (made[i] != null) {
                readMetadata(tag.getList("metadata", Tag.TAG_COMPOUND), made[i], hierarchy);
            }
        }
        hierarchy.resetPoseToInitial(RigElementType.ALL);
        hierarchy.setControllerEnabled(enabled);
    }

    private static void readParents(
            ListTag parents, RigTransformElement element, RigHierarchy hierarchy, RigElementWeight weight) {
        RigHierarchyController controller = hierarchy.controller();
        for (int p = 0; p < parents.size(); p++) {
            CompoundTag link = parents.getCompound(p);
            RigElementType type = enumOf(RigElementType.class, link.getString("type"), null);
            RigTransformElement parent =
                    type == null ? null : hierarchy.findTransform(new RigElementKey(type, link.getString("name")));
            if (parent == null) {
                continue;
            }
            if (!(element instanceof RigMultiParentElement multi)) {
                controller.setParent(element, parent, false);
                continue;
            }
            if (!controller.addParent(element, parent, 1f, false)) {
                continue;
            }
            int index = multi.indexOfParent(parent);
            controller.setParentLabel(multi, index, link.getString("label"));
            if (readBits(link, "initialWeight", weight)) {
                hierarchy.setParentWeight(multi, index, weight, true, true);
            }
            if (readBits(link, "weight", weight)) {
                hierarchy.setParentWeight(multi, index, weight, false, true);
            }
        }
    }

    // ----------------------------------------------------------------------------------------------- controls

    static CompoundTag writeSettings(RigControlSettings settings) {
        CompoundTag tag = new CompoundTag();
        tag.putString("animationType", settings.animationType.name());
        tag.putString("controlType", settings.controlType.name());
        tag.putString("displayName", settings.displayName);
        tag.putString("primaryAxis", settings.primaryAxis.name());
        byte[] limits = new byte[settings.limitEnabled.length];
        for (int i = 0; i < limits.length; i++) {
            limits[i] =
                    (byte) ((settings.limitEnabled[i].minimum ? 1 : 0) | (settings.limitEnabled[i].maximum ? 2 : 0));
        }
        tag.putByteArray("limits", limits);
        tag.putBoolean("drawLimits", settings.drawLimits);
        tag.putIntArray("minimum", bits(settings.minimumValue));
        tag.putIntArray("maximum", bits(settings.maximumValue));
        tag.putBoolean("shapeVisible", settings.shapeVisible);
        tag.putString("shapeVisibility", settings.shapeVisibility.name());
        tag.putString("shapeName", settings.shapeName);
        tag.putInt("shapeColor", settings.shapeColor);
        tag.putString("controlEnum", settings.controlEnum);
        ListTag spaces = new ListTag();
        for (RigControlSettings.Space space : settings.availableSpaces) {
            CompoundTag entry = writeKey(space.key());
            entry.putString("label", space.label());
            spaces.add(entry);
        }
        tag.put("availableSpaces", spaces);
        tag.put("removedSpaces", writeKeys(settings.removedSpaces));
        tag.put("drivenControls", writeKeys(settings.drivenControls));
        tag.putBoolean("groupWithParentControl", settings.groupWithParentControl);
        tag.putBoolean("restrictSpaceSwitching", settings.restrictSpaceSwitching);
        ListTag channels = new ListTag();
        for (RigControlTransformChannel channel : settings.filteredChannels) {
            channels.add(StringTag.valueOf(channel.name()));
        }
        tag.put("filteredChannels", channels);
        tag.putString("preferredRotationOrder", settings.preferredRotationOrder.name());
        tag.putBoolean("usePreferredRotationOrder", settings.usePreferredRotationOrder);
        return tag;
    }

    /** @return {@code into}, made the settings a tag holds; what the tag does not say is as a new control has it */
    static RigControlSettings readSettings(CompoundTag tag, RigControlSettings into) {
        RigControlSettings fresh = new RigControlSettings();
        into.set(fresh);
        into.animationType = enumOf(RigControlAnimationType.class, tag.getString("animationType"), fresh.animationType);
        into.controlType = enumOf(RigControlType.class, tag.getString("controlType"), fresh.controlType);
        into.displayName = tag.getString("displayName");
        into.primaryAxis = enumOf(RigControlAxis.class, tag.getString("primaryAxis"), fresh.primaryAxis);
        into.setupLimitsForType();
        byte[] limits = tag.getByteArray("limits");
        for (int i = 0; i < into.limitEnabled.length; i++) {
            int flags = i < limits.length ? limits[i] : 0;
            into.limitEnabled[i] = new RigControlLimit((flags & 1) != 0, (flags & 2) != 0);
        }
        into.drawLimits = !tag.contains("drawLimits") || tag.getBoolean("drawLimits");
        into.minimumValue.setIdentity(into.controlType);
        into.maximumValue.setIdentity(into.controlType);
        readBits(tag, "minimum", into.minimumValue);
        readBits(tag, "maximum", into.maximumValue);
        into.shapeVisible = !tag.contains("shapeVisible") || tag.getBoolean("shapeVisible");
        into.shapeVisibility =
                enumOf(RigControlVisibility.class, tag.getString("shapeVisibility"), fresh.shapeVisibility);
        into.shapeName = tag.contains("shapeName") ? tag.getString("shapeName") : fresh.shapeName;
        into.shapeColor = tag.contains("shapeColor") ? tag.getInt("shapeColor") : fresh.shapeColor;
        into.controlEnum = tag.getString("controlEnum");
        ListTag spaces = tag.getList("availableSpaces", Tag.TAG_COMPOUND);
        for (int i = 0; i < spaces.size(); i++) {
            RigElementKey key = readKey(spaces.getCompound(i));
            if (key != null) {
                into.availableSpaces.add(
                        new RigControlSettings.Space(key, spaces.getCompound(i).getString("label")));
            }
        }
        readKeys(tag.getList("removedSpaces", Tag.TAG_COMPOUND), into.removedSpaces);
        readKeys(tag.getList("drivenControls", Tag.TAG_COMPOUND), into.drivenControls);
        into.groupWithParentControl = tag.getBoolean("groupWithParentControl");
        into.restrictSpaceSwitching = tag.getBoolean("restrictSpaceSwitching");
        ListTag channels = tag.getList("filteredChannels", Tag.TAG_STRING);
        for (int i = 0; i < channels.size(); i++) {
            RigControlTransformChannel channel = enumOf(RigControlTransformChannel.class, channels.getString(i), null);
            if (channel != null) {
                into.filteredChannels.add(channel);
            }
        }
        into.preferredRotationOrder =
                enumOf(EulerRotationOrder.class, tag.getString("preferredRotationOrder"), fresh.preferredRotationOrder);
        into.usePreferredRotationOrder = tag.getBoolean("usePreferredRotationOrder");
        return into;
    }

    private static CompoundTag writeKey(RigElementKey key) {
        CompoundTag tag = new CompoundTag();
        tag.putString("type", key.type().name());
        tag.putString("name", key.name());
        return tag;
    }

    @Nullable
    private static RigElementKey readKey(CompoundTag tag) {
        RigElementType type = enumOf(RigElementType.class, tag.getString("type"), null);
        return type == null ? null : new RigElementKey(type, tag.getString("name"));
    }

    private static ListTag writeKeys(List<RigElementKey> keys) {
        ListTag list = new ListTag();
        for (RigElementKey key : keys) {
            list.add(writeKey(key));
        }
        return list;
    }

    private static void readKeys(ListTag list, List<RigElementKey> into) {
        for (int i = 0; i < list.size(); i++) {
            RigElementKey key = readKey(list.getCompound(i));
            if (key != null) {
                into.add(key);
            }
        }
    }

    // ----------------------------------------------------------------------------------------------- metadata

    /**
     * What is stored on an element by name. A value is written with the rig type its Java class is the class of, a
     * list as a list of that type; what has no such type, or a type with no text, is not written.
     */
    private static ListTag writeMetadata(RigHierarchy hierarchy, RigElement element) {
        ListTag list = new ListTag();
        for (String name : hierarchy.metadataNames(element)) {
            Object value = hierarchy.getMetadata(element, name);
            CompoundTag tag = new CompoundTag();
            tag.putString("name", name);
            if (value instanceof List<?> values) {
                RigType<?> type = values.isEmpty()
                        ? RigType.STRING
                        : RigType.forClass(values.get(0).getClass());
                if (type == null || !type.hasText()) {
                    continue;
                }
                ListTag texts = new ListTag();
                for (Object each : values) {
                    texts.add(StringTag.valueOf(type.format(each)));
                }
                tag.putString("type", type.id());
                tag.put("values", texts);
            } else {
                RigType<?> type = value == null ? null : RigType.forClass(value.getClass());
                if (type == null || !type.hasText()) {
                    continue;
                }
                tag.putString("type", type.id());
                tag.putString("value", type.format(value));
            }
            list.add(tag);
        }
        return list;
    }

    private static void readMetadata(ListTag list, RigElement element, RigHierarchy hierarchy) {
        for (int i = 0; i < list.size(); i++) {
            CompoundTag tag = list.getCompound(i);
            RigType<?> type = RigType.byId(tag.getString("type"));
            if (type == null) {
                continue;
            }
            try {
                if (tag.contains("values")) {
                    ListTag texts = tag.getList("values", Tag.TAG_STRING);
                    List<Object> values = new ArrayList<>(texts.size());
                    for (int k = 0; k < texts.size(); k++) {
                        values.add(type.parse(texts.getString(k)));
                    }
                    hierarchy.setMetadata(element, tag.getString("name"), List.copyOf(values));
                } else {
                    hierarchy.setMetadata(element, tag.getString("name"), type.parse(tag.getString("value")));
                }
            } catch (IllegalArgumentException e) {
                // text that is no longer a value of its type: the entry is dropped
            }
        }
    }

    // -------------------------------------------------------------------------------------------------- graph

    public static CompoundTag writeGraph(RigGraph graph) {
        CompoundTag tag = new CompoundTag();
        ListTag nodes = new ListTag();
        for (RigGraph.Node node : graph.nodes()) {
            CompoundTag entry = new CompoundTag();
            entry.putInt("id", node.id());
            entry.putString("kind", node.kind());
            if (!node.ref().isEmpty()) {
                entry.putString("ref", node.ref());
            }
            if (!node.types().isEmpty()) {
                ListTag types = new ListTag();
                node.types().forEach(type -> types.add(StringTag.valueOf(type)));
                entry.put("types", types);
            }
            if (node.count() != 0) {
                entry.putInt("count", node.count());
            }
            if (!node.values().isEmpty()) {
                CompoundTag values = new CompoundTag();
                // sorted: the same graph is the same bytes whatever order its map happens to be in
                new TreeMap<>(node.values()).forEach(values::putString);
                entry.put("values", values);
            }
            nodes.add(entry);
        }
        tag.put("nodes", nodes);
        ListTag links = new ListTag();
        for (RigGraph.Link link : graph.links()) {
            CompoundTag entry = new CompoundTag();
            entry.putInt("from", link.fromNode());
            entry.putString("fromPin", link.fromPin());
            entry.putInt("to", link.toNode());
            entry.putString("toPin", link.toPin());
            links.add(entry);
        }
        tag.put("links", links);
        if (!graph.functions().isEmpty()) {
            // a list, in the graph's own order: the keys of a compound come back in no order at all, and the order
            // an author's functions are listed in is part of the rig
            ListTag functions = new ListTag();
            graph.functions().forEach((name, function) -> {
                CompoundTag entry = new CompoundTag();
                entry.putString("name", name);
                entry.put("inputs", writeParameters(function.inputs()));
                entry.put("outputs", writeParameters(function.outputs()));
                entry.putBoolean("pure", function.pure());
                entry.put("body", writeGraph(function.body()));
                functions.add(entry);
            });
            tag.put("functions", functions);
        }
        return tag;
    }

    public static RigGraph readGraph(CompoundTag tag) {
        List<RigGraph.Node> nodes = new ArrayList<>();
        ListTag nodeList = tag.getList("nodes", Tag.TAG_COMPOUND);
        for (int i = 0; i < nodeList.size(); i++) {
            CompoundTag entry = nodeList.getCompound(i);
            List<String> types = new ArrayList<>();
            ListTag typeList = entry.getList("types", Tag.TAG_STRING);
            for (int k = 0; k < typeList.size(); k++) {
                types.add(typeList.getString(k));
            }
            Map<String, String> values = new LinkedHashMap<>();
            CompoundTag valueTag = entry.getCompound("values");
            for (String pin : valueTag.getAllKeys()) {
                values.put(pin, valueTag.getString(pin));
            }
            nodes.add(new RigGraph.Node(
                    entry.getInt("id"),
                    entry.getString("kind"),
                    entry.getString("ref"),
                    types,
                    entry.getInt("count"),
                    values));
        }
        List<RigGraph.Link> links = new ArrayList<>();
        ListTag linkList = tag.getList("links", Tag.TAG_COMPOUND);
        for (int i = 0; i < linkList.size(); i++) {
            CompoundTag entry = linkList.getCompound(i);
            links.add(new RigGraph.Link(
                    entry.getInt("from"), entry.getString("fromPin"), entry.getInt("to"), entry.getString("toPin")));
        }
        Map<String, RigGraph.Function> functions = new LinkedHashMap<>();
        ListTag functionList = tag.getList("functions", Tag.TAG_COMPOUND);
        for (int i = 0; i < functionList.size(); i++) {
            CompoundTag entry = functionList.getCompound(i);
            String name = entry.getString("name");
            functions.put(
                    name,
                    new RigGraph.Function(
                            name,
                            readParameters(entry.getList("inputs", Tag.TAG_COMPOUND)),
                            readParameters(entry.getList("outputs", Tag.TAG_COMPOUND)),
                            entry.getBoolean("pure"),
                            readGraph(entry.getCompound("body"))));
        }
        return new RigGraph(nodes, links, functions);
    }

    private static ListTag writeParameters(List<RigGraph.Parameter> parameters) {
        ListTag list = new ListTag();
        for (RigGraph.Parameter parameter : parameters) {
            CompoundTag tag = new CompoundTag();
            tag.putString("name", parameter.name());
            tag.putString("type", parameter.type());
            list.add(tag);
        }
        return list;
    }

    private static List<RigGraph.Parameter> readParameters(ListTag list) {
        List<RigGraph.Parameter> parameters = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            parameters.add(new RigGraph.Parameter(
                    list.getCompound(i).getString("name"), list.getCompound(i).getString("type")));
        }
        return parameters;
    }

    // --------------------------------------------------------------------------------------------------- bits

    private static int[] bits(Trs t) {
        return new int[] {
            Float.floatToRawIntBits(t.translation.x),
            Float.floatToRawIntBits(t.translation.y),
            Float.floatToRawIntBits(t.translation.z),
            Float.floatToRawIntBits(t.rotation.x),
            Float.floatToRawIntBits(t.rotation.y),
            Float.floatToRawIntBits(t.rotation.z),
            Float.floatToRawIntBits(t.rotation.w),
            Float.floatToRawIntBits(t.scale.x),
            Float.floatToRawIntBits(t.scale.y),
            Float.floatToRawIntBits(t.scale.z)
        };
    }

    private static boolean readBits(CompoundTag tag, String key, Trs into) {
        int[] bits = tag.getIntArray(key);
        if (bits.length != 10) {
            return false;
        }
        into.translation.set(
                Float.intBitsToFloat(bits[0]), Float.intBitsToFloat(bits[1]), Float.intBitsToFloat(bits[2]));
        into.rotation.set(
                Float.intBitsToFloat(bits[3]),
                Float.intBitsToFloat(bits[4]),
                Float.intBitsToFloat(bits[5]),
                Float.intBitsToFloat(bits[6]));
        into.scale.set(Float.intBitsToFloat(bits[7]), Float.intBitsToFloat(bits[8]), Float.intBitsToFloat(bits[9]));
        return true;
    }

    /** A control's value: its nine numbers, then its rotation. */
    private static int[] bits(RigControlValue value) {
        int[] bits = new int[13];
        for (int i = 0; i < 9; i++) {
            bits[i] = Float.floatToRawIntBits(value.values[i]);
        }
        bits[9] = Float.floatToRawIntBits(value.rotation.x);
        bits[10] = Float.floatToRawIntBits(value.rotation.y);
        bits[11] = Float.floatToRawIntBits(value.rotation.z);
        bits[12] = Float.floatToRawIntBits(value.rotation.w);
        return bits;
    }

    private static boolean readBits(CompoundTag tag, String key, RigControlValue into) {
        int[] bits = tag.getIntArray(key);
        if (bits.length != 13) {
            return false;
        }
        for (int i = 0; i < 9; i++) {
            into.values[i] = Float.intBitsToFloat(bits[i]);
        }
        into.rotation.set(
                Float.intBitsToFloat(bits[9]),
                Float.intBitsToFloat(bits[10]),
                Float.intBitsToFloat(bits[11]),
                Float.intBitsToFloat(bits[12]));
        return true;
    }

    private static int[] bits(RigElementWeight weight) {
        return new int[] {
            Float.floatToRawIntBits(weight.location),
            Float.floatToRawIntBits(weight.rotation),
            Float.floatToRawIntBits(weight.scale)
        };
    }

    private static boolean readBits(CompoundTag tag, String key, RigElementWeight into) {
        int[] bits = tag.getIntArray(key);
        if (bits.length != 3) {
            return false;
        }
        into.set(Float.intBitsToFloat(bits[0]), Float.intBitsToFloat(bits[1]), Float.intBitsToFloat(bits[2]));
        return true;
    }

    @Nullable
    private static <E extends Enum<E>> E enumOf(Class<E> type, String name, @Nullable E fallback) {
        for (E constant : type.getEnumConstants()) {
            if (constant.name().equals(name)) {
                return constant;
            }
        }
        return fallback;
    }
}
