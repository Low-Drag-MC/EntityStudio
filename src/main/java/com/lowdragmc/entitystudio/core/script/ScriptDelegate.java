package com.lowdragmc.entitystudio.core.script;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * <b>An event of a task a script waits on</b> — Unreal's {@code UPROPERTY(BlueprintAssignable)} on an async proxy:
 * a {@code MulticastDelegate<P>} field of a class a {@link ScriptCallable} function returns. The node that calls that
 * function is a latent one — Unreal's {@code UK2Node_BaseAsyncTask}: it starts the task, goes on by {@code Then}, and
 * has one execution output per such field, which fires each time the delegate is broadcast, with the payload's
 * properties on the node's outputs.
 *
 * <p>The payload is one object per firing, as every event here hands over: a {@link ScriptStruct}, whose properties
 * are the outputs, or {@code Void} for a delegate that says nothing but that it happened. Every delegate of a class
 * hands over the same one — Unreal's node reads the first delegate's signature for all of them
 * ({@code K2Node_BaseAsyncTask.cpp:150-178}).
 *
 * <p>The field's javadoc is the output's description. The rules the build enforces: not static, reachable from beside
 * the class, a {@code MulticastDelegate} of a {@code ScriptStruct} or of {@code Void}, one struct for every delegate of
 * the class, and not named as one of the node's own pins. What spans classes — a subclass's delegates beside its
 * parent's, a payload property named like a delegate — is checked when a node would be placed
 * ({@code ScriptMembers.problemOf}), and a task that breaks it is left out and said.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface ScriptDelegate {

    /** The name its output is saved under; empty is the field's own. */
    String name() default "";
}
