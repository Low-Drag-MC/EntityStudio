package com.lowdragmc.entitystudio.core.rigvm;

/**
 * The nodes of one class: written by the build beside every class with a {@link RigUnit} method, as
 * {@code <Owner>_RigUnits}, and loaded by {@link RigUnits#register}.
 */
public interface RigUnitTable {

    /** What a table's class is called after its owner's: the build's {@code RigUnitProcessor} writes the same. */
    String SUFFIX = "_RigUnits";

    /** Describes each node to the sink. */
    void declare(Sink sink);

    /** The binary name of the table the build writes for a class. */
    static String nameFor(Class<?> owner) {
        return owner.getName().replace('$', '_') + SUFFIX;
    }

    /** What a table declares its nodes to. */
    interface Sink {

        /** Starts a node; {@link Unit#end} registers it. */
        Unit unit(String id);
    }

    /** One node being declared. */
    interface Unit {

        Unit name(String name);

        Unit category(String category);

        Unit keywords(String keywords);

        Unit doc(String doc);

        Unit pure();

        Unit varying();

        Unit deprecated();

        Unit context(Class<?> contextClass);

        /**
         * An input, of the type whose values are of {@code valueClass}.
         *
         * @param elementOf for an array, the class of its elements; null for anything else
         */
        Unit in(String pin, Class<?> valueClass, Class<?> elementOf, String defaultText, boolean constant, String doc);

        /** Of the input just declared: the set its text names one of ({@link RigUnit.Pin#choices}). */
        Unit choices(String set);

        Unit out(String pin, Class<?> valueClass, Class<?> elementOf, String doc);

        /**
         * The output a method's return value is. Refused for a type whose values a register owns: a method that
         * returned one would be making a new object every time it ran.
         */
        Unit result(String pin, Class<?> valueClass, String doc);

        Unit inOut(String pin, Class<?> valueClass, Class<?> elementOf, String doc);

        Unit state(String pin, java.util.function.Supplier<?> factory);

        Unit op(RigOp op);

        void end();
    }
}
