package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ParameterTable;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.kilagraph.graph.exec.VariableStore;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * <b>One store, seen from both sides</b> — design doc 39 §4.8 / V5.
 *
 * <p>An ABP variable's value lives in the {@link AnimGraphInstance}: {@code float[] params} by slot
 * and {@code Object[] refs} by index, because {@code ExprProgram} — the pose graph's expression
 * machine — reads that array directly every frame and must not box anything to do it. KilaGraph's
 * own variable machinery reads a name-keyed {@link VariableStore} instead. Two stores, and a node
 * from the wrong family reads the wrong one.
 *
 * <p>⚠️ <b>What that looked like:</b> dragging a variable out of the blackboard spawned LDLib2's
 * {@code VariableNodeModel}, which missed our values entirely, fell back to the declaration's
 * default and read <b>that same number for ever</b> — running, wired, and silently wrong. The Event
 * Graph refused to create such a node at all rather than ship that, which left the blackboard's own
 * drag doing nothing while the ABP outliner's worked.
 *
 * <p>This copies the values into the store before each run, so both families read the same numbers
 * and the refusal could be lifted. <b>Once per variable per update</b>, not once per read — a graph
 * resolves its cells once and reads through the reference after that ({@code VarCell}).
 *
 * <h2>⚠️ One direction, on purpose</h2>
 * There is no harvest. A first cut had one and it was <b>wrong in a way six existing tests caught
 * at once</b>: ES's own {@code Set Variable} writes the parameter block directly, so copying the
 * store back over it replayed whatever the store had been seeded with — every one of those tests
 * read a fresh 0.
 *
 * <p>A conditional harvest would have worked, and it was deleted for a better reason: <b>nothing
 * writes the store</b>. The blackboard's drag makes a <i>getter</i> ({@code createVariableSetterItem}
 * is what a graph supplies to get a writer, and this one does not); KilaGraph's {@code SetVar} is
 * not an Event Graph node ({@code EsEventGraph.getSupportNodes}); a subgraph's OUTPUT variable lands in that
 * subgraph's own child store. Shipping the other half would have been machinery with no producer —
 * which reads like a feature and is the thing this project keeps having to delete.
 *
 * <p>The write direction is {@link #refresh}, which has a real producer: ES's {@code Set Variable}
 * republishes into the store so a blackboard node reading the same variable <i>later in the same
 * run</i> sees it.
 *
 * <h2>What it costs</h2>
 * Nothing per value, for the shapes that matter. {@code putFloat} / {@code putInt} reach
 * {@code VarCell}'s numeric lane, which exists precisely so a number never becomes a wrapper; a
 * bool boxes to {@code Boolean.TRUE}/{@code FALSE}, which are constants. Only a vector allocates,
 * and only because the store is name-keyed rather than component-keyed — a graph has a handful of
 * those, written once an update.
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
     * Republishes one variable into the store, after something wrote it straight into the instance.
     *
     * <p>Called from {@code EsEventGraph.variableWritten}: a {@code Get} reads the write because it is
     * worked out again for the next statement, and a reader that keeps the value in the other store
     * sees it because it is put there.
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
            // A width nothing here has a Java shape for still has slots, and they are still the
            // graph's — handing the store a null would let a Get read one as "no value".
            default -> null;
        };
    }
}
