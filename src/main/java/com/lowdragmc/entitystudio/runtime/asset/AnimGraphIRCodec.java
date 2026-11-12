package com.lowdragmc.entitystudio.runtime.asset;

import com.lowdragmc.entitystudio.core.animgraph.RootMotionMode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRGraph;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRLayer;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRNode;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRVariable;
import com.lowdragmc.entitystudio.core.animgraph.ir.IRWire;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.io.FloatPacking;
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
 * NBT codec for {@link IRGraph} — the {@code ir} segment of an .es_abp asset
 * (design doc 07 §2/§7). The runtime loads graphs through this segment alone, never
 * through the edit-time graph model. Node/wire order is preserved (it breaks
 * equal-priority transition ties).
 *
 * <p>Option/attr values are wrapped as {@code {t: typeCode, v: value}} compounds so that
 * int[] and float[] (both IntArrayTag on disk) stay distinguishable.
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
            // id, not ordinal: with a registry the ordinal is whatever order mods loaded in
            varTag.putString("typeId", variable.type().id());
            // every component: writing only the first silently dropped a vector's Y and Z on bake
            varTag.putFloat("default", variable.defaultValue());
            for (int c = 1; c < variable.type().width(); c++) {
                varTag.putFloat("default" + c, variable.defaultValue(c));
            }
            // A zero-width type has no defaults, and its width is otherwise unrecoverable: the
            // number of "defaultN" keys says 1 for a scalar AND for a reference. Written only for
            // width 0, so every existing blueprint keeps a byte-identical ir segment.
            if (variable.type().width() == 0) {
                varTag.putInt("width", 0);
            }
            // The asset an author picked for a reference variable. Written only when there is one,
            // so a blueprint with no asset variables still bakes to a byte-identical ir segment.
            if (variable.referenceDefault() != null) {
                varTag.putString("ref", variable.referenceDefault());
            }
            variables.add(varTag);
        }
        tag.put("variables", variables);

        // Animation layer signatures. Written only when there are any, so every blueprint that
        // declares none keeps a byte-identical ir segment — which is what the runtime's "has this
        // asset been re-saved?" identity check compares.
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
            layers.add(new IRLayer(layerTag.getString("name"), inputs));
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
                // absent on graphs written before root motion existed — those get the default
                RootMotionMode.parse(tag.getString("rootMotionMode")),
                layers);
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
     * Resolves a baked variable's type.
     *
     * <p>Assets baked before types were a registry stored an ordinal into the old enum. That
     * ordering is now whatever sequence mods happened to register in, so the ordinal is read only
     * as a legacy fallback and only for the four built-ins it could ever have named.
     */
    /**
     * The width a variable tag records, for a type nothing registered.
     *
     * <p>Explicit when it is zero, counted from the {@code defaultN} keys otherwise. Counting alone
     * cannot tell a scalar from a reference — both have exactly one {@code default} key — and
     * standing a reference in at width 1 pushes every variable declared after it onto the wrong
     * slot, so the document would not lose one value, it would read all the others as each other's.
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

    private static VarType readType(CompoundTag varTag) {
        if (varTag.contains("typeId")) {
            String id = varTag.getString("typeId");
            if (id.equals("movement")) {
                // the mover type used to be registered under a name of ours; it is derived from
                // MovementView now, and an asset baked before that still says the old spelling
                return com.lowdragmc.entitystudio.runtime.animation.EsVarTypes.MOVEMENT;
            }
            // ⚠️ Resolved, not looked up in a registry. Nothing registers a type any more — the
            // width and the lane are derived from the TypeHandle the id names, and a type this side
            // cannot resolve keeps the recorded width so the parameter block stays laid out the way
            // the graph was compiled against. Degrading to Float would shift every variable after
            // it onto the wrong slot.
            return com.lowdragmc.entitystudio.runtime.animation.EsVarTypes.recorded(id, recordedWidth(varTag));
        }
        return switch (varTag.getByte("type")) {
            case 1 -> VarType.INT;
            case 2 -> VarType.BOOL;
            case 3 -> VarType.VECTOR;
            default -> VarType.FLOAT;
        };
    }
}
