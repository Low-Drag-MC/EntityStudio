package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigMemory;
import com.lowdragmc.entitystudio.core.rigvm.RigOp;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitFactory;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import java.util.function.Function;

/**
 * Arrays of anything: how long, the element at an index, set one, add, insert, remove, find, and the arrays made of
 * two. Each is a family of nodes, one for each type an array can be of ({@link RigUnitFactory}), written here by hand
 * because what such a node does depends on the lane its elements live in and a method has the types its parameters
 * have.
 *
 * <p>An array is a value. A node that changes one (set an element, add one, empty it) is handed a copy of the array
 * wired to it, changes that, and gives it out of the same pin: the array that was wired in is as it was, for whatever
 * else reads it. To keep the change, wire what comes out to where it is to be kept: a variable's setter.
 *
 * <p>An index below zero counts from the end, -1 the last. An index that is no element is no error: the node does
 * nothing, or gives the type's nothing. No array grows past {@link RigArray#MAX_SIZE}.
 *
 * @implNote Unreal's {@code FRigVMDispatch_Array*}, all nineteen (For Each and Make Array are the graph's own nodes).
 *     There a node changes the very array wired to it, a variable's included; here it changes its own copy, so that
 *     no reader of a wire finds its value changed under it. Unreal's union, difference and intersection go by a
 *     hash of each element, and so leave each value once; these compare the values and do the same.
 */
public final class RigArrayUnits {

    private RigArrayUnits() {}

    private static final String CATEGORY = "Array";

    /** The pin names. */
    public static final String ARRAY = "array";

    public static final String INDEX = "index";
    public static final String ELEMENT = "element";
    public static final String RESULT = "result";
    public static final String NUMBER = "num";
    public static final String OTHER = "other";
    public static final String SUCCESS = "success";

    public static final String NUM = "array.num";
    public static final String GET = "array.get";
    public static final String SET = "array.set";
    public static final String ADD = "array.add";
    public static final String RESET = "array.reset";
    public static final String SET_NUM = "array.set_num";
    public static final String IS_EMPTY = "array.is_empty";
    public static final String INIT = "array.init";
    public static final String INSERT = "array.insert";
    public static final String REMOVE = "array.remove";
    public static final String REVERSE = "array.reverse";
    public static final String FIND = "array.find";
    public static final String APPEND = "array.append";
    public static final String CLONE = "array.clone";
    public static final String UNION = "array.union";
    public static final String DIFFERENCE = "array.difference";
    public static final String INTERSECTION = "array.intersection";

