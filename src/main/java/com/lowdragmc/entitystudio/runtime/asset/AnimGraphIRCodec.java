package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayerBlend;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRVariable;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.io.FloatPacking;
import com.lowdragmc.entitystudio.runtime.animation.EsVarTypes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * NBT codec for {@link IRGraph} — the {@code ir} segment of an {@code es_abp} asset (design doc 07 §2/§7). The runtime
 * loads graphs through this segment alone, never through the edit-time graph model. Node/wire order is preserved (it
 * breaks equal-priority transition ties).
 *
 * <p>Option/attr values are wrapped as {@code {t: typeCode, v: value}} compounds so that int[] and float[] (both
 * IntArrayTag on disk) stay distinguishable.
 */
public final class AnimGraphIRCodec {
    private static final byte VAL_STRING = 0;
    private static final byte VAL_INT = 1;
    private static final byte VAL_FLOAT = 2;
    private static final byte VAL_BOOL = 3;
    private static final byte VAL_INT_ARRAY = 4;
    private static final byte VAL_FLOAT_ARRAY = 5;
    private static final byte VAL_STRING_ARRAY = 6;

    private AnimGraphIRCodec() {}

    public static CompoundTag write(IRGraph graph) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("irVersion", graph.irVersion());
        tag.putString("graphType", graph.graphType());
        // blueprint-level, so only the root graph ever carries a meaningful one; written
        // unconditionally because a nested graph round-tripping to the default costs one string
        tag.putString("rootMotionMode", graph.rootMotionMode().name());

        ListTag nodes = new ListTag();
        for (IRNode node : graph.nodes()) {
            CompoundTag nodeTag = new CompoundTag();
            nodeTag.putUUID("id", node.id());
            nodeTag.putString("type", node.typeId());
            nodeTag.put("options", writeValueMap(node.options()));
            nodes.add(nodeTag);
        }
        tag.put("nodes", nodes);

        ListTag wires = new ListTag();
        for (IRWire wire : graph.wires()) {
            CompoundTag wireTag = new CompoundTag();
            wireTag.putUUID("from", wire.fromNode());
            wireTag.putString("fromPort", wire.fromPort());
            wireTag.putUUID("to", wire.toNode());
            wireTag.putString("toPort", wire.toPort());
            if (!wire.attrs().isEmpty()) {
                wireTag.put("attrs", writeValueMap(wire.attrs()));
            }
            if (wire.nestedKey() != null) {
                wireTag.putString("nestedKey", wire.nestedKey());
            }
            wires.add(wireTag);
        }
        tag.put("wires", wires);

        ListTag variables = new ListTag();
        for (IRVariable variable : graph.variables()) {
            CompoundTag varTag = new CompoundTag();
            varTag.putString("name", variable.name());
            // id, not ordinal: the set of types is open (derived from type handles, EsVarTypes), so no ordinal is
            // stable
            varTag.putString("typeId", variable.type().id());
            // every component: writing only the first silently dropped a vector's Y and Z on bake
            varTag.putFloat("default", variable.defaultValue());
            for (int c = 1; c < variable.type().width(); c++) {
                varTag.putFloat("default" + c, variable.defaultValue(c));
            }
            // a zero-width type has no defaults, and its width is otherwise unrecoverable: the number of
            // "defaultN" keys says 1 for a scalar and for a reference. Written only for width 0, so every other
            // blueprint keeps a byte-identical ir segment
            if (variable.type().width() == 0) {
                varTag.putInt("width", 0);
            }
            // the asset an author picked for a reference variable; only when there is one, for the same reason
            if (variable.referenceDefault() != null) {
                varTag.putString("ref", variable.referenceDefault());
            }
            variables.add(varTag);
        }
        tag.put("variables", variables);

        // Animation layer signatures, only when there are any, so a blueprint that declares none keeps a
        // byte-identical ir segment: what the runtime's "has this asset been re-saved?" identity check compares.
        if (!graph.layers().isEmpty()) {
            ListTag layers = new ListTag();
            for (IRLayer layer : graph.layers()) {
                CompoundTag layerTag = new CompoundTag();
                layerTag.putString("name", layer.name());
                ListTag inputs = new ListTag();
                for (String input : layer.inputs()) {
                    inputs.add(StringTag.valueOf(input));
                }
                layerTag.put("inputs", inputs);
                // only when set, so a layer without fades keeps a byte-identical segment
                if (!layer.blend().isNone()) {
                    layerTag.put("blend", writeLayerBlend(layer.blend()));
                }
                layers.add(layerTag);
            }
            tag.put("layers", layers);
        }

