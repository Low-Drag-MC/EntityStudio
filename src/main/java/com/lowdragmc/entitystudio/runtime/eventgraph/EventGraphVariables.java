package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.kilagraph.graph.exec.VariableStore;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * One store, seen from both sides — doc 39 §4.8 / V5.
 *
 * <p>An ABP variable's value lives in the {@link AnimGraphInstance}: {@code float[] params} by slot and
 * {@code Object[] refs} by index, because {@code ExprProgram} — the pose graph's expression machine — reads that array
 * directly every frame and must not box anything to do it. KilaGraph's own variable machinery reads a name-keyed
 * {@link VariableStore} instead. Two stores, and a node from the wrong family reads the wrong one: unseeded, a
 * variable dragged out of the blackboard (LDLib2's {@code VariableNodeModel}) fell back to the declaration's default
 * and read that same number for ever — running, wired, and silently wrong.
 *
 * <p>So the values are copied into the store before each run, and both families read the same numbers. Once per
 * variable per update, not per read: a graph resolves its cells once and reads through the reference after that
 * ({@code VarCell}).
 *
 * <p>One direction, on purpose: there is no harvest back into the instance. An unconditional one replayed the seeded
 * values over what ES's own {@code Set Variable} had written to the parameter block. A conditional one would have
 * worked but had no producer, because nothing writes the store: the blackboard's drag makes a getter
 * ({@code createVariableSetterItem} is what a graph supplies to get a writer, and this one does not), KilaGraph's
 * {@code SetVar} is not an Event Graph node ({@code EsEventGraph.getSupportNodes}), and a subgraph's output variable
 * lands in that subgraph's own child store. The write direction is {@link #refresh}, which has a real producer: ES's
 * {@code Set Variable} republishes into the store, so a blackboard node reading the same variable later in the same
 * run sees it.
 *
 * <p>Cost: nothing per value for the shapes that matter. {@code putFloat} / {@code putInt} reach {@code VarCell}'s
 * numeric lane, which exists so a number never becomes a wrapper; a bool boxes to {@code Boolean.TRUE} /
 * {@code FALSE}, constants. Only a vector allocates, because the store is name-keyed rather than component-keyed — a
 * graph has a handful, written once an update.
 */
public final class EventGraphVariables {

    private EventGraphVariables() {}

    /** Instance → store, before the graph runs. */
    public static void seed(AnimGraphInstance instance, VariableStore store) {
        ParameterTable params = instance.binding().graph().params();
        for (int v = 0; v < params.variableCount(); v++) {
            seedOne(instance, store, params, v);
        }
    }

    private static void seedOne(AnimGraphInstance instance, VariableStore store, ParameterTable params, int v) {
        String name = params.name(v);
        VarType type = params.type(v);
        if (type.isReference()) {
            int ref = instance.refIndex(name);
            if (ref >= 0) {
                store.put(name, instance.getRef(ref));
            }
            return;
        }
        int slot = params.slotOf(v);
        if (type.equals(VarType.BOOL)) {
            // boxes to a constant, so this is an allocation only in the way `null` is
            store.put(name, instance.getParam(slot) > 0.5f);
        } else if (type.equals(VarType.INT)) {
            store.putInt(name, (int) instance.getParam(slot));
        } else if (params.width(v) == 1) {
            store.putFloat(name, instance.getParam(slot));
        } else {
            store.put(name, vector(instance, slot, params.width(v)));
        }
    }

    /**
     * Republishes one variable into the store, after something wrote it straight into the instance. Called from
     * {@code EsEventGraph.variableWritten}: a {@code Get} reads the write because it is worked out again for the next
     * statement, and a reader of the other store sees it because it is put there.
     */
    public static void refresh(AnimGraphInstance instance, VariableStore store, String name) {
        ParameterTable params = instance.binding().graph().params();
        int v = params.indexOf(name);
        if (v >= 0) {
            seedOne(instance, store, params, v);
        }
    }

    private static Object vector(AnimGraphInstance instance, int slot, int width) {
        return switch (width) {
            case 2 -> new Vector2f(instance.getParam(slot), instance.getParam(slot + 1));
            case 3 -> new Vector3f(instance.getParam(slot), instance.getParam(slot + 1), instance.getParam(slot + 2));
            case 4 ->
                new Vector4f(
                        instance.getParam(slot),
                        instance.getParam(slot + 1),
                        instance.getParam(slot + 2),
                        instance.getParam(slot + 3));
            // a wider type has no Java shape: its pins are EsTypeHandles.WideValue, which nothing instantiates, so no
            // value could reach a reader through the store. Null, which is also that type's default (defaultFor).
            default -> null;
        };
    }
}
