package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.rigvm.RigArray;
import com.lowdragmc.entitystudio.core.rigvm.RigOp;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitFactory;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import java.util.List;
import java.util.function.Function;

/**
 * Arrays of anything: how long, the element at an index, set one, add one, empty it. Each is a family of nodes, one
 * for each type an array can be of ({@link RigUnitFactory}), written here by hand because what such a node does
 * depends on the lane its elements live in and a method has the types its parameters have.
 *
 * <p>An array is a value. A node that changes one (set an element, add one, empty it) is handed a copy of the array
 * wired to it, changes that, and gives it out of the same pin: the array that was wired in is as it was, for whatever
 * else reads it. To keep the change, wire what comes out to where it is to be kept: a variable's setter.
 *
 * @implNote Unreal's {@code FRigVMDispatch_Array*}. There a node changes the very array wired to it, a variable's
 *     included; here it changes its own copy, so that no reader of a wire finds its value changed under it.
 */
public final class RigArrayUnits {

    private RigArrayUnits() {}

    private static final String CATEGORY = "Array";

    /** The pin names. */
    public static final String ARRAY = "array";

    public static final String INDEX = "index";
    public static final String ELEMENT = "element";
    public static final String RESULT = "result";

    public static final String NUM = "array.num";
    public static final String GET = "array.get";
    public static final String SET = "array.set";
    public static final String ADD = "array.add";
    public static final String RESET = "array.reset";

    public static void register() {
        RigUnits.register(family(NUM, "Num", "How many elements an array has.", element -> RigUnitInfo.builder(NUM)
                .pure()
                .in(ARRAY, RigType.arrayOf(element))
                .out(RESULT, RigType.INT)
                .op((m, a, c) -> m.i[a[1]] = ((RigArray) m.o[a[0]]).size())));
        RigUnits.register(family(
                GET,
                "At",
                "The element of an array at an index. An index below zero counts from the end, -1 the last; one"
                        + " that is no element gives the type's nothing.",
                element -> RigUnitInfo.builder(GET)
                        .pure()
                        .in(ARRAY, RigType.arrayOf(element))
                        .in(INDEX, RigType.INT)
                        .out(ELEMENT, element)
                        .op(get(element))));
        RigUnits.register(family(
                SET,
                "Set At",
                "Sets the element of an array at an index. An index below zero counts from the end; one that is no"
                        + " element changes nothing.",
                element -> RigUnitInfo.builder(SET)
                        .inOut(ARRAY, RigType.arrayOf(element), "")
                        .in(INDEX, RigType.INT)
                        .in(ELEMENT, element)
                        .op(set(element))));
        RigUnits.register(family(
                ADD,
                "Add",
                "Adds an element to the end of an array, and gives the index it went to: -1 when the array is as"
                        + " long as an array may be.",
                element -> RigUnitInfo.builder(ADD)
                        .inOut(ARRAY, RigType.arrayOf(element), "")
                        .in(ELEMENT, element)
                        .out(INDEX, RigType.INT)
                        .op(add(element))));
        RigUnits.register(family(RESET, "Reset", "Empties an array.", element -> RigUnitInfo.builder(RESET)
                .inOut(ARRAY, RigType.arrayOf(element), "")
                .op((m, a, c) -> ((RigArray) m.o[a[0]]).clear())));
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

    private static RigUnitFactory family(
            String id, String name, String doc, Function<RigType<?>, RigUnitInfo.Builder> member) {
        return new RigUnitFactory() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public String category() {
                return CATEGORY;
            }

            @Override
            public String doc() {
                return doc;
            }

            @Override
            public int typeParameters() {
                return 1;
            }

            @Override
            public RigUnitInfo instantiate(List<RigType<?>> types) {
                return member.apply(types.get(0))
                        .name(name)
                        .category(CATEGORY)
                        .doc(doc)
                        .build();
            }
        };
    }
}
