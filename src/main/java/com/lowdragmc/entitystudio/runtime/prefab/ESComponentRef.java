package com.lowdragmc.entitystudio.runtime.prefab;

import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * A reference to a component of the same prefab: the object's uuid and the component's
 * {@linkplain ESComponent#id() id}, so reordering components does not retarget it. The old
 * {@code {object, type, index}} form still loads via {@link ESComponent#legacyId}.
 */
public final class ESComponentRef {

    @Nullable
    private UUID object;

    @Nullable
    private UUID component;

    public ESComponentRef() {}

    /** A reference to that component, or an unset one when it is null or not on an object. */
    public ESComponentRef(@Nullable ESComponent component) {
        set(component);
    }

    public static ESComponentRef of(UUID object, UUID component) {
        ESComponentRef ref = new ESComponentRef();
        ref.object = object;
        ref.component = component;
        return ref;
    }

    public boolean isSet() {
        return object != null && component != null;
    }

    @Nullable
    public UUID object() {
        return object;
    }

    @Nullable
    public UUID component() {
        return component;
    }

    public void set(@Nullable ESComponent target) {
        ESObject owner = target == null ? null : target.owner();
        if (owner == null) {
            clear();
            return;
        }
        object = owner.uuid();
        component = target.id();
    }

    public void clear() {
        object = null;
        component = null;
    }

    /** Another reference to the same component: a reference is changed in place ({@link #set}), so a copy is new. */
    public ESComponentRef copy() {
        ESComponentRef copy = new ESComponentRef();
        copy.object = object;
        copy.component = component;
        return copy;
    }

    /** The referenced component, or null when unset, or when the object or the component is gone. */
    @Nullable
    public ESComponent resolve(@Nullable ESObject searchRoot) {
        if (!isSet() || searchRoot == null) {
            return null;
        }
        ESObject owner = searchRoot.findByUuid(object);
        if (owner == null) {
            return null;
        }
        List<ESComponent> components = owner.components();
        for (ESComponent candidate : components) {
            if (component.equals(candidate.id())) {
                return candidate;
            }
        }
        return null;
    }

    public CompoundTag serialize() {
        CompoundTag tag = new CompoundTag();
        if (object != null) {
            tag.putUUID("object", object);
        }
        if (component != null) {
            tag.putUUID("component", component);
        }
        return tag;
    }

    /** Lenient: a damaged save comes back unset. Converts the old {@code {object, type, index}} form. */
    public static ESComponentRef deserialize(@Nullable CompoundTag tag) {
        ESComponentRef ref = new ESComponentRef();
        if (tag == null) {
            return ref;
        }
        try {
            if (tag.hasUUID("object")) {
                ref.object = tag.getUUID("object");
            }
            if (tag.hasUUID("component")) {
                ref.component = tag.getUUID("component");
            } else if (ref.object != null && !tag.getString("type").isEmpty()) {
                ref.component =
                        ESComponent.legacyId(ref.object, tag.getString("type"), Math.max(0, tag.getInt("index")));
            }
        } catch (IllegalArgumentException ignored) {
            ref.clear();
        }
        return ref;
    }

    /** {@code type[n]}: kind and index among its object's components of that kind, for display. */
    public static String describe(ESComponent target) {
        int index = 0;
        ESObject owner = target.owner();
        if (owner != null) {
            for (ESComponent candidate : owner.components()) {
                if (candidate == target) {
                    break;
                }
                if (candidate.type().equals(target.type())) {
                    index++;
                }
            }
        }
        return target.type() + "[" + index + "]";
    }

    @Override
    public String toString() {
        return isSet() ? object + "." + component : "unset";
    }
}
