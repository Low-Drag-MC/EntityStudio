package com.lowdragmc.entitystudio.core.animgraph;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import org.junit.jupiter.api.Test;

/**
 * The parameter block's two index spaces.
 *
 * <p>Variables and slots stopped being the same number the moment a vector could occupy three of
 * them. Every assertion here is about that gap: a wide variable pushes the ones after it along, and
 * the two spaces must never be read for each other.
 */
class ParameterTableTest {

    private static ParameterTable table(Object... nameThenType) {
        int n = nameThenType.length / 2;
        String[] names = new String[n];
        VarType[] types = new VarType[n];
        int slots = 0;
        for (int i = 0; i < n; i++) {
            names[i] = (String) nameThenType[i * 2];
            types[i] = (VarType) nameThenType[i * 2 + 1];
            slots += types[i].width();
        }
        // defaults are per SLOT, not per variable — the distinction this whole class is about
        return new ParameterTable(names, types, new float[slots]);
    }

    @Test
    void scalarsOccupyOneSlotEach() {
        ParameterTable params = table("a", VarType.FLOAT, "b", VarType.BOOL, "c", VarType.INT);
        assertEquals(3, params.variableCount());
        assertEquals(3, params.slotCount());
        assertEquals(0, params.slotOf("a"));
        assertEquals(1, params.slotOf("b"));
        assertEquals(2, params.slotOf("c"));
    }

    /**
     * A vector's components each carry their own default.
     *
     * <p>Spreading one number across all three — what this used to do — turns a default facing of
     * {@code (0, 0, 1)} into {@code (1, 1, 1)}: not a rounding error, a different direction.
     */
    @Test
    void eachComponentOfAVectorHasItsOwnDefault() {
        ParameterTable params = new ParameterTable(
                new String[] {"speed", "facing"},
                new VarType[] {VarType.FLOAT, VarType.VECTOR},
                new float[] {2f, 0f, 0f, 1f});

        assertEquals(2f, params.defaultValue(0));
        assertEquals(0f, params.defaultValue(1, 0));
        assertEquals(0f, params.defaultValue(1, 1));
        assertEquals(1f, params.defaultValue(1, 2));
        assertEquals(1f, params.slotDefault(3));
    }

    /** Passing the older per-variable array has to fail loudly, not shift defaults onto neighbours. */
    @Test
    void aPerVariableDefaultArrayIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new ParameterTable(
                        new String[] {"speed", "facing"},
                        new VarType[] {VarType.FLOAT, VarType.VECTOR},
                        new float[] {2f, 1f}));
    }

    @Test
    void aVectorOccupiesThreeConsecutiveSlots() {
        ParameterTable params = table("v", VarType.VECTOR);
        assertEquals(1, params.variableCount());
        assertEquals(3, params.slotCount());
        assertEquals(3, params.width(0));
        assertEquals(0, params.slotOf("v"));
    }

    /** The bug this whole rename exists to prevent: everything after a vector shifts along. */
    @Test
    void aVectorPushesLaterVariablesAlong() {
        ParameterTable params = table(
                "speed", VarType.FLOAT,
                "velocity", VarType.VECTOR,
                "grounded", VarType.BOOL);

        assertEquals(3, params.variableCount());
        assertEquals(5, params.slotCount()); // 1 + 3 + 1

        assertEquals(0, params.slotOf("speed"));
        assertEquals(1, params.slotOf("velocity"));
        assertEquals(4, params.slotOf("grounded"));

        // and the variable index of the last one is 2, which is NOT its slot
        assertEquals(2, params.slotOf(2) - 2);
        assertNotEquals(2, params.slotOf("grounded"));
    }

    @Test
    void slotOfByVariableIndexAgreesWithSlotOfByName() {
        ParameterTable params = table("a", VarType.VECTOR, "b", VarType.FLOAT, "c", VarType.VECTOR);
        for (int v = 0; v < params.variableCount(); v++) {
            assertEquals(
                    params.slotOf(v), params.slotOf(params.name(v)), "variable " + v + " (" + params.name(v) + ")");
        }
        assertEquals(7, params.slotCount()); // 3 + 1 + 3
    }

    @Test
    void unknownNamesReportMinusOne() {
        ParameterTable params = table("a", VarType.FLOAT);
        assertEquals(-1, params.slotOf("nope"));
    }

    @Test
    void duplicateNamesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> table("a", VarType.FLOAT, "a", VarType.BOOL));
    }

    @Test
    void widthsComeFromTheType() {
        assertEquals(1, VarType.FLOAT.width());
        assertEquals(1, VarType.INT.width());
        assertEquals(1, VarType.BOOL.width());
        assertEquals(3, VarType.VECTOR.width());
    }
}