    public static void register() {
        family(NUM, "Num", "How many elements an array has.", element -> RigUnitInfo.builder(NUM)
                .pure()
                .in(ARRAY, RigType.arrayOf(element))
                .out(RESULT, RigType.INT)
                .op((m, a, c) -> m.i[a[1]] = ((RigArray) m.o[a[0]]).size()));
        family(
                GET,
                "At",
                "The element of an array at an index. An index below zero counts from the end, -1 the last; one"
                        + " that is no element gives the type's nothing.",
                element -> RigUnitInfo.builder(GET)
                        .pure()
                        .in(ARRAY, RigType.arrayOf(element))
                        .in(INDEX, RigType.INT)
                        .out(ELEMENT, element)
                        .op(get(element)));
        family(
                SET,
                "Set At",
                "Sets the element of an array at an index. An index below zero counts from the end; one that is no"
                        + " element changes nothing.",
                element -> RigUnitInfo.builder(SET)
                        .inOut(ARRAY, RigType.arrayOf(element), "")
                        .in(INDEX, RigType.INT)
                        .in(ELEMENT, element)
                        .op(set(element)));
        family(
                ADD,
                "Add",
                "Adds an element to the end of an array, and gives the index it went to: -1 when the array is as"
                        + " long as an array may be.",
                element -> RigUnitInfo.builder(ADD)
                        .inOut(ARRAY, RigType.arrayOf(element), "")
                        .in(ELEMENT, element)
                        .out(INDEX, RigType.INT)
                        .op(add(element)));
        family(RESET, "Reset", "Empties an array.", element -> RigUnitInfo.builder(RESET)
                .inOut(ARRAY, RigType.arrayOf(element), "")
                .op((m, a, c) -> ((RigArray) m.o[a[0]]).clear()));
        family(
                SET_NUM,
                "Set Num",
                "Makes an array a number of elements long: the ones past it go, new ones are the type's nothing."
                        + " A number below zero, or more than an array may hold, changes nothing.",
                element -> RigUnitInfo.builder(SET_NUM)
                        .inOut(ARRAY, RigType.arrayOf(element), "")
                        .in(NUMBER, RigType.INT)
                        .op((m, a, c) -> ((RigArray) m.o[a[0]]).resize(m.i[a[1]])));
        family(IS_EMPTY, "Is Empty", "Whether an array has no elements.", element -> RigUnitInfo.builder(IS_EMPTY)
                .pure()
                .in(ARRAY, RigType.arrayOf(element))
                .out(RESULT, RigType.BOOL)
                .op((m, a, c) -> m.i[a[1]] = ((RigArray) m.o[a[0]]).isEmpty() ? 1 : 0));
        family(
                INIT,
                "Init",
                "Makes an array a number of elements long, every one of them the element given. A number below"
                        + " zero, or more than an array may hold, changes nothing.",
                element -> {
                    Store store = store(element);
                    return RigUnitInfo.builder(INIT)
                            .inOut(ARRAY, RigType.arrayOf(element), "")
                            .in(NUMBER, RigType.INT)
                            .in(ELEMENT, element)
                            .op((m, a, c) -> {
                                RigArray array = (RigArray) m.o[a[0]];
                                if (array.resize(m.i[a[1]])) {
                                    for (int i = 0, n = array.size(); i < n; i++) {
                                        store.at(array, i, m, a[2]);
                                    }
                                }
                            });
                });
        family(
                INSERT,
                "Insert",
                "Puts an element into an array at an index, the ones from there on moving up. An index below zero"
                        + " counts from the end; one past either end is taken to be that end.",
                element -> {
                    Store store = store(element);
                    return RigUnitInfo.builder(INSERT)
                            .inOut(ARRAY, RigType.arrayOf(element), "")
                            .in(INDEX, RigType.INT)
                            .in(ELEMENT, element)
                            .op((m, a, c) -> {
                                RigArray array = (RigArray) m.o[a[0]];
                                int index = m.i[a[1]];
                                int at = Math.max(0, Math.min(array.size(), index < 0 ? array.size() + index : index));
                                if (array.insertDefault(at)) {
                                    store.at(array, at, m, a[2]);
                                }
                            });
                });
        family(
                REMOVE,
                "Remove",
                "Takes the element at an index out of an array, the ones after it moving down. An index below zero"
                        + " counts from the end; one that is no element changes nothing.",
                element -> RigUnitInfo.builder(REMOVE)
                        .inOut(ARRAY, RigType.arrayOf(element), "")
                        .in(INDEX, RigType.INT)
                        .op((m, a, c) -> {
                            RigArray array = (RigArray) m.o[a[0]];
                            int at = array.resolve(m.i[a[1]]);
                            if (at >= 0) {
                                array.removeAt(at);
                            }
                        }));
        family(REVERSE, "Reverse", "Turns an array end for end.", element -> RigUnitInfo.builder(REVERSE)
                .inOut(ARRAY, RigType.arrayOf(element), "")
                .op((m, a, c) -> ((RigArray) m.o[a[0]]).reverse()));
        family(
                FIND,
                "Find",
                "Where in an array the first element is that is the same value as the one given: its index, or -1"
                        + " when there is none.",
                element -> RigUnitInfo.builder(FIND)
                        .pure()
                        .in(ARRAY, RigType.arrayOf(element))
                        .in(ELEMENT, element)
                        .out(INDEX, RigType.INT)
                        .out(SUCCESS, RigType.BOOL)
                        .op(find(element)));
        family(
                APPEND,
                "Append",
                "Adds every element of another array to the end of an array. When the two together would be longer"
                        + " than an array may be, nothing is added.",
                element -> RigUnitInfo.builder(APPEND)
                        .inOut(ARRAY, RigType.arrayOf(element), "")
                        .in(OTHER, RigType.arrayOf(element))
                        .op((m, a, c) -> ((RigArray) m.o[a[0]]).append((RigArray) m.o[a[1]])));
        family(
                CLONE,
                "Clone",
                "A copy of an array. (An array handed on is always a value of its own; this is for a graph that"
                        + " says so in so many words.)",
                element -> RigUnitInfo.builder(CLONE)
                        .pure()
                        .in(ARRAY, RigType.arrayOf(element))
                        .out("clone", RigType.arrayOf(element))
                        .op((m, a, c) -> ((RigArray) m.o[a[1]]).set((RigArray) m.o[a[0]])));
        family(
                UNION,
                "Union",
                "Makes an array every value that is in it or in another, each once: its own first, in the order"
                        + " they were in, then the other's that it did not have.",
                element -> RigUnitInfo.builder(UNION)
                        .inOut(ARRAY, RigType.arrayOf(element), "")
                        .in(OTHER, RigType.arrayOf(element))
                        .op((m, a, c) -> {
                            RigArray array = (RigArray) m.o[a[0]];
                            RigArray other = (RigArray) m.o[a[1]];
                            for (int i = 0; i < array.size(); ) {
                                if (array.find(array, i) < i) {
                                    array.removeAt(i);
                                } else {
                                    i++;
                                }
                            }
                            for (int j = 0, n = other.size(); j < n; j++) {
                                if (array.find(other, j) < 0 && !array.addFrom(other, j)) {
                                    break;
                                }
                            }
                        }));
        family(
                DIFFERENCE,
                "Difference",
                "The values that are in one of two arrays and not in the other, each once: those only the first"
                        + " has, then those only the second has.",
                element -> RigUnitInfo.builder(DIFFERENCE)
                        .pure()
                        .in(ARRAY, RigType.arrayOf(element))
                        .in(OTHER, RigType.arrayOf(element))
                        .out(RESULT, RigType.arrayOf(element))
                        .op((m, a, c) -> {
                            RigArray array = (RigArray) m.o[a[0]];
                            RigArray other = (RigArray) m.o[a[1]];
                            RigArray result = (RigArray) m.o[a[2]];
                            result.clear();
                            only(array, other, result);
                            only(other, array, result);
                        }));
        family(
                INTERSECTION,
                "Intersection",
                "The values that are in both of two arrays, each once, in the order the first has them.",
                element -> RigUnitInfo.builder(INTERSECTION)
                        .pure()
                        .in(ARRAY, RigType.arrayOf(element))
                        .in(OTHER, RigType.arrayOf(element))
                        .out(RESULT, RigType.arrayOf(element))
                        .op((m, a, c) -> {
                            RigArray array = (RigArray) m.o[a[0]];
                            RigArray other = (RigArray) m.o[a[1]];
                            RigArray result = (RigArray) m.o[a[2]];
                            result.clear();
                            for (int i = 0, n = array.size(); i < n; i++) {
                                if (other.find(array, i) >= 0 && result.find(array, i) < 0) {
                                    result.addFrom(array, i);
                                }
                            }
                        }));
    }

