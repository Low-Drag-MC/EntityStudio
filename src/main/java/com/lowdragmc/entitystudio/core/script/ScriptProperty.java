package com.lowdragmc.entitystudio.core.script;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * <b>A field a script can read, and write unless {@link #readOnly}</b> — Unreal's
 * {@code UPROPERTY(BlueprintReadOnly / BlueprintReadWrite)} ({@code ObjectMacros.h:1175-1185}). The menu
 * gets a {@code Get} entry and, when it is writable, a {@code Set} one.
 *
 * <p>⚠️ <b>A write goes through {@link #setter} when there is one</b>, and on a class with behaviour behind
 * its fields there should be: a setter that ends overlaps, bumps a version or marks state dirty is skipped
 * entirely by a raw field write. Unreal routes the same way ({@code BlueprintSetter},
 * {@code K2Node_VariableSet.cpp:501-546}). A field written directly on a component marks the component's
 * state dirty afterwards, which is what Unreal's compiler inserts for a replicated property
 * ({@code VariableSetHandler.cpp:235-256}) — a spurious one costs nothing.
 *
 * <p>A private field is fine as long as the reads and writes go through {@link #getter} and
 * {@link #setter}; the build refuses one it would have to reach into.
 *
 * <p>On a method that takes nothing and returns something, it is a value read through that method and never
 * written — Unreal's {@code BlueprintGetter} with no field behind it. On a record's component it is the component,
 * read through its accessor.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface ScriptProperty {

    /** The name scripts know it by. Empty is the field's own name. */
    String name() default "";

    /** Its Get and Set nodes' title, in English — {@link ScriptCallable#displayName}. Empty: the name, split into words. */
    String displayName() default "";

    /** Names it was saved under before a rename. */
    String[] formerNames() default {};

    /** Readable only — Unreal's {@code BlueprintReadOnly}. */
    boolean readOnly() default false;

    /** A method that returns it — Unreal's {@code BlueprintGetter}: no parameters, the field's type. */
    String getter() default "";

    /** A method that sets it — Unreal's {@code BlueprintSetter}: one parameter of the field's type. */
    String setter() default "";

    /** The node menu's folder, a lang key; empty takes the class's {@link ScriptClass#category}. */
    String category() default "";

    /** More words the menu's search finds it by. */
    String[] keywords() default {};

    /**
     * What kind of value it is when its Java type does not say — see {@link ScriptPin#kind}. Read off
     * {@code @ConfigColor} and {@code @ESAssetRef} when neither is set here.
     */
    String kind() default "";

    /** Its Get is safe off the game thread while the world holds still — see {@link ScriptCallable#threadSafe}. */
    boolean threadSafe() default false;
}
