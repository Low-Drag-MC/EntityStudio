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
 * function as well, its canonical constructor ({@code K2Node_MakeStruct}), each component a pin named and kinded as
 * its property — a {@link ScriptPin} on a component gives the pin a label and a default.
 *
 * <p>⚠️ A record with a component a script cannot see has no Make, where Unreal makes any Blueprint struct and leaves
 * what it does not show at the struct's default: a record has no default to leave it at. Nor does one whose component
 * no wire can be made into (an {@code ArrayList}) or is called {@code returnValue}; its Break stands alone. A static
 * {@link ScriptCallable} called {@code make<Name>} returning the struct is its own Make instead — Unreal's
 * {@code HasNativeMake}, which may name any function; here it is that one, on the struct. Any other script function by
 * that name is refused.
 *
 * <p>A value that has something to say besides its components says it with {@link ScriptProperty} on a method: an
 * adapter to a type a pin carries, or a value worked out from the others.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ScriptStruct {
}
