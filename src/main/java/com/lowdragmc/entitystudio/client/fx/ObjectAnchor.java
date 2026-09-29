package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;

/**
 * An object of a prefab tree — what a component's effect hangs from, and what a script may name.
 *
 * <p>The object's own {@code localToWorld}, lifted into the level through the tree's host when it
 * has one, or through where it stands when it is placed. A bone object driven by an animation answers with the pose's matrix ({@code
 * ESTransform.localToWorld} for a driven bone), so anchoring an effect to the object under
 * {@code hand.R} and anchoring it to the bone {@code hand.R} put it in the same place; the
 * difference is only who names it — a prefab's structure, or a skeleton-level asset.
 */
public final class ObjectAnchor implements FxAnchor {

    private final ESObject object;
    private final Matrix4f scratch = new Matrix4f();

    public ObjectAnchor(ESObject object) {
        this.object = object;
    }

    public ESObject object() {
        return object;
    }

    @Override
    public boolean world(Matrix4f dest, float partialTicks) {
        return worldOf(object, dest, scratch, partialTicks);
    }

    @Override
    public boolean alive() {
        return treeAlive(object);
    }

    /**
     * {@code object}'s matrix in the space the particles are drawn in, as the frame being drawn
     * sees the host; false once its tree is gone. A destroyed tree detaches its objects
     * ({@code PrefabInstance.destroy} → {@code attachToTree(null)}), so "no tree" is the one signal
     * and there is nothing further to ask.
     */
    static boolean worldOf(ESObject object, Matrix4f dest, Matrix4f scratch, float partialTicks) {
        PrefabInstance tree = object.tree();
        if (tree == null) {
            return false;
        }
        dest.set(object.transform().localToWorld());
        if (tree.host() != null || tree.isPlaced()) {
            tree.hostToWorld(scratch, partialTicks).mul(dest, dest);
        }
        return true;
    }

    /** Whether the object is still in a tree on a live host. */
    static boolean treeAlive(ESObject object) {
        PrefabInstance tree = object.tree();
        if (tree == null) {
            return false;
        }
        Entity host = tree.host();
        return host == null || !host.isRemoved();
    }
}
