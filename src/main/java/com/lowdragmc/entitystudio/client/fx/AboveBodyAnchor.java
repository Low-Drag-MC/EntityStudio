package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.RenderBox;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Just above a body, upright whichever way it is turned, and larger over a wider one. Over the middle of its box and not
 * over its head: nothing says which part of a body is its head.
 */
final class AboveBodyAnchor implements FxAnchor {

    /** How wide the body is over which an effect is as large as it was made: a player. */
    private static final float OWN_SIZE_WIDTH = 0.6f;

    private static final float SMALLEST = 0.75f;
    private static final float LARGEST = 3f;
    /** Blocks between a body's top and an effect of its own size. */
    private static final float GAP = 0.18f;
    /** How far to its sides an effect of its own size is taken to reach. */
    private static final float REACH = 0.55f;

    private static final float HIGHEST_RAISE = 1f;

    private final PrefabInstance tree;
    private final RenderBox box = new RenderBox();
    private final Vector3f top = new Vector3f();
    private float size = 1f;

    AboveBodyAnchor(PrefabInstance tree) {
        this.tree = tree;
    }

    @Override
    public boolean world(Matrix4f dest, float partialTicks) {
        Entity host = tree.host();
        float width;
        // a body nothing moves has no box: then what it draws
        boolean boxed = host != null && host.getBbHeight() > 0f;
        if (!boxed && RenderBounds.boxOf(tree, box)) {
            top.set((box.minX() + box.maxX()) / 2f, box.maxY(), (box.minZ() + box.maxZ()) / 2f);
            tree.hostToWorld(dest, partialTicks).transformPosition(top);
            width = Math.max(box.maxX() - box.minX(), box.maxZ() - box.minZ()) * tree.hostScale();
        } else if (host != null) {
            Vec3 at = host.getPosition(partialTicks);
            top.set((float) at.x, (float) at.y + host.getBbHeight(), (float) at.z);
            width = host.getBbWidth();
        } else {
            return false;
        }
        // by the root: twice as large over a body four times as wide
        size = Mth.clamp((float) Math.sqrt(width / OWN_SIZE_WIDTH), SMALLEST, LARGEST);
        // the near edge of a top wider than the effect would hide it from the ground
        float past = Mth.clamp(width / 2f - REACH * size, 0f, HIGHEST_RAISE);
        dest.translation(top.x, top.y + GAP * size + past, top.z).scale(size);
        FxAnchor.asDrawn(host, partialTicks, dest);
        return true;
    }

    @Override
    public float size() {
        return size;
    }

    @Override
    public boolean alive() {
        return ObjectAnchor.treeAlive(tree.root());
    }
}
