package com.lowdragmc.entitystudio.core.animgraph.control;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A settings field an author may promote to a pin, off until they do — Unreal's
 * {@code meta=(PinHiddenByDefault)} on an anim node property.
 *
 * <p>Unreal's rule is that a property with neither this nor {@link PinShownByDefault} can never be
 * a pin; the tables here follow it, so the annotations sit on exactly the fields Unreal marks. The
 * editor gives a marked field's row a Pin switch ({@code SettingsRows}), and a wired one is read per
 * frame ({@code SettingsPins}).
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface PinHiddenByDefault {}
