package com.lowdragmc.entitystudio.runtime.sequence.track;

import com.lowdragmc.entitystudio.runtime.prefab.ESComponent;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

/**
 * Which component of a body a track writes to: the object it is on, its kind, and which of that kind on that object.
 * A prefab can carry several of one kind, on one object or on several, so the kind alone does not say.
 *
 * @param object a name or a path of names in the body's prefab, as an attachment names a part; empty for the first
 *               object, the root first and then down the tree, that has one of the kind
 * @param kind   the kind, as the Add Component menu lists it ({@code camera})
 * @param index  which of the kind on that object, from 0
 * @implNote Unreal binds a component track to the component by its name within the actor. Components here have no
 *     names, so the object's path and the place among its own kind stand in for one.
 */
public record ComponentPath(String object, String kind, int index) {

    public ComponentPath {
        index = Math.max(0, index);
    }

    /** The first of {@code kind} in the body: enough for a body that has one. */
    public static ComponentPath of(String kind) {
        return new ComponentPath("", kind, 0);
    }

    /** The component in the tree under {@code root}, or null: no such object, or not that many of the kind on it. */
    @Nullable
    public ESComponent in(ESObject root) {
        ESObject at = object.isEmpty() ? firstWith(root) : walk(root);
        if (at == null) {
            return null;
        }
        int seen = 0;
        for (ESComponent each : at.components()) {
            if (kind.equals(each.type()) && seen++ == index) {
                return each;
            }
        }
        return null;
    }

    /**
     * The object down from the root, a name a level, as the editor writes it; else as a name or a path is found
     * anywhere ({@link ESObject#findByPath}). The walk first: a single name found anywhere is the first of the name
     * depth first, which for a child of the root can be a namesake further down an earlier branch.
     */
    @Nullable
    private ESObject walk(ESObject root) {
        ESObject at = root;
        for (String name : object.split("/")) {
            ESObject next = null;
            for (ESObject child : at.childObjects()) {
                if (name.equals(child.name())) {
                    next = child;
                    break;
                }
            }
            if (next == null) {
                return root.findByPath(object);
            }
            at = next;
        }
        return at;
    }

    @Nullable
    private ESObject firstWith(ESObject object) {
        for (ESComponent each : object.components()) {
            if (kind.equals(each.type())) {
                return object;
            }
        }
        for (ESObject child : object.childObjects()) {
            ESObject found = firstWith(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    void write(CompoundTag tag) {
        tag.putString("component", kind);
        if (!object.isEmpty()) {
            tag.putString("object", object);
        }
        if (index > 0) {
            tag.putInt("index", index);
        }
    }

    static ComponentPath read(CompoundTag tag) {
        return new ComponentPath(tag.getString("object"), tag.getString("component"), tag.getInt("index"));
    }
}
