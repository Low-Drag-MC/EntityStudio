package com.lowdragmc.entitystudio.core.statetree;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * What a node's property is for, as far as bindings go — Unreal's {@code Category} metadata on a node's instance data,
 * read by {@code GetUsageFromMetaData}. A field with no annotation is a {@link Usage#PARAMETER}.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface StateTreeProperty {

    Usage value() default Usage.PARAMETER;

    /** An Input that may stay unbound (Unreal's {@code Optional} meta). */
    boolean optional() default false;

    /** A list the editor keeps the length of — Unreal's {@code EditFixedSize}: a copy never resizes it. */
    boolean fixedSize() default false;

    /**
     * Unreal's {@code AllowAnyBinding} meta on an {@link StateTreeAnyEnum}: any enum may be bound to it — without it only the
     * enum it holds (the binding extension's {@code DeterminePropertiesCompatibilityInternal}).
     */
    boolean allowAnyBinding() default false;

    /** Unreal's {@code EStateTreePropertyUsage}. */
    enum Usage {
        /** A value set in the editor, which a binding may replace. */
        PARAMETER,
        /** Must be bound — the compiler says so when it is not (unless optional). */
        INPUT,
        /** Written by the node; a source for others' bindings, and for output bindings. */
        OUTPUT,
        /** Bound to the context object of its class. */
        CONTEXT
    }
}
