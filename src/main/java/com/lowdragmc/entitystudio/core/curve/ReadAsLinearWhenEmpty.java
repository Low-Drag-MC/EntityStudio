package com.lowdragmc.entitystudio.core.curve;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * On a {@link RichCurve} field whose reader takes a curve of no keys as its input itself — the Linear preset, 0 to 1. Its row
 * shows and edits such a curve as that Linear (doc 53 §5.9), as a blend's curve is shown as the Linear it plays; what is kept
 * stays empty until the curve is edited.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface ReadAsLinearWhenEmpty {
}
