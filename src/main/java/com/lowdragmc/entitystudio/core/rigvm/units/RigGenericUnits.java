package com.lowdragmc.entitystudio.core.rigvm.units;

import com.lowdragmc.entitystudio.core.rigvm.RigOp;
import com.lowdragmc.entitystudio.core.rigvm.RigType;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitFactory;
import com.lowdragmc.entitystudio.core.rigvm.RigUnitInfo;
import com.lowdragmc.entitystudio.core.rigvm.RigUnits;
import java.util.function.Function;

/**
 * The nodes that are the same for a value of any type: whether two are the same, a value held to be handed to
 * several pins, a value as text and text as a value, an enum as its number. Each a family ({@link RigUnitFactory}),
 * a node for each type it is used with.
 *
 * @implNote Unreal's {@code FRigVMDispatch_CoreEquals}, {@code _CoreNotEquals}, {@code _Constant},
 *     {@code _CastEnumToInt}, {@code _CastIntToEnum}, and {@code FRigDispatch_ToString} and {@code _FromString}.
 *     Unreal reports an error for a number that is none of an enum's; here it gives the enum's first, as a pin with
 *     nothing typed on it has.
 */
public final class RigGenericUnits {

    private RigGenericUnits() {}

    public static final String EQUALS = "core.equals";
    public static final String NOT_EQUALS = "core.not_equals";
    public static final String CONSTANT = "core.constant";
    public static final String TO_STRING = "core.to_string";
    public static final String FROM_STRING = "core.from_string";
    public static final String ENUM_TO_INT = "core.enum_to_int";
    public static final String INT_TO_ENUM = "core.int_to_enum";

    public static void register() {
        family(
                EQUALS,
                "Equals",
                "Core",
                "Whether two values are the same. Two numbers when they are the same number to the last digit: for"
                        + " near enough, there is Is Nearly Equal. Two arrays when they have the same elements in"
                        + " the same order.",
                type -> RigUnitInfo.builder(EQUALS)
                        .keywords("==,same,compare")
                        .pure()
                        .in("a", type)
                        .in("b", type)
                        .out("result", RigType.BOOL)
                        .op(same(type, 1)));
        family(NOT_EQUALS, "Not Equals", "Core", "Whether two values are not the same.", type -> RigUnitInfo.builder(
                        NOT_EQUALS)
                .keywords("!=,different,compare")
                .pure()
                .in("a", type)
                .in("b", type)
                .out("result", RigType.BOOL)
                .op(same(type, 0)));
        family(
                CONSTANT,
                "Constant",
                "Core",
                "A value, to be typed once and wired to every pin that is to have it.",
                type -> RigUnitInfo.builder(CONSTANT)
                        .keywords("value,literal")
                        .pure()
                        .in("value", type)
                        .out("result", type)
                        .op(copy(type)));
        family(
                TO_STRING,
                "To String",
                "Core",
                "A value as text, the way it is typed on a pin. Makes a new piece of text each time: for an event"
                        + " that runs once, or for looking at a value, not for every frame.",
                type -> {
                    if (!type.hasText()) {
                        throw new IllegalArgumentException("a " + type + " has no way of being written as text");
                    }
                    return RigUnitInfo.builder(TO_STRING)
                            .keywords("convert,text,format")
                            .pure()
                            .in("value", type)
                            .out("result", RigType.STRING)
                            .op(format(type));
                });
        family(
                FROM_STRING,
                "From String",
                "Core",
                "The value a piece of text is, read the way a pin reads what is typed on it; the type's nothing"
                        + " when the text is no such value.",
                type -> {
                    if (!type.hasText()) {
                        throw new IllegalArgumentException("a " + type + " has no way of being read from text");
                    }
                    return RigUnitInfo.builder(FROM_STRING)
                            .keywords("convert,text,parse")
                            .pure()
                            .in("string", RigType.STRING)
                            .out("result", type)
                            .op(parse(type));
                });
        family(ENUM_TO_INT, "Enum to Int", "Enum", "Which of its enum's values one is, counted from zero.", type -> {
            requireEnum(type);
            return RigUnitInfo.builder(ENUM_TO_INT)
                    .keywords("convert,cast,ordinal")
                    .pure()
                    .in("value", type)
                    .out("result", RigType.INT)
                    .op((m, a, c) -> m.i[a[1]] = m.i[a[0]]);
        });
        family(
                INT_TO_ENUM,
                "Int to Enum",
                "Enum",
                "The value of an enum that a number counts to from zero; the first when the number is none of them.",
                type -> {
                    requireEnum(type);
                    int count = type.constants().length;
                    return RigUnitInfo.builder(INT_TO_ENUM)
                            .keywords("convert,cast")
                            .pure()
                            .in("value", RigType.INT)
                            .out("result", type)
                            .op((m, a, c) -> {
                                int value = m.i[a[0]];
                                m.i[a[1]] = value >= 0 && value < count ? value : 0;
                            });
                });
    }

