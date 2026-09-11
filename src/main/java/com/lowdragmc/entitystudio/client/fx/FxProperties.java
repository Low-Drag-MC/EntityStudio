package com.lowdragmc.entitystudio.client.fx;

/**
 * <b>How a property of an FX object is named</b> — Photon's own identity scheme, spelled once.
 *
 * <p>Photon identifies an animatable property by its {@code AnimatedPropertyType.path()}: the three
 * local-transform ones are {@code "transform." + name} ({@code TransformPropertyType.path()}) and a
 * config-backed one is {@code "config." + } the runtime slot's dotted key. That path is also
 * Photon's own de-duplication key within a track, so it is what a drive stores and what
 * {@code PhotonFxInstance.drive} looks up — adding a property type to Photon needs nothing here.
 *
 * <p>⚠️ Not {@code name()}: every config-backed property answers {@code "config"} to that, because
 * they are all one registered type parameterized by a slot.
 *
 * <p>⚠️ No Photon types are named in this file on purpose: what carries these strings
 * ({@code FxPropertyDrive}) is sampled and round-tripped by headless tests, and Photon's
 * {@code NumberFunction} cannot even be class-loaded without a Minecraft registry.
 */
public final class FxProperties {

    /** A runtime slot: {@code "config." + } the dotted key the FX timeline's control track uses. */
    public static final String CONFIG_PREFIX = "config.";
    /** The object's own local transform: {@code "transform." + } position / rotation / scale. */
    public static final String TRANSFORM_PREFIX = "transform.";
    /** The object's own local position — Photon's {@code PositionPropertyType}. */
    public static final String POSITION = TRANSFORM_PREFIX + "position";
    /** Its local rotation, as euler <b>degrees</b> — Photon's {@code RotationPropertyType}. */
    public static final String ROTATION = TRANSFORM_PREFIX + "rotation";
    /** Its local scale — Photon's {@code ScalePropertyType}. */
    public static final String SCALE = TRANSFORM_PREFIX + "scale";

    private FxProperties() {
    }

    /** Whether the property is one of the object's own transform components rather than a runtime slot. */
    public static boolean isTransform(String property) {
        return property != null && property.startsWith(TRANSFORM_PREFIX);
    }

    /** The slot path behind a {@code config.} property, or {@code ""} for anything else. */
    public static String slotPath(String property) {
        return property != null && property.startsWith(CONFIG_PREFIX)
                ? property.substring(CONFIG_PREFIX.length()) : "";
    }

    /**
     * The last segment of a property path — {@code "position"}, {@code "friction"} — which is what a
     * narrow row has room for. The full path is the tooltip's business.
     */
    public static String shortName(String property) {
        if (property == null) {
            return "";
        }
        int dot = property.lastIndexOf('.');
        return dot < 0 ? property : property.substring(dot + 1);
    }

    /**
     * What to call the property on a row: the path without the prefix that says which <i>kind</i> it
     * is — {@code "position"}, {@code "physics.friction"}. The kind is visible from the name anyway,
     * and the prefix is the same for half the list.
     */
    public static String propertyLabel(String property) {
        if (property == null) {
            return "";
        }
        if (property.startsWith(CONFIG_PREFIX)) {
            return property.substring(CONFIG_PREFIX.length());
        }
        return property.startsWith(TRANSFORM_PREFIX) ? property.substring(TRANSFORM_PREFIX.length()) : property;
    }
}
