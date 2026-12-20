package com.lowdragmc.entitystudio.core.collision;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * On a {@link ProfileName} field that may hold no profile — an empty one, which means "ask by something else" — so the
 * editor offers None among the profiles. Elsewhere an empty profile is a mistake and is not offered.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface OptionalProfile {}
