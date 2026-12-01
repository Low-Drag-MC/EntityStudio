package com.lowdragmc.entitystudio.runtime.prefab;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A component field that whatever spawns the prefab may set — Unreal's {@code meta=(ExposeOnSpawn)}.
 *
 * <p>On a component of a prefab's root, it becomes a pin on every node that spawns that prefab (the class's
 * properties, as Unreal's {@code CreatePinsForClass} lists them) and is set on the fresh tree before it is put into
 * play ({@link SpawnParameters}). The pin's default is what the prefab holds, Unreal's CDO.
 *
 * <p>The pin is named as the field's {@code @Configurable} names its Details row. A field that is not one — a
 * value with no Details row, as Unreal's {@code BlueprintReadWrite} without {@code EditAnywhere} — names its pin
 * here.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface ExposeOnSpawn {

    /** The pin's name key, for a field with no {@code @Configurable} to take it from. */
    String name() default "";

    /** The pin's tooltip key, likewise. */
    String tips() default "";
}
