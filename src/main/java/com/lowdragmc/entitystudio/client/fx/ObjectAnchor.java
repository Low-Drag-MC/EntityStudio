package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.core.util.TransformChain;
import com.lowdragmc.entitystudio.runtime.prefab.ESObject;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;

/**
 * An object of a prefab tree — what a component's effect hangs from, and what a script may name.
 *
 * <p>The object's matrix in the level ({@link ESObject#levelMatrix}): through the entity its tree
 * rides, or where the tree was put. A bone object driven by an animation answers with the pose's
 * matrix ({@code ESTransform.localToWorld} for a driven bone), so anchoring an effect to the object
 * under {@code hand.R} and anchoring it to the bone {@code hand.R} put it in the same place; the
 * difference is only who names it — a prefab's structure, or a skeleton-level asset.
 */
public final class ObjectAnchor implements FxAnchor {

    private final ESObject object;

    public ObjectAnchor(ESObject object) {
        this.object = object;
    }

    public ESObject object() {
        return object;
    }

    @Override
    public boolean world(Matrix4f dest, float partialTicks) {
        return worldOf(object, dest, partialTicks);
    }

    @Override
    public boolean chain(TransformChain dest, float partialTicks) {
        return chainOf(object, dest, partialTicks);
    }

    @Override
    public boolean alive() {
        return treeAlive(object);
    }

    /** {@link #worldOf}, as the links that make it ({@link ESObject#levelChain}). */
    static boolean chainOf(ESObject object, TransformChain dest, float partialTicks) {
        if (object.tree() == null) {
            return false;
        }
        object.levelChain(dest, partialTicks);
        return true;
    }

    /**
     * {@code object}'s matrix in the space the particles are drawn in, as the frame being drawn
     * sees the host; false once its tree is gone. A destroyed tree detaches its objects
     * ({@code PrefabInstance.destroy} → {@code attachToTree(null)}), so "no tree" is the one signal
     * and there is nothing further to ask.
     */
    static boolean worldOf(ESObject object, Matrix4f dest, float partialTicks) {
        if (object.tree() == null) {
            return false;
        }
        object.levelMatrix(dest, partialTicks);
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
