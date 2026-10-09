package com.lowdragmc.entitystudio.core.statetree;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * <b>A class copied by value</b> — Unreal's {@code USTRUCT}: when a field of this class is copied (instance data made from
 * defaults, a binding), the copy gets its own object, field by field, not the same one. Without it a field holds a reference
 * and copies share it. The class needs a public no-argument constructor.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface StateTreeStruct {
}
