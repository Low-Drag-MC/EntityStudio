package com.lowdragmc.entitystudio.runtime.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lowdragmc.entitystudio.core.animgraph.ir.VarType;
import com.lowdragmc.lowdraglib2.nodegraphtookit.api.type.TypeHandle;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

/**
 * Which lane a variable lands in, derived rather than registered (design doc 39 §5).
 *
 * <p>These are the assertions that say "any type the Event Graph supports": nothing here registers
 * anything, and the types below were never told about by the animation system.
 */
class EsVarTypesTest {

    private static VarType of(Class<?> type) {
        return EsVarTypes.of(EsVarTypes.handleFor(type));
    }

    @Test
    void theNumericPrimitivesLandInTheFloatBlock() {
        assertEquals(VarType.FLOAT, of(float.class));
        assertEquals(VarType.INT, of(int.class));
        assertEquals(VarType.BOOL, of(boolean.class));
    }

    /**
     * Narrowing on purpose. The float block is what {@code ExprProgram} reads, a float machine; a Double variable in
     * the reference lane would keep every digit and be unusable in a transition rule or a blend weight, the worse
     * surprise because nothing can work around it.
     */
    @Test
    void doubleAndLongNarrowRatherThanBecomingReferences() {
        assertEquals(VarType.FLOAT, of(double.class));
        assertEquals(VarType.INT, of(long.class));
        assertFalse(of(double.class).isReference());
    }

    @Test
    void theVectorWidthsAreDerivedFromTheClass() {
        assertEquals(2, of(Vector2f.class).width());
        assertEquals(VarType.VECTOR, of(Vector3f.class));
        assertEquals(4, of(Vector4f.class).width());
    }

    /**
     * Every vector handle has a default value to seed a constant from. {@code TypeHandleHelpers.fromType} answers a
     * {@code Vector4f} with a different handle from KilaGraph's canonical {@code VEC4} (same class, no colour, no
     * default supplier), and a constant built from it holds null, which the accessor then reads {@code .x} off.
     * {@link EsVarTypes#handleFor} exists to ask the question the other way.
     */
    @Test
    void aVectorHandleCarriesTheDefaultAConstantIsSeededFrom() {
        for (Class<?> vector : new Class<?>[] {Vector2f.class, Vector3f.class, Vector4f.class}) {
            assertNotNull(
                    EsVarTypes.handleFor(vector).getDefaultValue(),
                    vector.getSimpleName() + " resolved to a handle with no default value");
        }
    }

    /**
     * The point of deriving: neither of these was ever registered with the animation system, and both are good
     * variables, one the Event Graph can set and a pose node can read.
     */
    @Test
    void aTypeNobodyToldUsAboutIsAReferenceVariable() {
        VarType text = of(String.class);
        assertTrue(text.isReference(), "a String variable is an object, not a number");
        assertEquals(0, text.width(), "so it takes no slot in the float block");
        assertEquals(String.class, text.valueClass());

        VarType stack = of(ItemStack.class);
        assertTrue(stack.isReference());
        assertNotEquals(text, stack, "and two reference types are still distinct types");
    }

    /**
     * A number may always be ticked "replicate" (design doc 39 §7): numbers travel as {@code AnimContext}'s own tags
     * and never meet a codec, so this arm holds with no registry consulted.
     *
     * <p>The other arm is a GameTest ({@code ReferenceVariableGameTest}), not an omission. It asks
     * {@code AccessorRegistries}, whose {@code init()} cannot run outside a launched game, so in a bare JVM every
     * non-numeric type answers "not replicable" and an {@code assertFalse} here would pass for the wrong reason.
     */
    @Test
    void aNumberMayAlwaysBeReplicated() {
        assertTrue(EsVarTypes.canReplicate(EsVarTypes.handleFor(float.class)));
        assertTrue(EsVarTypes.canReplicate(EsVarTypes.handleFor(boolean.class)));
        assertTrue(EsVarTypes.canReplicate(EsVarTypes.handleFor(int.class)));
        assertTrue(EsVarTypes.canReplicate(EsVarTypes.handleFor(Vector3f.class)));
    }

    /** A four-wide type's last component is W, not whatever character follows Z. */
    @Test
    void theFourthComponentIsCalledW() {
        VarType vec4 = of(Vector4f.class);
        assertEquals("X", vec4.componentName(0));
        assertEquals("W", vec4.componentName(3));
    }

    /**
     * A document naming a type nothing can resolve keeps its recorded width, so every variable declared after it
     * stays on its own slot. This replaced registering a stand-in, which then refused the real type when the mod came
     * back.
     */
    @Test
    void anUnresolvableTypeKeepsTheWidthTheDocumentRecorded() {
        VarType gone = EsVarTypes.recorded("somemod:gone", 4);
        assertEquals(4, gone.width());
        assertEquals("somemod:gone", gone.id());
        assertFalse(gone.isReference());

        VarType goneRef = EsVarTypes.recorded("somemod:goneref", 0);
        assertEquals(0, goneRef.width());
        assertTrue(goneRef.isReference());
    }

    /** The built-in ids are ours, not Java type names, so they are answered before any resolution. */
    @Test
    void theBuiltInIdsRoundTrip() {
        assertEquals(VarType.FLOAT, EsVarTypes.recorded("float", 1));
        assertEquals(VarType.INT, EsVarTypes.recorded("int", 1));
        assertEquals(VarType.BOOL, EsVarTypes.recorded("bool", 1));
        assertEquals(VarType.VECTOR, EsVarTypes.recorded("vector3", 3));
    }

    @Test
    void aDerivedReferenceIsRecoverableFromItsRecordedId() {
        VarType text = of(String.class);
        assertEquals(text, EsVarTypes.recorded(text.id(), 0));

        TypeHandle handle = EsVarTypes.handleOf(text);
        assertEquals(EsVarTypes.handleFor(String.class), handle);
    }
}
