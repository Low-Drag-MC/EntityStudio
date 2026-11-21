package com.lowdragmc.entitystudio.core.rigvm.graph;

/**
 * The sorts of node a graph has ({@link RigGraph.Node#kind}), and the names of their pins. A unit's pins are the
 * unit's own; the rest are the graph's own machinery and their pins are listed here.
 *
 * <p>A node that is a step has the execution pins {@link #EXECUTE} in and {@link #THEN} out, unless it says
 * otherwise below.
 */
public final class RigNodeKinds {

    private RigNodeKinds() {}

    /** A node of the node library: {@code ref} is the unit's id, {@code types} what a family is used with. */
    public static final String UNIT = "unit";

    /** Where an event starts: {@code ref} is its name. Only {@link #THEN} out. */
    public static final String EVENT = "event";

    /**
     * Goes one of two ways. In: {@link #CONDITION}. Out: {@link #TRUE} or {@link #FALSE}, and then
     * {@link #COMPLETED}.
     */
    public static final String BRANCH = "branch";

    /** Does several things one after another. Out: {@code "0"}, {@code "1"}… up to {@code count}. */
    public static final String SEQUENCE = "sequence";

    /**
     * Does one thing a number of times. In: {@link #COUNT}. Out: {@link #BODY} each time, with {@link #INDEX} and
     * {@link #RATIO} (how far through, from 0 to 1) to read; then {@link #COMPLETED}.
     */
    public static final String FOR_LOOP = "for_loop";

    /**
     * Does one thing for each element of an array: {@code types} is the element's type. In: {@link #ARRAY}. Out:
     * {@link #BODY} each time, with {@link #ELEMENT}, {@link #INDEX}, {@link #COUNT} and {@link #RATIO} to read;
     * then {@link #COMPLETED}.
     */
    public static final String FOR_EACH = "for_each";

    /** Leaves the loop it is in, for that loop's {@link #COMPLETED}. No execution out. */
    public static final String BREAK = "break";

    /** Goes on to the loop's next turn. No execution out. */
    public static final String CONTINUE = "continue";

    /**
     * One value or another: {@code types} is the type. In: {@link #CONDITION}, {@link #TRUE}, {@link #FALSE}. Out:
     * {@link #RESULT}. Only the side chosen is worked out. No execution pins.
     */
    public static final String IF = "if";

    /**
     * One of several values: {@code types} is the type. In: {@link #INDEX}, and {@code "0"}, {@code "1"}… up to
     * {@code count}. Out: {@link #RESULT}. Only the one chosen is worked out; an index that is none of them gives
     * the first. No execution pins.
     */
    public static final String SELECT = "select";

    /**
     * Goes one of several ways by a whole number. In: {@link #INDEX}. Out: {@code "0"}, {@code "1"}… up to
     * {@code count}, or {@link #DEFAULT} for a number that is none of them; then {@link #COMPLETED}.
     *
     * <p>With an enum for {@code types}, it goes by one of that enum's values instead: {@link #INDEX} is of the
     * enum, and the ways out are named for its constants.
     */
    public static final String SWITCH = "switch";

    /**
     * Does one thing the first time execution reaches it and never again; inside a loop, the first time for each
     * turn. Out: {@link #ONCE} that time; then {@link #COMPLETED}, every time.
     */
    public static final String RUN_ONCE = "run_once";

    /**
     * A timer on the execution wire: counts up to a duration while execution keeps reaching it. In: {@link #RESET}
     * (start again), {@link #SPEED}, {@link #DURATION}, {@link #REPEATS}. Out: {@link #JUST_STARTED} the first time
     * it is reached after starting, {@link #IS_RUNNING} while it runs, {@link #JUST_FINISHED} the time it reaches its
     * duration, one after another when more than one is so, with {@link #TIME} and {@link #RATIO} to read; then
     * {@link #COMPLETED}. Needs a clock to run by: {@code RigClock}.
     */
    public static final String TIMER = "timer";

    /** A variable's value: {@code ref} is its name. Out: {@link #VALUE}. No execution pins. */
    public static final String GET_VARIABLE = "get_variable";

    /** Sets a variable: {@code ref} is its name. In: {@link #VALUE}. */
    public static final String SET_VARIABLE = "set_variable";

    /**
     * An array of the values given: {@code types} is the element's type. In: {@code "0"}, {@code "1"}… up to
     * {@code count}. Out: {@link #ARRAY}. No execution pins.
     */
    public static final String MAKE_ARRAY = "make_array";

    /** Runs another event of the same graph, there and then: {@code ref} is its name. */
    public static final String INVOKE = "invoke";

    /**
     * Calls a function of the graph: {@code ref} is its name, the pins are its parameters. Execution pins unless the
     * function is pure.
     */
    public static final String CALL = "call";

    /** Inside a function: where it starts. Its outputs are the function's inputs. */
    public static final String FUNCTION_ENTRY = "function_entry";

    /** Inside a function: where it ends. Its inputs are the function's outputs. */
    public static final String FUNCTION_RETURN = "function_return";

    // ---- pins

    public static final String ONCE = "once";
    public static final String JUST_STARTED = "just_started";
    public static final String IS_RUNNING = "is_running";
    public static final String JUST_FINISHED = "just_finished";
    public static final String RESET = "reset";
    public static final String SPEED = "speed";
    public static final String DURATION = "duration";
    public static final String REPEATS = "repeats";
    public static final String TIME = "time";
    public static final String EXECUTE = "execute";
    public static final String THEN = "then";
    public static final String TRUE = "true";
    public static final String FALSE = "false";
    public static final String COMPLETED = "completed";
    public static final String BODY = "body";
    public static final String DEFAULT = "default";
    public static final String CONDITION = "condition";
    public static final String COUNT = "count";
    public static final String INDEX = "index";
    public static final String RATIO = "ratio";
    public static final String ARRAY = "array";
    public static final String ELEMENT = "element";
    public static final String RESULT = "result";
    public static final String VALUE = "value";
}
