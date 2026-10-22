package com.lowdragmc.entitystudio.core.statetree;

import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.function.Function;

/**
 * <b>A property function: a value worked out as it is read</b> — Unreal's {@code FStateTreePropertyFunctionBase}
 * ({@code StateTreePropertyFunctionBase.h}): a node bound in place of where a property is bound from, run just before the
 * bindings of the node owning that property are copied — every time they are — and its Output then copied in. The other
 * properties of its data are its inputs: set in the editor, or bound like any node's, to another function too.
 *
 * <p>Its data has one {@link StateTreeProperty.Usage#OUTPUT} property ({@link #singleOutput}): what the editor offers it for,
 * and hides. Its data is made from the tree's defaults for each run of it, and gone after.
 */
public abstract class StateTreePropertyFunctionBase extends StateTreeNodeBase {

    /** Unreal's {@code Node.Function} icon. */
    public static final String ICON_FUNCTION = "es:function";

    /** The colour of a type's pins, or null for none — what the game puts in ({@link #setTypeColors}). */
    private static volatile Function<Class<?>, Integer> typeColors = type -> null;

    /** Unreal's {@code Execute}: works its Output out of its inputs, which were copied in just before. */
    public void execute(StateTreeExecutionContext context) {
    }

    @Override
    public String getIconName() {
        return ICON_FUNCTION;
    }

    /** Unreal's: the colour of its Output's pin type; a node's colour when it has none, or no single Output. */
    @Override
    public int getIconColor() {
        Field output = singleOutput(getInstanceDataType());
        Integer color = output == null ? null : typeColors.apply(output.getType());
        return color != null ? color : super.getIconColor();
    }

    /** Where {@link #getIconColor} finds a type's pin colour — the game's types, put in with the built-in nodes. */
    public static void setTypeColors(Function<Class<?>, Integer> lookup) {
        typeColors = lookup;
    }

    /**
     * Unreal's {@code GetStructSingleOutputProperty} ({@code StateTreePropertyBindings.cpp:70-87}): the one Output field of
     * {@code type}, or null when it has none or more than one.
     */
    @Nullable
    public static Field singleOutput(@Nullable Class<?> type) {
        if (type == null) {
            return null;
        }
        Field output = null;
        for (Field field : StateTreeStructs.fields(type)) {
            StateTreeProperty meta = field.getAnnotation(StateTreeProperty.class);
            if (meta != null && meta.value() == StateTreeProperty.Usage.OUTPUT) {
                if (output != null) {
                    return null;
                }
                output = field;
            }
        }
        return output;
    }
}
