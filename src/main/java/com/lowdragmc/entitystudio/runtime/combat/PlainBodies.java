package com.lowdragmc.entitystudio.runtime.combat;

import com.lowdragmc.entitystudio.core.collision.EsShape;
import com.lowdragmc.entitystudio.runtime.collision.ColliderComponent;
import com.lowdragmc.entitystudio.runtime.collision.CollisionQueries;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * <b>Everything a swing can hit that is not one of our volumes</b> — a cow, a zombie, another
 * player, a boat.
 *
 * <p>Without this the attack window could only hit bodies carrying an {@code es:hurt}
 * {@link ColliderComponent}, which is every body <i>we</i> author and almost nothing in the game a
 * character actually fights. Minecraft's own melee has no notion of a hurt volume: an entity is a
 * box, and vanilla clips a ray against it ({@code ProjectileUtil.getEntityHitResult}, which grows
 * the box and calls {@code AABB.clip}). This is that test, against the window's swept volume.
 *
 * <h2>⚠️ The attack volume becomes a sphere here</h2>
 *
 * <p>An {@link EsShape} is a box, a sphere or a capsule with a rotation, and an entity is an
 * axis-aligned box — there is no closed-form test between the two in Minecraft, and the backend
 * cannot help because a vanilla entity has no volume in it. So the volume is taken as a sphere of
 * its {@link EsShape#boundingRadius()} and the entity's box is grown by that: generous by up to the
 * difference between a shape and its bounding sphere, which for the capsules and boxes an author
 * puts on a blade is a few centimetres, and always in the direction of hitting rather than missing.
 * Said out loud because it is a real difference from the volume-to-volume path, which is exact.
 *
 * <h2>⚠️ A body that declares volumes is left to them</h2>
 *
 * <p>A body carrying hurt volumes on the channel the window is looking for is <b>not</b> tested
 * here, even when none of its volumes is in the world at that moment. Two ways into one body would
 * mean a hit whose {@code targetPart} is sometimes a part and sometimes nothing, depending on where
 * the blade was; and a body that says "hit me precisely" has said something an approximation must
 * not overrule. The consequence is worth knowing: a rig whose hurt boxes hang on joints the server
 * does not pose is unhittable, which is exactly what {@code ServerPoseEvaluation} decides and what
 * {@code ColliderComponent}'s own note is about.
 */
public final class PlainBodies {

    private PlainBodies() {
    }

    /**
     * One plain entity a volume met.
     *
     * @param point    where, in level space — on the grown box, or the volume's own centre when it
     *                 started inside
     * @param normal   from the point back towards where the volume came from, which is what a spark
     *                 or a knockback wants; there is no surface to read a real normal off
     * @param fraction how far along the sweep, {@code [0, 1]}; {@code 0} for a body the volume was
     *                 already inside
     */
    public record PlainHit(Entity entity, Vec3 point, Vector3f normal, float fraction) {
    }

    /**
     * Every plain entity the volume meets travelling from one point to the other, appended to
     * {@code into} nearest first.
     *
     * @param attacker left out, along with whatever {@code exclude} refuses; also the entity whose
     *                 level is asked
     */
    public static void sweep(Level level, @Nullable Entity attacker, EsShape shape,
                             double fromX, double fromY, double fromZ,
                             double toX, double toY, double toZ,
                             String targetChannel, @Nullable CollisionQueries.Exclusion exclude,
                             List<PlainHit> into) {
        float grow = shape.boundingRadius();
        Vec3 from = new Vec3(fromX, fromY, fromZ);
        Vec3 to = new Vec3(toX, toY, toZ);
        AABB swept = new AABB(from, to).inflate(grow);
        List<Entity> candidates = level.getEntities(attacker, swept, entity ->
                entity.isAlive() && entity.isPickable() && !entity.isSpectator()
                        && (exclude == null || !exclude.excludes(entity))
                        && !declaresVolumes(entity, targetChannel));
        for (int i = 0; i < candidates.size(); i++) {
            Entity entity = candidates.get(i);
            AABB box = entity.getBoundingBox().inflate(grow);
            Vec3 point;
            float fraction;
            if (box.contains(from)) {
                // already inside it — vanilla's own first case, and the one an opening window meets
                point = from;
                fraction = 0f;
            } else {
                Optional<Vec3> clip = box.clip(from, to);
                if (clip.isEmpty()) {
                    continue;
                }
                point = clip.get();
                double travelled = from.distanceTo(to);
                fraction = travelled < 1.0E-6 ? 0f : (float) Math.min(1.0, from.distanceTo(point) / travelled);
            }
            Vector3f normal = new Vector3f((float) (from.x - point.x), (float) (from.y - point.y),
                    (float) (from.z - point.z));
            if (normal.lengthSquared() > 1.0E-12f) {
                normal.normalize();
            } else {
                normal.set(0f, 1f, 0f);
            }
            into.add(new PlainHit(entity, point, normal, fraction));
        }
        into.sort((a, b) -> Float.compare(a.fraction(), b.fraction()));
    }

    /**
     * Whether this entity carries a volume of ours on {@code channel} — see the class note.
     *
     * <p>Walks the entity's trees rather than asking the collision world, because the question is
     * "what does this body <i>say</i> about itself", not "where is it right now".
     */
    public static boolean declaresVolumes(Entity entity, String channel) {
        ESEntityRuntime runtime = ESEntityRuntime.of(entity);
        if (runtime == null) {
            return false;
        }
        List<ColliderComponent> colliders = new ArrayList<>(4);
        for (PrefabInstance tree : runtime.all()) {
            tree.root().getComponentsInChildren(ColliderComponent.class, colliders);
        }
        for (int i = 0; i < colliders.size(); i++) {
            ColliderComponent collider = colliders.get(i);
            if (collider.isActive() && channel.equals(collider.channel())) {
                return true;
            }
        }
        return false;
    }
}
