package com.lowdragmc.entitystudio.core.controlrig.hierarchy;

import com.lowdragmc.entitystudio.core.rigvm.RigType;
import org.jetbrains.annotations.Nullable;

/**
 * The name of one element: its type and its name. Two elements of different types may share a name, so the type is
 * part of it. Written {@code Bone(spine)}.
 *
 * @implNote Unreal's {@code FRigElementKey}.
 */
public record RigElementKey(RigElementType type, String name) implements Comparable<RigElementKey> {

    /** The key that names nothing, since no element is named nothing: what an answer of "none" is. */
    public static final RigElementKey NONE = new RigElementKey(RigElementType.BONE, "");

    /**
     * A key as a value of rig graphs. Declared here, by the class itself, so that it is registered by the time
     * anything has a key in its hands; the default finds nothing.
     */
    public static final RigType<RigElementKey> TYPE = RigType.immutable(
            "rig_element_key",
            RigElementKey.class,
            NONE,
            text -> {
                RigElementKey key = parse(text.trim());
                if (key == null) {
                    throw new IllegalArgumentException("not Type(name)");
                }
                return key;
            },
            RigElementKey::toString);

    public RigElementKey {
        if (type == null) {
            throw new IllegalArgumentException("a key needs a type");
        }
        if (name == null) {
            name = "";
        }
    }

    public static RigElementKey bone(String name) {
        return new RigElementKey(RigElementType.BONE, name);
    }

    public static RigElementKey nul(String name) {
        return new RigElementKey(RigElementType.NULL, name);
    }

    public static RigElementKey control(String name) {
        return new RigElementKey(RigElementType.CONTROL, name);
    }

    public static RigElementKey curve(String name) {
        return new RigElementKey(RigElementType.CURVE, name);
    }

    public static RigElementKey reference(String name) {
        return new RigElementKey(RigElementType.REFERENCE, name);
    }

    public static RigElementKey socket(String name) {
        return new RigElementKey(RigElementType.SOCKET, name);
    }

    public static RigElementKey connector(String name) {
        return new RigElementKey(RigElementType.CONNECTOR, name);
    }

    /** Whether this names anything: a key with no name is the "none" every optional key defaults to. */
    public boolean isValid() {
        return !name.isEmpty();
    }

    /** Reads {@code Type(name)} back; null when the text is not one. */
    @Nullable
    public static RigElementKey parse(String text) {
        if (text == null) {
            return null;
        }
        int open = text.indexOf('(');
        if (open <= 0 || !text.endsWith(")")) {
            return null;
        }
        RigElementType type = RigElementType.byLabel(text.substring(0, open));
        return type == null ? null : new RigElementKey(type, text.substring(open + 1, text.length() - 1));
    }

    @Override
    public int compareTo(RigElementKey other) {
        int byType = type.compareTo(other.type);
        return byType != 0 ? byType : name.compareTo(other.name);
    }

    @Override
    public String toString() {
        return type.label() + "(" + name + ")";
    }
}
