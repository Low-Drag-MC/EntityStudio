package com.lowdragmc.entitystudio.runtime.prefab;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Which library an {@link AssetRef} field points into, so the inspector can offer the right picker.
 *
 * <p>Companion to {@code @Configurable}, not a replacement: that decides the field is authored and persisted, this what
 * the row looks like. LDLib2 hands the {@code Field} to the accessor, which lets a plain annotation carry the kind.
 *
 * <p>The kind goes by its id ({@link ESAssetKinds#MONTAGE_ID} and friends, or an add-on's own), because an annotation
 * can only carry a compile-time constant and the kinds are an open registry. An id nobody registered, or no annotation,
 * still gives a working row (the plain mesh picker), so a wrong one is a usability bug, not a correctness one.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface ESAssetRef {

    String value();
}
