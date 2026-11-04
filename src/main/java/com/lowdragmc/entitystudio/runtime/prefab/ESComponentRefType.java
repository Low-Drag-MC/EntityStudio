package com.lowdragmc.entitystudio.runtime.prefab;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Which kind of component an {@link ESComponentRef} field takes, so the inspector's row refuses another one dropped on
 * it — as a Unity field typed {@code Animator} takes only an Animator. Companion to {@code @Configurable}, as
 * {@link ESAssetRef} is to an {@link AssetRef} field; none takes any component.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface ESComponentRefType {

    Class<? extends ESComponent> value();
}
