package com.lowdragmc.entitystudio.client.fx.surface;

import com.lowdragmc.entitystudio.client.prefab.RenderBounds;
import com.lowdragmc.entitystudio.client.prefab.RenderBox;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import java.util.List;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/**
 * A surface made up of boxes, for what is drawn by means that show no faces, or is not there at all.
 *
 * @param toLevel from the boxes' space to the level's, measured from {@code origin}
 */
record BoxSurface(List<AABB> boxes, Vec3 origin, Matrix4fc toLevel) implements BodySurface {

    private static final Matrix4fc UPRIGHT = new Matrix4f();
    /** The four that have every edge of a box, by the bits of their corners: x, y, z. */
    private static final int[][] FACES = {{0, 1, 3, 2}, {4, 5, 7, 6}, {0, 1, 5, 4}, {2, 3, 7, 6}};

    /** Somebody the size of a player, standing at the origin: what an effect is looked at on where nobody is. */
    static final BoxSurface SOMEBODY = new BoxSurface(
            List.of(
                    new AABB(-0.23, 1.4, -0.23, 0.23, 1.86, 0.23),
                    new AABB(-0.23, 0.7, -0.12, 0.23, 1.4, 0.12),
                    new AABB(-0.46, 0.7, -0.12, -0.23, 1.4, 0.12),
                    new AABB(0.23, 0.7, -0.12, 0.46, 1.4, 0.12),
                    new AABB(-0.23, 0, -0.12, 0, 0.7, 0.12),
                    new AABB(0, 0, -0.12, 0.23, 0.7, 0.12)),
            Vec3.ZERO,
            UPRIGHT);

    static BoxSurface of(Entity entity) {
        Vec3 at = entity.position();
        return new BoxSurface(List.of(entity.getBoundingBox().move(at.reverse())), at, UPRIGHT);
    }

    /** The box round what {@code tree} draws on {@code entity}; the entity's own when it draws nothing. */
    static BoxSurface drawnBy(PrefabInstance tree, Entity entity) {
        RenderBox box = new RenderBox();
        if (!RenderBounds.boxOf(tree, box)) {
            return of(entity);
        }
        Vec3 at = entity.position();
        return new BoxSurface(
                List.of(new AABB(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())),
                at,
                tree.hostToWorld(new Matrix4f(), 1f, at.x, at.y, at.z));
    }

    private static float area(AABB box) {
        return (float) (2
                * (box.getXsize() * box.getYsize()
                        + box.getYsize() * box.getZsize()
                        + box.getZsize() * box.getXsize()));
    }

    private float boxesArea() {
        float sum = 0;
        for (AABB box : boxes) {
            sum += area(box);
        }
        return sum;
    }

    @Override
    public float area() {
        float scale = (float) Math.cbrt(toLevel.determinant3x3());
        return boxesArea() * scale * scale;
    }

    @Override
    public void edges(Edges to) {
        Vector3f[] corners = new Vector3f[8];
        for (AABB box : boxes) {
            for (int i = 0; i < 8; i++) {
                corners[i] = toLevel.transformPosition(new Vector3f(
                        (float) ((i & 1) == 0 ? box.minX : box.maxX),
                        (float) ((i & 2) == 0 ? box.minY : box.maxY),
                        (float) ((i & 4) == 0 ? box.minZ : box.maxZ)));
            }
            for (int[] face : FACES) {
                for (int i = 0; i < 4; i++) {
                    Vector3f a = corners[face[i]];
                    Vector3f b = corners[face[(i + 1) % 4]];
                    to.edge(a.x, a.y, a.z, b.x, b.y, b.z);
                }
            }
        }
    }

    @Override
    public boolean sample(RandomSource random, Vector3f point, Vector3f normal) {
        float at = random.nextFloat() * boxesArea();
        AABB box = boxes.getFirst();
        for (AABB each : boxes) {
            box = each;
            at -= area(each);
            if (at < 0) {
                break;
            }
        }
        float w = (float) box.getXsize();
        float h = (float) box.getYsize();
        float d = (float) box.getZsize();
        if (!(w * h + h * d + d * w > 0f)) {
            return false;
        }
        float face = random.nextFloat() * (w * h + h * d + d * w);
        float s = random.nextFloat();
        float t = random.nextFloat();
        float side = random.nextBoolean() ? 1f : 0f;
        if (face < w * h) {
            point.set(w * s, h * t, d * side);
            normal.set(0, 0, side * 2 - 1);
        } else if (face < w * h + h * d) {
            point.set(w * side, h * s, d * t);
            normal.set(side * 2 - 1, 0, 0);
        } else {
            point.set(w * s, h * side, d * t);
            normal.set(0, side * 2 - 1, 0);
        }
        point.add((float) box.minX, (float) box.minY, (float) box.minZ);
        toLevel.transformPosition(point);
        toLevel.transformDirection(normal).normalize();
        return true;
    }
}
