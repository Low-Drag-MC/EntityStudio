package com.lowdragmc.entitystudio.core.script;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * What a class's script members share. Optional: a class without it still has its annotated members,
 * filed under a folder named after the class.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface ScriptClass {

    /** The node menu's folder for every member that names none of its own, as a lang key. */
    String category() default "";

    /**
     * Binary names this class had before it was moved or renamed, so a graph saved against the old name
     * still finds its members — Unreal's {@code ClassRedirects}.
     */
    String[] formerNames() default {};

    /**
     * Every member of the class is safe off the game thread — Unreal's {@code BlueprintThreadSafe} on a function
     * library's class. See {@link ScriptCallable#threadSafe}.
     */
    boolean threadSafe() default false;
}
