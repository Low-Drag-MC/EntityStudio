package com.lowdragmc.entitystudio.core.script;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * <b>A value a script takes apart, and makes</b> — Unreal's {@code USTRUCT(BlueprintType)}. Its
 * {@link ScriptProperty} values are the outputs of one {@code Break} node ({@code K2Node_BreakStruct}), rather than a
 * {@code Get} node each; a record every one of whose components is a {@link ScriptProperty} gets a {@code Make}
 * function as well, its canonical constructor ({@code K2Node_MakeStruct}), each component a pin — a
 * {@link ScriptPin} on a component describes it.
 *
 * <p>A value that has something to say besides its components says it with {@link ScriptProperty} on a method: an
 * adapter to a type a pin carries, or a value worked out from the others.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ScriptStruct {
}
