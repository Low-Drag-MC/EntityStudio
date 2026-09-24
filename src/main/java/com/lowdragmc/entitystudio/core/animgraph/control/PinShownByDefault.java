package com.lowdragmc.entitystudio.core.animgraph.control;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * <b>A settings field that is a pin until the author says otherwise</b> — Unreal's
 * {@code meta=(PinShownByDefault)}. The same switch as {@link PinHiddenByDefault}, starting on.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface PinShownByDefault {
}
