package com.lowdragmc.entitystudio.runtime.eventgraph;

import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBinding;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphBuilder;
import com.lowdragmc.entitystudio.core.animgraph.AnimGraphInstance;
import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.entitystudio.core.animgraph.nodes.BindPoseNode;
import com.lowdragmc.entitystudio.core.animgraph.nodes.OutputPoseNode;
import com.lowdragmc.kilagraph.graph.exec.VariableStore;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static com.lowdragmc.entitystudio.core.animgraph.TestGraphs.skeleton3;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The bridge that makes the pose graph's parameter block and KilaGraph's variable store <b>one
 * store seen twice</b> (design doc 39 V5).
 *
 * <p>Every assertion here is about a value surviving a trip it did not use to survive at all: a
 * blackboard node read the store, an ABP variable lived in the block, and the two never met.
 */
class EventGraphVariablesTest {

    private static final VarType MOVER = VarType.reference("test:v5_mover", "Mover", Object.class, 0);

    /** A graph with one of every shape, and nothing in it but a bind pose. */
    private static AnimGraphInstance instance() {
        AnimGraphBuilder builder = new AnimGraphBuilder();
        builder.declareVariable("Speed", VarType.FLOAT);
        builder.declareVariable("Armed", VarType.BOOL);
        builder.declareVariable("Combo", VarType.INT);
        builder.declareVariable("Facing", VarType.VECTOR);
        builder.declareVariable("Mount", MOVER);
        builder.mainRoot(new OutputPoseNode(new BindPoseNode(), builder.nextStateSlot()));
        return AnimGraphBinding.bind(builder.build(), skeleton3(), ref -> null).newInstance();
    }

    private static int slot(AnimGraphInstance instance, String name) {
        return instance.paramIndex(name);
    }

    /**
     * <b>Every shape reaches the store as the Java type a pin of that variable expects.</b>
     *
     * <p>⚠️ The bool is the one that bites. It lives in the float block as 0 or 1, and seeding it
     * as a number would hand a {@code Float} to a node whose pin is {@code BOOL} — a wire that
     * looks right, connects, and carries the wrong class.
     */
    @Test
    void everyShapeReachesTheStoreAsItsOwnType() {
        AnimGraphInstance instance = instance();
        instance.setFloat(slot(instance, "Speed"), 4.25f);
        instance.setBool(slot(instance, "Armed"), true);
        instance.setInt(slot(instance, "Combo"), 3);
        int facing = slot(instance, "Facing");
        instance.setParamRaw(facing, 0.25f);
        instance.setParamRaw(facing + 1, -2f);
        instance.setParamRaw(facing + 2, 1f);
        Object mover = new Object();
        instance.setRef(instance.refIndex("Mount"), mover);

        VariableStore store = new VariableStore();
        EventGraphVariables.seed(instance, store);

        assertEquals(4.25f, store.getFloat("Speed", -1f));
        assertEquals(Boolean.TRUE, store.get("Armed"), "a bool arrives as a Boolean, not a number");
        assertEquals(3, store.getInt("Combo", -1));
        assertEquals(new Vector3f(0.25f, -2f, 1f), store.get("Facing"));
        assertSame(mover, store.get("Mount"), "and the reference lane carries the object itself");
    }

    /**
     * A null in the reference lane seeds as a present-but-null entry, so a {@code Get} of an unset
     * reference reads "nothing" rather than falling through to the declaration's default.
     */
    @Test
    void anUnsetReferenceIsPresentAndNull() {
        AnimGraphInstance instance = instance();
        VariableStore store = new VariableStore();
        EventGraphVariables.seed(instance, store);

        assertFalse(!store.contains("Mount"), "the name is present");
        assertNull(store.get("Mount"), "and its value is nothing, which is a different answer");
    }

    /**
     * <b>{@code refresh} republishes one variable, and only that one.</b>
     *
     * <p>This is the write direction, and the whole of it. ES's {@code Set Variable} writes the
     * parameter block directly, so without this a blackboard node reading the same variable later
     * in the same run would hand on the value from before that statement ran — the Event Graph's
     * own ordering guarantee, silently not holding across the two families of node.
     *
     * <p>⚠️ The second assertion is the one worth having. Republishing everything would also work
     * and would hide a bug: {@code refresh} is called once per {@code Set}, so if it walked the
     * whole table a graph with twenty variables would pay twenty writes per statement.
     */
    @Test
    void refreshRepublishesOneVariableAndOnlyThatOne() {
        AnimGraphInstance instance = instance();
        VariableStore store = new VariableStore();
        EventGraphVariables.seed(instance, store);

        instance.setFloat(slot(instance, "Speed"), 6f);
        instance.setFloat(slot(instance, "Combo"), 9f);
        EventGraphVariables.refresh(instance, store, "Speed");

        assertEquals(6f, store.getFloat("Speed", -1f), "the named variable was republished");
        assertEquals(0, store.getInt("Combo", -1),
                "and nothing else was — the other write is still only in the block");
    }

    /** A name the graph does not declare is ignored rather than added to the store. */
    @Test
    void refreshingAnUnknownNameDoesNothing() {
        AnimGraphInstance instance = instance();
        VariableStore store = new VariableStore();
        EventGraphVariables.refresh(instance, store, "NotAVariable");
        assertFalse(store.contains("NotAVariable"));
    }

    /** Seeding twice writes through the same cells, which is what makes a node's cached one valid. */
    @Test
    void reseedingUpdatesTheCellANodeAlreadyHolds() {
        AnimGraphInstance instance = instance();
        VariableStore store = new VariableStore();
        instance.setFloat(slot(instance, "Speed"), 1f);
        EventGraphVariables.seed(instance, store);
        assertEquals(1f, store.getFloat("Speed", -1f));

        instance.setFloat(slot(instance, "Speed"), 2f);
        EventGraphVariables.seed(instance, store);
        assertEquals(2f, store.getFloat("Speed", -1f));
        assertInstanceOf(Float.class, store.get("Speed"),
                "and it still boxes as the width it was declared with");
    }
}
