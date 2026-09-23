package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A reference to one component of an object of the same prefab: the object by its persisted uuid,
 * the component by its own persisted {@linkplain ESComponent#id() id}.
 *
 * <p>The companion of {@link ESObjectRef}, for when a script or a field wants <i>the</i> weapon
 * script rather than the weapon. It survives a save, an undo, a prefab copy and — which the old
 * "type and place among its kind" form did not — the Inspector reordering the object's components or
 * adding another of the same kind above it. That form moved with the list; an id does not.
 *
 * <p>A reference saved in the old form still loads, and lands on the component it meant: a component
 * saved without an id is given {@link ESComponent#legacyId} from the same three facts, so the two
 * conversions meet.
 */
public final class ESComponentRef {

    @Nullable
    private UUID object;
    @Nullable
    private UUID component;

    public ESComponentRef() {
    }

    /** A reference to that component, or an unset one when it is null or not on an object. */
    public ESComponentRef(@Nullable ESComponent component) {
        set(component);
    }

    public boolean isSet() {
        return object != null && component != null;
    }

    /** The uuid of the object the component is on. */
    @Nullable
    public UUID object() {
        return object;
    }

    /** The component's own id. */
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
        if (component != null) {
            tag.putUUID("component", component);
        }
        return tag;
    }

    /**
     * Lenient like {@link ESObjectRef#deserialize}: a damaged save comes back unset.
     *
     * <p>Reads the old form too — {@code {object, type, index}}, the component's place among those of
     * its kind — and converts it with {@link ESComponent#legacyId}, which is the id that very component
     * was given when its own file was read without one.
     */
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
                ref.component = ESComponent.legacyId(ref.object, tag.getString("type"),
                        Math.max(0, tag.getInt("index")));
            }
        } catch (IllegalArgumentException ignored) {
            ref.clear();
        }
        return ref;
    }

    /**
     * {@code type[n]} — what a row shows beside the object's name: the component's kind and its place
     * among its object's components of that kind, worked out from the live component because the
     * place is no longer part of the reference.
     */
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
