package com.lowdragmc.entitystudio.core.state;

import org.joml.Vector3f;

/**
 * The <b>format</b> half of a schema, as opposed to the protocol half.
 *
 * <p>A named, typed bag. {@link ESStateOut}/{@link ESStateIn} are a positional byte stream, which is
 * right for a wire — both ends run the same build, so a field is a bit in a mask and sending its
 * name would be paying to say what the receiver knows. A save is not that: it outlives the build
 * that wrote it. Positional bytes on disk mean <b>one reordered field silently invalidates every
 * saved value of that component</b>, and mean {@code /data get entity} shows an opaque blob to
 * somebody trying to work out why a boss came back stuck in a roll.
 *
 * <p>So the same schema is walked twice, by two sinks, and each field kind says how it looks in each
 * — next to each other in one class, which is what stops them drifting. The distinction is the one
 * {@code ESComponent} already draws about authored data: <b>a format is keyed, versionable and read
 * by a human; a protocol's shape is its field order and its reader is the same class.</b>
 *
 * <p>Every getter takes a fallback and every field passes its <i>current</i> value as that fallback,
 * so a key that is absent — a field added since the save, or renamed — leaves the field alone
 * instead of resetting it. That is the whole robustness argument for names over positions, and it
 * needs no version number and no digest to work.
 *
 * <p>Declared in {@code core} because the kinds are, and free of any tag type for the same reason;
 * the binding to {@code CompoundTag} lives in {@code runtime}.
 */
public interface ESStateValues {

    void putBool(String name, boolean value);

    boolean getBool(String name, boolean fallback);

    void putInt(String name, int value);

    int getInt(String name, int fallback);

    void putFloat(String name, float value);

    float getFloat(String name, float fallback);

    void putString(String name, String value);

    String getString(String name, String fallback);

    void putVec3(String name, float x, float y, float z);

    /** Writes into {@code dest}; leaves it untouched and returns false when the name is absent. */
    boolean getVec3(String name, Vector3f dest);

    /** For a value only the component itself can describe — see {@link ESStateField.CustomField}. */
    void putBytes(String name, byte[] value);

    /** @return null when the name is absent, which means "leave it alone" */
    byte[] getBytes(String name);
}
