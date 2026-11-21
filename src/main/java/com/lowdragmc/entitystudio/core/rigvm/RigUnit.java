package com.lowdragmc.entitystudio.core.rigvm;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a static method as a node of rig graphs. The method is the node: its parameters are the pins, its body is
 * what the node does, and calling it from Java is the same as running the node.
 *
 * <p>The build writes a table beside the class ({@code <Owner>_RigUnits}, by the {@code RigUnitProcessor}) with one
 * entry a method: its name, its pins, its documentation (the method's javadoc, and each parameter's
 * {@code @param}), and a direct call that takes its arguments out of a graph's registers. {@link RigUnits#register}
 * loads the table.
 *
 * <p>What a parameter is:
 *
 * <ul>
 *   <li>plain: an input. Numbers and enums by value; a vector, a transform, an array or any other object is the
 *       graph's own and must not be written to or kept.</li>
 *   <li>{@link Out}: an output. An object the node writes its answer into, which the graph owns and hands in; or,
 *       for a node with more than one number to give, a {@link FloatRef}, {@link IntRef} or {@link BoolRef}; or, for
 *       more than one value of a type whose values are shared (text, a key), a {@link ValueRef}.</li>
 *   <li>{@link InOut}: an object the node changes: an array it adds to. The graph hands it a copy of what is wired
 *       to the pin, and what the node leaves in it is what the pin gives.</li>
 *   <li>{@link State}: what the node remembers from one run to the next. One object for each place the node stands
 *       in a graph, and inside a loop one for each turn of it; made with the class's no-argument constructor. A
 *       {@link #pure} node is worked out once for each block that reads it, which may be more than once a run: so
 *       either what it keeps is something found and kept to save finding it again, or the node moves on each time
 *       it is worked out (it eases, counts, integrates) and says so with {@link #varying}, which has it worked out
 *       once a run.</li>
 *   <li>{@link Context}: what the graph runs in (for a rig, its {@code RigContext}); not a pin.</li>
 * </ul>
 *
 * <p>A method that returns a value has one more output pin, named by {@link #result}. Only a number, a boolean, an
 * enum, or an object whose type shares its values (a string, an element's key): anything a register owns goes out
 * through an {@link Out} parameter, so that no node makes a new object each time it runs.
 *
 * <p>Kept in the class file, and so are the parameter annotations, though nothing reads them when the game runs: an
 * incremental compile hands a class back to the processor as it was compiled, without its source, to have its table
 * written again, and the processor has to find these there.
 *
 * @implNote Unreal's {@code RIGVM_METHOD} on a {@code USTRUCT} whose members are the pins.
 */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface RigUnit {

    /**
     * What graphs name this node by, and what a saved graph holds: lower case words with dots between groups,
     * {@code math.vector.add}. Never changed once a graph has been saved with it.
     */
    String id();

    /** The node's title; the method's name spelled out when empty. */
    String name() default "";

    /** Where the node is listed, groups separated by {@code |}: {@code Math|Vector}. */
    String category() default "";

    /** More words a search for this node may be made by, separated by commas. */
    String keywords() default "";

    /**
     * Whether the node only works something out: no execution pin, run when what it gives is needed. Otherwise the
     * node is a step: it has an execution pin in and out, and runs when the execution reaches it.
     */
    boolean pure() default false;

    /**
     * For a pure node: whether working it out again, with nothing changed in between, would give another answer. It
     * draws a random number; or it moves on what it remembers each time it is worked out: it counts, eases,
     * integrates, keeps the value it was last given.
     *
     * <p>Such a node is worked out <b>once a run</b>, the first time anything reads it, and whatever else reads it
     * in that run has the same answer; when nothing reads it, it is not worked out and does not move on. Inside a
     * loop it is one node a turn, each with its own {@link State}, worked out once in that turn. (Any other pure
     * node is worked out in each block that reads it, which costs nothing to check.)
     *
     * <p>Reading the {@link Context}, or keeping in a {@link State} something found to save finding it again, does
     * not make a node varying: its answer is the same until something else changes. Neither is ever worked out when
     * the graph is compiled, as a pure node given nothing but constants otherwise is.
     */
    boolean varying() default false;

    /** The name of the pin the method's return value comes out of. */
    String result() default "result";

    /** Whether the node is kept only for graphs that already have it, and offered to no new one. */
    boolean deprecated() default false;

    /** An output: see {@link RigUnit}. */
    @Retention(RetentionPolicy.CLASS)
    @Target(ElementType.PARAMETER)
    @interface Out {}

    /** An object changed in place: see {@link RigUnit}. */
    @Retention(RetentionPolicy.CLASS)
    @Target(ElementType.PARAMETER)
    @interface InOut {}

    /** What the node remembers: see {@link RigUnit}. */
    @Retention(RetentionPolicy.CLASS)
    @Target(ElementType.PARAMETER)
    @interface State {}

    /** What the graph runs in: see {@link RigUnit}. */
    @Retention(RetentionPolicy.CLASS)
    @Target(ElementType.PARAMETER)
    @interface Context {}

    /** More about one pin. */
    @Retention(RetentionPolicy.CLASS)
    @Target(ElementType.PARAMETER)
    @interface Pin {

        /** The pin's name where it is not the parameter's. */
        String name() default "";

        /**
         * What an input holds when nothing is wired to it and nothing typed on it, as text: {@code 1.5},
         * {@code true}, {@code 0, 1, 0}, an enum constant's name. Empty for the type's own nothing.
         */
        String value() default "";

        /** Whether an input cannot be wired to, only typed on: a setting of the node rather than a value. */
        boolean constant() default false;

        /** For a {@link RigArray} pin, what it is an array of: {@code float.class}, {@code Vector3f.class}. */
        Class<?> elements() default void.class;

        /**
         * For an input that is text naming one of a set of things (one of the rig's controls, one of its curves,
         * a shape of the shape library): the name of that set, for an editor to offer the names from in place of a
         * box to type in. What sets there are is the host's to say; a name it has no set for is typed as before.
         * Empty for text that is the author's own.
         */
        String choices() default "";
    }
}