    private static void requireEnum(RigType<?> type) {
        if (!type.isEnum()) {
            throw new IllegalArgumentException(type + " is not an enum");
        }
    }

    private static void family(
            String id, String name, String category, String doc, Function<RigType<?>, RigUnitInfo.Builder> member) {
        RigUnits.register(RigFamilies.family(id, name, category, doc, member));
    }

    /** {@code i[a2]} is {@code whenSame} when registers {@code a0} and {@code a1} hold the same value, else the other. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RigOp same(RigType<?> type, int whenSame) {
        int otherwise = 1 - whenSame;
        return switch (type.lane()) {
            case FLOAT -> (m, a, c) -> m.i[a[2]] = m.f[a[0]] == m.f[a[1]] ? whenSame : otherwise;
            case INT -> (m, a, c) -> m.i[a[2]] = m.i[a[0]] == m.i[a[1]] ? whenSame : otherwise;
            case OBJECT -> {
                RigType raw = type;
                yield (m, a, c) -> m.i[a[2]] = raw.same(m.o[a[0]], m.o[a[1]]) ? whenSame : otherwise;
            }
        };
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RigOp copy(RigType<?> type) {
        return switch (type.lane()) {
            case FLOAT -> (m, a, c) -> m.f[a[1]] = m.f[a[0]];
            case INT -> (m, a, c) -> m.i[a[1]] = m.i[a[0]];
            case OBJECT -> {
                if (type.isImmutable()) {
                    yield (m, a, c) -> m.o[a[1]] = m.o[a[0]];
                }
                RigType raw = type;
                yield (m, a, c) -> raw.copy(m.o[a[1]], m.o[a[0]]);
            }
        };
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RigOp format(RigType<?> type) {
        RigType raw = type;
        return switch (type.lane()) {
            case FLOAT -> (m, a, c) -> m.o[a[1]] = raw.format(m.f[a[0]]);
            case INT -> {
                if (type == RigType.BOOL) {
                    yield (m, a, c) -> m.o[a[1]] = raw.format(m.i[a[0]] != 0);
                }
                if (type.isEnum()) {
                    Object[] constants = type.constants();
                    yield (m, a, c) -> m.o[a[1]] = raw.format(constants[m.i[a[0]]]);
                }
                yield (m, a, c) -> m.o[a[1]] = raw.format(m.i[a[0]]);
            }
            case OBJECT -> (m, a, c) -> m.o[a[1]] = raw.format(m.o[a[0]]);
        };
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static RigOp parse(RigType<?> type) {
        RigType raw = type;
        return switch (type.lane()) {
            case FLOAT -> (m, a, c) -> m.f[a[1]] = parsed(raw, m.o[a[0]]) instanceof Float value ? value : 0f;
            case INT ->
                (m, a, c) -> {
                    Object value = parsed(raw, m.o[a[0]]);
                    m.i[a[1]] = value instanceof Boolean flag
                            ? (flag ? 1 : 0)
                            : value instanceof Enum<?> constant
                                    ? constant.ordinal()
                                    : value instanceof Integer number ? number : 0;
                };
            case OBJECT -> {
                if (type.isImmutable()) {
                    Object nothing = type.create();
                    yield (m, a, c) -> {
                        Object value = parsed(raw, m.o[a[0]]);
                        m.o[a[1]] = value == null ? nothing : value;
                    };
                }
                Object nothing = type.create();
                yield (m, a, c) -> {
                    Object value = parsed(raw, m.o[a[0]]);
                    raw.copy(m.o[a[1]], value == null ? nothing : value);
                };
            }
        };
    }

    /** What the text is as a value of the type, or null when it is none. */
    private static Object parsed(RigType<?> type, Object text) {
        try {
            return type.parse((String) text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
