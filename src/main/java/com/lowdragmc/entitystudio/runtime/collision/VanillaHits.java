package com.lowdragmc.entitystudio.runtime.collision;

import com.lowdragmc.entitystudio.core.collision.CollisionChannels;
import com.lowdragmc.entitystudio.runtime.entity.ESEntityRuntime;
import com.lowdragmc.entitystudio.runtime.prefab.PrefabInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * <b>What Minecraft's own aiming should have hit</b> — doc 28 §5, the mixins' half.
 *
 * <h2>Why this exists at all</h2>
 *
 * <p>Every vanilla path that decides "what did this ray hit" — an arrow, a snowball, the crosshair —
 * tests one axis-aligned box per entity, and that box is the body's. A collider is not in it. So
 * without this, the query layer is one-directional: <b>our</b> attacks find other bodies' colliders,
 * and nothing anyone else throws can find ours.
 *
 * <h2>⚠️ Narrow on purpose</h2>
 *
 * <p>The tempting fix is to teach {@code Level.getEntities(Entity, AABB, Predicate)} about colliders
 * — one place, everything downstream fixed. It is the wrong fix, and dangerously so: that method is
 * also how {@code pushEntities} finds who to shove, how suffocation is checked, and how mobs find
 * targets. Answering it with collider hits would make a dragon's wing push players around, which is
 * the one thing doc 28 says a collider must never do. This project has spent four rounds learning
 * that a change made at a shared chokepoint takes something nobody was thinking about; so the hooks
 * are the two specific <i>aiming</i> methods, and area effects keep using the body's box, which is a
 * reasonable approximation for an explosion and a wrong one for a bowshot.
 */
public final class VanillaHits {

    private VanillaHits() {
    }

    /** No rotation: a bare ray has none, and these are all bare rays. */
    private static final Quaternionf UPRIGHT = new Quaternionf();

    /** One collider a vanilla ray met. */
    public record Hit(Entity entity, Vec3 location, double distanceSqr) {
    }

    /**
     * The nearest collider a vanilla-style ray meets, or null.
     *
     * <p>The candidates are filtered by vanilla's own predicate before anything else, so a spectator,
     * an unpickable entity or the shooter's own vehicle is excluded exactly as it would have been.
     *
     * @param shooter left out of the answer, and the entity whose level is asked
     * @param filter  vanilla's predicate for this call — applied to the <b>host</b> entity, because
     *                that is what vanilla would have been testing
     */
    @Nullable
    public static Hit nearest(Entity shooter, Vec3 from, Vec3 to, Predicate<Entity> filter) {
        Level level = shooter.level();
        if (CollisionWorld.existing(level) == null) {
            return null;   // nothing has ever placed a volume here
        }
        // ⚠️ The Vec3s go through untouched. Narrowing them to floats here — which this did, and
        // which reads like a harmless conversion — throws away exactly the bits the collision
        // world's origin exists to keep, and no amount of care downstream puts them back.
        List<CollisionQueries.Contact> contacts = CollisionQueries.cast(level, null, from, UPRIGHT,
                to, CollisionChannels.VANILLA_HIT_ID, CollisionChannels.HURT_ID, shooter);
        for (CollisionQueries.Contact contact : contacts) {
            Entity host = contact.entity();
            if (host == null || host == shooter || !filter.test(host)) {
                continue;
            }
            return new Hit(host, contact.point(), from.distanceToSqr(contact.point()));
        }
        return null;
    }

    /**
     * Whether any of this entity's vanilla-visible colliders is within the player's reach.
     *
     * <p>⚠️ <b>The other half of a melee hit, and the half that is easy to miss.</b> The client
     * picks a target and sends its id; the server then re-checks the distance <i>against that
     * entity's own bounding box</i> ({@code ServerGamePacketListenerImpl}). A wingtip five blocks
     * from the body is a legitimate thing to click and an illegitimate distance to the body's box,
     * so without this the player aims at the wing, hears the swing, and nothing happens.
     *
     * <p>Walks the trees rather than querying the world, because the question is about <i>one</i>
     * entity and an interact packet is rare. A per-collider box, not one box around all of them: the
     * union of a dragon's volumes would let a player reach the head by standing at the tail.
     */
    public static boolean anyColliderWithinReach(Player player, Entity target, double padding) {
        ESEntityRuntime runtime = ESEntityRuntime.of(target);
        if (runtime == null) {
            return false;
        }
        List<ColliderComponent> colliders = new ArrayList<>();
        for (PrefabInstance tree : runtime.all()) {
            tree.root().getComponentsInChildren(ColliderComponent.class, colliders);
        }
        for (ColliderComponent collider : colliders) {
            if (!collider.isActive() || !collider.isInWorld()
                    || !collider.visibleToVanillaHits()) {
                continue;
            }
            Vec3 at = collider.worldPositionAbsolute();
            double r = collider.shape().boundingRadius();
            AABB box = new AABB(at.x - r, at.y - r, at.z - r, at.x + r, at.y + r, at.z + r);
            if (player.canInteractWithEntity(box, padding)) {
                return true;
            }
        }
        return false;
    }
}
