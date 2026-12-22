package com.lowdragmc.entitystudio.client.fx.surface;

import java.util.List;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** A surface made up of boxes, for what is drawn by means that show no faces, or is not there at all. */
record BoxSurface(List<AABB> boxes, Vec3 origin) implements BodySurface {

    /** Somebody the size of a player, standing at the origin: what an effect is looked at on where nobody is. */
    static final BoxSurface SOMEBODY = new BoxSurface(
            List.of(
                    new AABB(-0.23, 1.4, -0.23, 0.23, 1.86, 0.23),
                    new AABB(-0.23, 0.7, -0.12, 0.23, 1.4, 0.12),
                    new AABB(-0.46, 0.7, -0.12, -0.23, 1.4, 0.12),
                    new AABB(0.23, 0.7, -0.12, 0.46, 1.4, 0.12),
                    new AABB(-0.23, 0, -0.12, 0, 0.7, 0.12),
                    new AABB(0, 0, -0.12, 0.23, 0.7, 0.12)),
            Vec3.ZERO);

    static BoxSurface of(Entity entity) {
        Vec3 at = entity.position();
        return new BoxSurface(List.of(entity.getBoundingBox().move(at.reverse())), at);
    }

    private static float area(AABB box) {
        return (float) (2
                * (box.getXsize() * box.getYsize()
                        + box.getYsize() * box.getZsize()
                        + box.getZsize() * box.getXsize()));
    }

    @Override
    public float area() {
        float sum = 0;
        for (AABB box : boxes) {
            sum += area(box);
        }
        return sum;
    }

    @Override
    public boolean sample(RandomSource random, Vector3f point, Vector3f normal) {
        float at = random.nextFloat() * area();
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
        return true;
    }
}