        CompoundTag nested = new CompoundTag();
        for (Map.Entry<String, IRGraph> entry : graph.nested().entrySet()) {
            nested.put(entry.getKey(), write(entry.getValue()));
        }
        tag.put("nested", nested);
        return tag;
    }

    public static IRGraph read(CompoundTag tag) {
        int irVersion = tag.getInt("irVersion");
        String graphType = tag.getString("graphType");

        ListTag nodesTag = tag.getList("nodes", Tag.TAG_COMPOUND);
        List<IRNode> nodes = new ArrayList<>(nodesTag.size());
        for (int i = 0; i < nodesTag.size(); i++) {
            CompoundTag nodeTag = nodesTag.getCompound(i);
            nodes.add(new IRNode(
                    nodeTag.getUUID("id"), nodeTag.getString("type"), readValueMap(nodeTag.getCompound("options"))));
        }

        ListTag wiresTag = tag.getList("wires", Tag.TAG_COMPOUND);
        List<IRWire> wires = new ArrayList<>(wiresTag.size());
        for (int i = 0; i < wiresTag.size(); i++) {
            CompoundTag wireTag = wiresTag.getCompound(i);
            wires.add(new IRWire(
                    wireTag.getUUID("from"),
                    wireTag.getString("fromPort"),
                    wireTag.getUUID("to"),
                    wireTag.getString("toPort"),
                    wireTag.contains("attrs", Tag.TAG_COMPOUND) ? readValueMap(wireTag.getCompound("attrs")) : Map.of(),
                    wireTag.contains("nestedKey", Tag.TAG_STRING) ? wireTag.getString("nestedKey") : null));
        }

        ListTag variablesTag = tag.getList("variables", Tag.TAG_COMPOUND);
        List<IRVariable> variables = new ArrayList<>(variablesTag.size());
        for (int i = 0; i < variablesTag.size(); i++) {
            CompoundTag varTag = variablesTag.getCompound(i);
            VarType type = readType(varTag);
            float[] defaults = new float[type.width()];
            for (int c = 0; c < defaults.length; c++) {
                defaults[c] = varTag.getFloat(c == 0 ? "default" : "default" + c);
            }
            variables.add(
                    varTag.contains("ref", Tag.TAG_STRING)
                            ? IRVariable.reference(varTag.getString("name"), type, varTag.getString("ref"))
                            : new IRVariable(varTag.getString("name"), type, defaults));
        }

        ListTag layersTag = tag.getList("layers", Tag.TAG_COMPOUND);
        List<IRLayer> layers = new ArrayList<>(layersTag.size());
        for (int i = 0; i < layersTag.size(); i++) {
            CompoundTag layerTag = layersTag.getCompound(i);
            ListTag inputsTag = layerTag.getList("inputs", Tag.TAG_STRING);
            List<String> inputs = new ArrayList<>(inputsTag.size());
            for (int c = 0; c < inputsTag.size(); c++) {
                inputs.add(inputsTag.getString(c));
            }
            layers.add(new IRLayer(
                    layerTag.getString("name"),
                    inputs,
                    layerTag.contains("blend", Tag.TAG_COMPOUND)
                            ? readLayerBlend(layerTag.getCompound("blend"))
                            : IRLayerBlend.NONE));
        }

        CompoundTag nestedTag = tag.getCompound("nested");
        Map<String, IRGraph> nested = new HashMap<>();
        for (String key : nestedTag.getAllKeys()) {
            nested.put(key, read(nestedTag.getCompound(key)));
        }
        return new IRGraph(
                irVersion,
                graphType,
                nodes,
                wires,
                variables,
                nested,
                RootMotionMode.parse(tag.getString("rootMotionMode")),
                layers);
    }

    /**
     * Each side only when set: an absent time reads back as unset. The editor's blueprint document stores a layer's
     * fades with the same two calls.
     */
    public static CompoundTag writeLayerBlend(IRLayerBlend blend) {
        CompoundTag tag = new CompoundTag();
        if (blend.hasBlendIn()) {
            tag.putFloat("inTime", blend.blendInTime());
        }
        if (!blend.blendInProfile().isEmpty()) {
            tag.putString("inProfile", blend.blendInProfile());
        }
        if (blend.hasBlendOut()) {
            tag.putFloat("outTime", blend.blendOutTime());
        }
        if (!blend.blendOutProfile().isEmpty()) {
            tag.putString("outProfile", blend.blendOutProfile());
        }
        return tag;
    }

    public static IRLayerBlend readLayerBlend(CompoundTag tag) {
        return new IRLayerBlend(
                tag.contains("inTime", Tag.TAG_FLOAT) ? tag.getFloat("inTime") : -1f,
                tag.getString("inProfile"),
                tag.contains("outTime", Tag.TAG_FLOAT) ? tag.getFloat("outTime") : -1f,
                tag.getString("outProfile"));
    }

    private static CompoundTag writeValueMap(Map<String, Object> values) {
        CompoundTag tag = new CompoundTag();
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            CompoundTag valueTag = new CompoundTag();
            Object value = entry.getValue();
            if (value instanceof String s) {
                valueTag.putByte("t", VAL_STRING);
                valueTag.putString("v", s);
            } else if (value instanceof Integer i) {
                valueTag.putByte("t", VAL_INT);
                valueTag.putInt("v", i);
            } else if (value instanceof Float f) {
                valueTag.putByte("t", VAL_FLOAT);
                valueTag.putFloat("v", f);
            } else if (value instanceof Boolean b) {
                valueTag.putByte("t", VAL_BOOL);
                valueTag.putBoolean("v", b);
            } else if (value instanceof int[] ints) {
                valueTag.putByte("t", VAL_INT_ARRAY);
                valueTag.putIntArray("v", ints);
            } else if (value instanceof float[] floats) {
                valueTag.putByte("t", VAL_FLOAT_ARRAY);
                valueTag.putIntArray("v", FloatPacking.pack(floats));
            } else if (value instanceof String[] strings) {
                valueTag.putByte("t", VAL_STRING_ARRAY);
                ListTag list = new ListTag();
                for (String s : strings) {
                    list.add(StringTag.valueOf(s));
                }
                valueTag.put("v", list);
            } else {
                throw new IllegalArgumentException("unsupported IR option type for key '" + entry.getKey() + "': "
                        + (value == null ? "null" : value.getClass().getName()));
            }
            tag.put(entry.getKey(), valueTag);
        }
        return tag;
    }

    private static Map<String, Object> readValueMap(CompoundTag tag) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (String key : tag.getAllKeys()) {
            CompoundTag valueTag = tag.getCompound(key);
            byte type = valueTag.getByte("t");
            Object value =
                    switch (type) {
                        case VAL_STRING -> valueTag.getString("v");
                        case VAL_INT -> valueTag.getInt("v");
                        case VAL_FLOAT -> valueTag.getFloat("v");
                        case VAL_BOOL -> valueTag.getBoolean("v");
                        case VAL_INT_ARRAY -> valueTag.getIntArray("v");
                        case VAL_FLOAT_ARRAY -> FloatPacking.unpack(valueTag.getIntArray("v"));
                        case VAL_STRING_ARRAY -> {
                            ListTag list = valueTag.getList("v", Tag.TAG_STRING);
                            String[] strings = new String[list.size()];
                            for (int i = 0; i < strings.length; i++) {
                                strings[i] = list.getString(i);
                            }
                            yield strings;
                        }
                        default ->
                            throw new IllegalArgumentException(
                                    "unknown IR option type code " + type + " for key '" + key + "'");
                    };
            values.put(key, value);
        }
        return values;
    }

    /**
     * The width a variable tag records: what a type this side cannot resolve is laid out with.
     *
     * <p>Explicit when it is zero, counted from the {@code defaultN} keys otherwise. Counting alone cannot tell a
     * scalar from a reference (both have one {@code default} key), and standing a reference in at width 1 pushes every
     * later variable onto the wrong slot: the document would not lose one value, it would read all the others as each
     * other's.
     */
    private static int recordedWidth(CompoundTag varTag) {
        if (varTag.contains("width")) {
            return varTag.getInt("width");
        }
        int width = 1;
        while (varTag.contains("default" + width)) {
            width++;
        }
        return width;
    }

    /**
     * A baked variable's type, resolved from its id rather than looked up in a registry: the width and the lane are
     * derived from the TypeHandle the id names, and a type this side cannot resolve keeps the recorded width, so the
     * parameter block stays laid out as the graph was compiled against. Degrading to Float would shift every later
     * variable's slot.
     */
    private static VarType readType(CompoundTag varTag) {
        if (!varTag.contains("typeId", Tag.TAG_STRING)) {
            throw new IllegalArgumentException("IR variable '" + varTag.getString("name") + "' has no typeId");
        }
        return EsVarTypes.recorded(varTag.getString("typeId"), recordedWidth(varTag));
    }
}
