package com.lowdragmc.entitystudio.client.fx;

import com.lowdragmc.entitystudio.client.fx.surface.BodySurfaces;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** At a body's feet, upright and facing where it faces, and larger for a larger body. */
final class AroundBodyAnchor implements FxAnchor {

    /** How much of its size a body has to gain or lose, moving, before an effect round it does. */
    private static final float SLACK = 0.1f;

    private final PrefabInstance tree;
    private final Vector3f place = new Vector3f();
    private final Vector3f facing = new Vector3f();
    private float size;

    AroundBodyAnchor(PrefabInstance tree) {
        this.tree = tree;
    }

    @Override
    public boolean world(Matrix4f dest, float partialTicks) {
        tree.hostToWorld(dest, partialTicks);
        dest.getTranslation(place);
        dest.transformDirection(facing.set(0f, 0f, -1f));
        float now = BodySurfaces.sizeOf(tree);
        if (Math.abs(now - size) > SLACK * size) {
            size = now;
        }
        dest.translation(place);
        if (facing.x * facing.x + facing.z * facing.z > 1e-8f) {
            dest.rotateY((float) Math.atan2(-facing.x, -facing.z));
        }
        dest.scale(size);
        FxAnchor.asDrawn(tree.host(), partialTicks, dest);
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
