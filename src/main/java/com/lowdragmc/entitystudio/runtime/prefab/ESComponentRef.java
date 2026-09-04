package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A reference to one component of an object of the same prefab: the object by its persisted uuid,
 * the component by its type and its place among the object's components of that type.
 *
 * <p>The companion of {@link ESObjectRef}, for when a script or a field wants <i>the</i> weapon
 * script rather than the weapon. Components carry no uuid of their own — they are ordered children
 * of an object — so "the second script component on {@code weapon}" is the whole identity, and it
 * is what survives a save, an undo and a prefab copy (the uuid is remapped with the object's). It
 * does not survive reordering the object's components of that type in the Inspector, which is the
 * same rule an index into any list has; the row shows what it currently points at.
 */
public final class ESComponentRef {

    @Nullable
    private UUID object;
    private String type = "";
    private int index;

    public ESComponentRef() {
    }

    /** A reference to that component, or an unset one when it is null or not on an object. */
    public ESComponentRef(@Nullable ESComponent component) {
        set(component);
    }

    public boolean isSet() {
        return object != null && !type.isEmpty();
    }

    @Nullable
    public UUID object() {
        return object;
    }

    /** The component's type id — {@code script}, {@code animation_blueprint}. */
    public String type() {
        return type;
    }

    /** Its place among the object's components of that type, from 0. */
    public int index() {
        return index;
    }

    public void set(@Nullable ESComponent component) {
        ESObject owner = component == null ? null : component.owner();
        if (owner == null) {
            clear();
            return;
        }
        object = owner.uuid();
        type = component.type();
        index = 0;
        for (ESComponent candidate : owner.components()) {
            if (candidate == component) {
                break;
            }
            if (type.equals(candidate.type())) {
                index++;
            }
        }
    }

    public void clear() {
        object = null;
        type = "";
        index = 0;
    }

    /** The referenced component, or null when unset, the object is gone, or it has fewer of that type now. */
    @Nullable
    public ESComponent resolve(@Nullable ESObject searchRoot) {
        if (!isSet() || searchRoot == null) {
            return null;
        }
        ESObject owner = searchRoot.findByUuid(object);
        if (owner == null) {
            return null;
        }
        int seen = 0;
        List<ESComponent> components = owner.components();
        for (ESComponent candidate : components) {
            if (type.equals(candidate.type())) {
                if (seen == index) {
                    return candidate;
                }
                seen++;
            }
        }
        return null;
    }

    /** Points at the copy's object, after a deep copy re-minted the uuids. */
    public void remap(Map<UUID, UUID> oldToNew) {
        if (object != null) {
            UUID replacement = oldToNew.get(object);
            if (replacement != null) {
                object = replacement;
            }
        }
    }

    public CompoundTag serialize() {
        CompoundTag tag = new CompoundTag();
        if (object != null) {
            tag.putUUID("object", object);
        }
        tag.putString("type", type);
        tag.putInt("index", index);
        return tag;
    }

    /** Lenient like {@link ESObjectRef#deserialize}: a damaged save comes back unset. */
    public static ESComponentRef deserialize(@Nullable CompoundTag tag) {
        ESComponentRef ref = new ESComponentRef();
        if (tag == null) {
            return ref;
        }
        try {
            if (tag.hasUUID("object")) {
                ref.object = tag.getUUID("object");
            }
            ref.type = tag.getString("type");
            ref.index = Math.max(0, tag.getInt("index"));
        } catch (IllegalArgumentException ignored) {
            ref.clear();
        }
        return ref;
    }

    /** {@code type[index]} — what a row shows beside the object's name. */
    public String describe() {
        return isSet() ? type + "[" + index + "]" : "unset";
    }

    @Override
    public String toString() {
        return isSet() ? object + "." + describe() : "unset";
    }
}
