package com.lowdragmc.entitystudio.runtime.prefab;

import com.mojang.serialization.Codec;
import java.util.UUID;
import net.minecraft.nbt.StringTag;
import org.jetbrains.annotations.Nullable;

/**
 * A reference to another object of the same prefab, by its persisted uuid.
 *
 * <p>How a component states what it depends on: a skinned mesh names the bones it deforms with, an animation the rig
 * it drives. Resolved against the tree it lives in, never by searching for a name at draw time or walking up the
 * hierarchy, so the dependency is visible in the inspector and settable by dragging rather than inferred from where
 * the object sits.
 *
 * <p>Instantiation keeps uuids, so a reference resolved against the instance's root finds the instance's object;
 * operations minting new uuids re-point via {@link ESReferences}.
 */
public final class ESObjectRef {

    /**
     * Serializes as the bare uuid string, the same single tag {@link #serialize()} writes, so an array of these is a
     * {@code ListTag} of {@code StringTag} either way. Lenient on the way in, as {@link #deserialize} is: a hand-edited
     * or truncated save comes back unset rather than refusing to load the object it is attached to.
     */
    public static final Codec<ESObjectRef> CODEC =
            Codec.STRING.xmap(ESObjectRef::deserialize, ref -> ref.target == null ? "" : ref.target.toString());

    @Nullable
    private UUID target;

    public ESObjectRef() {}

    public ESObjectRef(@Nullable ESObject target) {
        this.target = target == null ? null : target.uuid();
    }

    public static ESObjectRef of(UUID target) {
        ESObjectRef ref = new ESObjectRef();
        ref.target = target;
        return ref;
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

    /** Another reference to the same object: a reference is changed in place ({@link #set}), so a copy is new. */
    public ESObjectRef copy() {
        ESObjectRef copy = new ESObjectRef();
        copy.target = target;
        return copy;
    }

    /** The referenced object, or null when it is unset or no longer in this tree. */
    @Nullable
    public ESObject resolve(@Nullable ESObject searchRoot) {
        return target == null || searchRoot == null ? null : searchRoot.findByUuid(target);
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