    /** Adds to {@code result} the values {@code from} has and {@code without} has not, each once. */
    private static void only(RigArray from, RigArray without, RigArray result) {
        for (int i = 0, n = from.size(); i < n; i++) {
            if (without.find(from, i) < 0 && result.find(from, i) < 0) {
                result.addFrom(from, i);
            }
        }
    }

    private static void family(String id, String name, String doc, Function<RigType<?>, RigUnitInfo.Builder> member) {
        RigUnits.register(RigFamilies.family(id, name, CATEGORY, doc, member));
    }

    /** Writes the element in a register into an array at a place. */
    private interface Store {
        void at(RigArray array, int at, RigMemory m, int register);
    }

    private static Store store(RigType<?> element) {
        return switch (element.lane()) {
            case FLOAT -> (array, at, m, register) -> array.setFloat(at, m.f[register]);
            case INT -> (array, at, m, register) -> array.setInt(at, m.i[register]);
            case OBJECT -> (array, at, m, register) -> array.set(at, m.o[register]);
        };
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RigOp get(RigType<?> element) {
        return switch (element.lane()) {
            case FLOAT ->
                (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[0]];
                    int at = array.resolve(m.i[a[1]]);
                    m.f[a[2]] = at < 0 ? 0f : array.getFloat(at);
                };
            case INT ->
                (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[0]];
                    int at = array.resolve(m.i[a[1]]);
                    m.i[a[2]] = at < 0 ? 0 : array.getInt(at);
                };
            case OBJECT -> {
                if (element.isImmutable()) {
                    Object nothing = element.create();
                    yield (m, a, c) -> {
                        RigArray array = (RigArray) m.o[a[0]];
                        int at = array.resolve(m.i[a[1]]);
                        m.o[a[2]] = at < 0 ? nothing : array.get(at);
                    };
                }
                RigType raw = element;
                Object nothing = element.create();
                yield (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[0]];
                    int at = array.resolve(m.i[a[1]]);
                    raw.copy(m.o[a[2]], at < 0 ? nothing : array.get(at));
                };
            }
        };
    }

    private static RigOp set(RigType<?> element) {
        return switch (element.lane()) {
            case FLOAT ->
                (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[0]];
                    int at = array.resolve(m.i[a[1]]);
                    if (at >= 0) {
                        array.setFloat(at, m.f[a[2]]);
                    }
                };
            case INT ->
                (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[0]];
                    int at = array.resolve(m.i[a[1]]);
                    if (at >= 0) {
                        array.setInt(at, m.i[a[2]]);
                    }
                };
            case OBJECT ->
                (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[0]];
                    int at = array.resolve(m.i[a[1]]);
                    if (at >= 0) {
                        array.set(at, m.o[a[2]]);
                    }
                };
        };
    }

    private static RigOp add(RigType<?> element) {
        return switch (element.lane()) {
            case FLOAT ->
                (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[0]];
                    m.i[a[2]] = array.addFloat(m.f[a[1]]) ? array.size() - 1 : -1;
                };
            case INT ->
                (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[0]];
                    m.i[a[2]] = array.addInt(m.i[a[1]]) ? array.size() - 1 : -1;
                };
            case OBJECT ->
                (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[0]];
                    m.i[a[2]] = array.add(m.o[a[1]]) ? array.size() - 1 : -1;
                };
        };
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RigOp find(RigType<?> element) {
        return switch (element.lane()) {
            case FLOAT ->
                (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[0]];
                    float value = m.f[a[1]];
                    int found = -1;
                    for (int i = 0, n = array.size(); i < n && found < 0; i++) {
                        found = array.getFloat(i) == value ? i : -1;
                    }
                    m.i[a[2]] = found;
                    m.i[a[3]] = found >= 0 ? 1 : 0;
                };
            case INT ->
                (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[0]];
                    int value = m.i[a[1]];
                    int found = -1;
                    for (int i = 0, n = array.size(); i < n && found < 0; i++) {
                        found = array.getInt(i) == value ? i : -1;
                    }
                    m.i[a[2]] = found;
                    m.i[a[3]] = found >= 0 ? 1 : 0;
                };
            case OBJECT -> {
                RigType raw = element;
                yield (m, a, c) -> {
                    RigArray array = (RigArray) m.o[a[0]];
                    Object value = m.o[a[1]];
                    int found = -1;
                    for (int i = 0, n = array.size(); i < n && found < 0; i++) {
                        found = raw.same(array.get(i), value) ? i : -1;
                    }
                    m.i[a[2]] = found;
                    m.i[a[3]] = found >= 0 ? 1 : 0;
                };
            }
        };
    }
}
