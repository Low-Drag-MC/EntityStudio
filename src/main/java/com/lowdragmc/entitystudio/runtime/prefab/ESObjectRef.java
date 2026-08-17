package com.lowdragmc.entitystudio.runtime.prefab;

import net.minecraft.nbt.StringTag;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;

/**
 * A reference to another object of the same prefab, by its persisted uuid.
 *
 * <p>This is how a component states what it depends on — a skinned mesh names the bones it deforms
 * with, an animation names the rig it drives. Resolved <b>once</b>, against the tree it lives in;
 * never by searching for a name at draw time and never by walking up the hierarchy hoping to meet
 * something suitable. The point is that the dependency is visible in the inspector and settable by
 * dragging, instead of being inferred from where the object happens to sit.
 *
 * <p>Instantiating a prefab re-mints every uuid, so references are rewritten as part of the copy
 * ({@link ESObject#deepCopy()}): an instance points at its own objects, not at the template's.
 */
public final class ESObjectRef {

    /**
     * Serializes as the bare uuid string — the same single tag {@link #serialize()} has always
     * written, so an array of these is a {@code ListTag} of {@code StringTag} either way.
     *
     * <p>Lenient on the way in for the same reason {@link #deserialize} is: a hand-edited or
     * truncated save should come back unset, not refuse to load the object it is attached to.
     */
    public static final com.mojang.serialization.Codec<ESObjectRef> CODEC =
            com.mojang.serialization.Codec.STRING.xmap(
                    ESObjectRef::deserialize,
                    ref -> ref.target == null ? "" : ref.target.toString());

    @Nullable
    private UUID target;

    public ESObjectRef() {
    }

    public ESObjectRef(@Nullable ESObject target) {
        this.target = target == null ? null : target.uuid();
    }

    public boolean isSet() {
        return target != null;
    }

    @Nullable
    public UUID target() {
        return target;
    }

    public void set(@Nullable ESObject object) {
        this.target = object == null ? null : object.uuid();
    }

    public void clear() {
        this.target = null;
    }

    /** The referenced object, or null when it is unset or no longer in this tree. */
    @Nullable
    public ESObject resolve(@Nullable ESObject searchRoot) {
        return target == null || searchRoot == null ? null : searchRoot.findByUuid(target);
    }

    /** Points at the copy of whatever it pointed at, after a deep copy re-minted the uuids. */
    public void remap(Map<UUID, UUID> oldToNew) {
        if (target != null) {
            UUID replacement = oldToNew.get(target);
            if (replacement != null) {
                target = replacement;
            }
        }
    }

    public StringTag serialize() {
        return StringTag.valueOf(target == null ? "" : target.toString());
    }

    public static ESObjectRef deserialize(String value) {
        ESObjectRef ref = new ESObjectRef();
        if (!value.isEmpty()) {
            try {
                ref.target = UUID.fromString(value);
            } catch (IllegalArgumentException ignored) {
                // a hand-edited or truncated save: unset beats crashing, and the inspector shows it
            }
        }
        return ref;
    }

    @Override
    public String toString() {
        return target == null ? "unset" : target.toString();
    }
}
